# Deploy InsureAI to an Oracle Cloud Compute instance

This runbook deploys InsureAI to **one Ubuntu 24.04 AMD64 instance** with Docker Compose. Caddy terminates HTTPS and proxies browser and WebSocket traffic to the portal. PostgreSQL with pgvector, Redis, RabbitMQ and ClamAV run on the instance. A production release briefly recreates the application containers. The instance and its storage are a single failure domain. Set your recovery objectives and run a restore drill before putting customer records on it.

GitHub Actions builds the API and portal after the existing **InsureAI verification** workflow passes on a push to `main`. A production promotion publishes a three-line manifest containing the commit and the two image digests in GitHub Container Registry (GHCR). The instance polls the registry over HTTPS, backs up the database, runs Flyway, starts the release and checks health. The workflow reports success after the public domain serves the promoted commit. This design needs no OCI API credentials or SSH private key in GitHub.

## 1. Create the infrastructure in OCI

1. Choose the tenancy compartment and region for your insurance data. Create a VCN with a public subnet, an internet gateway and a subnet route for `0.0.0.0/0` to that gateway.
2. In **Compute → Instances → Create instance**, select Ubuntu 24.04 and an **AMD or Intel x86-64 Flex shape**. A starting estimate for the entire stack is 2 OCPUs, 16 GB RAM and 100 GB of persistent storage. Measure scanner memory, database growth and backup space in staging before sizing production. The supplied image workflow builds `linux/amd64`; an Ampere A1 VM requires a separate ARM image build and dependency validation. [Oracle Compute instance creation](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/launchinginstance.htm)
3. Attach an administrator SSH public key. Associate a **reserved public IPv4 address** with the instance VNIC. Point a DNS A record such as `insurance.example.com` at that address. Create an AAAA record only if IPv6 is configured end to end. [Oracle public IP addresses](https://docs.oracle.com/en-us/iaas/Content/Network/Tasks/managingpublicIPs.htm)
4. In the VNIC network security group, allow TCP **80 and 443** from your users and **22 only from your administrator CIDR** (or use OCI Bastion). Review subnet security lists as well because their ingress grants are additive. Allow outbound DNS, time synchronization and HTTPS for registries, certificate issuance, scanner signatures and configured providers. Keep database, broker, scanner and backend ports private. Check the instance's host firewall without removing OCI image rules for essential services.
5. Attach a scheduled backup policy to the boot volume and each attached data volume. The simplest layout here stores Docker volumes and `/var/lib/insureai-deploy` on a sufficiently sized backed-up boot volume. If using a separate encrypted block volume, mount it persistently before starting Docker and set the Docker data root there before creating containers. Monitor free space on both filesystems. [OCI volume backup policies](https://docs.oracle.com/en-us/iaas/Content/Block/Tasks/schedulingvolumebackups.htm)

## 2. Install the deployment files on the instance

SSH in as the Ubuntu administrator. Install **Docker Engine and the Docker Compose plugin v2.24.4 or later**, plus Git, curl, Python 3 and util-linux. Use the Docker Ubuntu APT repository for the Engine and plugin. Enable Docker at boot and configure Docker log rotation before the first release. For example, use Docker's `local` logging driver with bounded size and file count. [Docker Engine installation for Ubuntu](https://docs.docker.com/engine/install/ubuntu/)

```bash
sudo apt-get update
sudo apt-get install -y git curl python3 util-linux
sudo systemctl enable --now docker
sudo docker version
sudo docker compose version
```

Use **the InsureAI folder as the GitHub repository root** so GitHub sees `.github/workflows/`. Clone your repository using read-only access and check out the reviewed commit containing this deployment folder. From its root run:

```bash
sudo ./deploy/oracle-cloud/install.sh
sudoedit /etc/insureai/production.env
```

Set real values for `ACME_EMAIL` and `BOOTSTRAP_EMAIL`. Add approved S3, SMTP, AI or gateway settings if used. The existing application environment template lists their names. The initializer generates persistent database, broker, encryption, signing and bootstrap secrets on first startup. Keep the host environment file root-readable. Retain recoverable copies of the original encryption key and credentials. [Application configuration](../../.env.example)

Replace the following domain and registry prefix with your values. The prefix is your lowercase GitHub owner and repository name.

```bash
printf '%s\n' 'insurance.example.com' | sudo tee /etc/insureai/site-domain >/dev/null
printf '%s\n' 'ghcr.io/your-org/insureai' | sudo tee /etc/insureai/registry-prefix >/dev/null
```

Caddy obtains and renews certificates automatically. Its certificate volume must persist across releases. Ensure TCP 80/443 reach this VM and check for an existing web server using those ports. The supplied edge network uses `172.30.42.0/28`. If it overlaps your VCN or host routes, change both the subnet in the override and the trusted IP in `trusted-edge.conf` before installing. [Caddy automatic HTTPS](https://caddyserver.com/docs/automatic-https)

## 3. Give the instance read access to release images

The workflow writes three GHCR packages using the prefix above, with suffixes `-api`, `-portal` and `-release`. Give a dedicated deployment identity **read** access to all three private packages. Authenticate the **root** Docker client because the systemd service runs as root. Use a GitHub token with `read:packages`; authorize it for organization SSO if required. Use a Docker credential helper when available and restrict access to the root Docker configuration. [GitHub Container Registry authentication](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)

```bash
read -rsp 'GHCR read token: ' registry_token; echo
printf '%s' "$registry_token" | sudo docker login ghcr.io -u YOUR_DEPLOY_ACCOUNT --password-stdin
unset registry_token
sudo systemctl enable --now insureai-release.timer
```

Before the first promotion the timer may report a missing release manifest. For newly created private packages, finish granting the reader access when the packages appear. The next poll retries automatically.

## 4. Enable continuous deployment in GitHub

1. Protect the `main` branch and require review for workflow, Dockerfile and deployment changes. Enable Actions and allow the deployment workflow to publish repository-linked GHCR packages.
2. Under **Settings → Environments**, create **oracle-production**, restrict it to `main`, and configure required reviewers where supported by your GitHub plan. Add environment variable **OCI_SITE_DOMAIN** with the public hostname only. [GitHub deployment environments](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments)
3. Under **Settings → Secrets and variables → Actions → Variables**, create the **repository variable** `OCI_CD_ENABLED=true`. It must be at repository scope because the job condition runs before environment variables are available.
4. Merge a reviewed change to `main`. Watch **InsureAI verification** run the Java, PostgreSQL isolation, frontend, Compose and Playwright checks. A successful push run triggers **Promote InsureAI to Oracle Cloud** for the same SHA. Approve the production environment if configured. A PR test run cannot promote a release.
5. GitHub builds both images, publishes their immutable digests and advances the `production` pointer. Within the next polling interval the host runs its pre-migration database dump and Flyway migration. The public release marker appears after the frontend can reach the healthy API and a TLS request succeeds. Retain the current and previous image digests in GHCR. [OCI deployment workflow](../../.github/workflows/deploy-oracle.yml)

## 5. Verify the first release

```bash
sudo systemctl status insureai-release.timer
sudo journalctl -u insureai-release.service -n 100 --no-pager
sudo docker ps --filter label=com.docker.compose.project=insureai-oci
curl --fail https://insurance.example.com/__release
curl --fail https://insurance.example.com/ -o /dev/null
```

Compare the returned SHA with the successful workflow. Sign in to workspace `platform` using the configured bootstrap email. Retrieve the generated first password in your **private administrative terminal**, using the backend container selected by its Compose labels:

```bash
backend_id=$(sudo docker ps -q --filter label=com.docker.compose.project=insureai-oci \
  --filter label=com.docker.compose.service=backend)
sudo docker exec "$backend_id" cat /run/insureai/BOOTSTRAP_PASSWORD
```

Secure that credential in the organization's password manager, rotate the account password and set `BOOTSTRAP_EMAIL=` explicitly in the host configuration after onboarding. Changes to service environment variables take effect on container recreation. In staging, exercise a tenant login, a cross-tenant denial, PDF upload and scan, a database-backed dashboard and each enabled provider. Health checks cannot verify payment capture or notification delivery. [Application verification boundaries](../../docs/VERIFICATION.md)

## 6. Back up, roll back and recover

**Backups.** The release script creates PostgreSQL custom-format dumps under `/var/lib/insureai-deploy/backups` and checks their archive listings before each migration. To create an additional dump, run `sudo /opt/insureai/deploy/oracle-cloud/release.sh backup`. Schedule this command to meet your RPO, copy dumps to encrypted off-instance storage, and enforce retention after verifying the remote copies. Protect the Compose secrets volume, root environment and encryption key separately. Back up private evidence object versions if using S3-compatible storage. OCI volume backups and `pg_restore --list` supplement a timed restore into a separate instance. [Recovery procedure](../../docs/DEPLOYMENT.md)

**Failed release.** Inspect the service journal and the failing container. The host holds promotion if migration or activation fails after the backup. The previous manifest stays on disk. A failed first install has no prior release; fix the configuration or publish a corrected release, then run `resume`.

**Application rollback.** Confirm the previous application can read the migrated schema. Use additive, backward-compatible migrations during rollout. For an incompatible schema change, rehearse a forward fix or restore the database, objects and matching keys into an isolated replacement instance before switching traffic.

```bash
sudo /opt/insureai/deploy/oracle-cloud/release.sh rollback
sudo cat /var/lib/insureai-deploy/public/commit
# After the accepted fix has been promoted in GHCR:
sudo /opt/insureai/deploy/oracle-cloud/release.sh resume
```

Rollback selects the previous digest pair and pauses polling. It leaves the database at its migrated version. Resume applies the current GHCR production pointer. Avoid deleting Compose volumes during an incident.

**Ongoing operations.** Alert on public HTTPS failures, deployment workflow failures, disk space, backup age, certificate expiry, database health and scanner update failures. Patch the host and review infrastructure image pins on a schedule. Application releases are automatic; changes to the Compose topology, host scripts or Caddy configuration require a reviewed rerun of `install.sh` from the updated checkout and a planned service recreation. For an availability target that must survive loss of a VM, plan multiple application instances and separate database, broker, cache and evidence storage services.
