# Deployment

## Oracle Cloud Compute

Follow the [single-instance OCI deployment runbook](../deploy/oracle-cloud/README.md) for HTTPS, GitHub Actions promotion, backups and rollback.

## Local environment

Docker Compose starts a one-shot secret initializer, PostgreSQL with pgvector, a Flyway migration job, Redis, RabbitMQ, a queue setup job, ClamAV, the Java API and Nginx. Only Nginx has a published host port. The default bind address is loopback. Container images and Maven/npm dependencies require registry access on first build. The scanner needs up-to-date signatures.

```sh
docker compose config -q
docker compose up --build -d
docker compose ps -a
curl --fail http://localhost:8088/actuator/health/liveness
curl --fail http://localhost:8088/v3/api-docs -o /tmp/insureai-api.json
```

A healthy API does not by itself verify the scanner, model, email or payment provider. Exercise an upload, extraction and notification for each configured integration. The provider-specific checks are in [Provider setup](../deploy/PROVIDER_SETUP.md).

## Configuration

| Variables | Purpose |
|---|---|
| PORT | Host port, default 8088 |
| BOOTSTRAP_EMAIL, BOOTSTRAP_PASSWORD | First platform administrator. Initialization runs when the platform realm is absent. |
| DATABASE_URL, DATABASE_USER, DATABASE_PASSWORD | API JDBC connection. Compose uses its private PostgreSQL service and runtime role. |
| MIGRATION_PASSWORD | Separate Compose database owner |
| JWT_KEY, DATA_KEY | Base64 keys. Supply independent 32-byte random values outside local Compose. |
| BROKER_HTTP_URL, BROKER_USER, BROKER_PASSWORD | RabbitMQ management HTTP endpoint and service credentials |
| SPRING_DATA_REDIS_HOST, REDIS_RATE_LIMIT | Redis host and authentication throttle |
| S3_ENDPOINT, S3_BUCKET, S3_ACCESS_KEY, S3_SECRET_KEY | Private S3-compatible bucket and access credentials. An AWS task role can supply credentials when both static keys are empty. Provision and version the bucket before enabling the adapter. |
| TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, TWILIO_FROM, TWILIO_VERIFY_SERVICE | Optional SMS and phone verification. |
| CLAMAV_HOST | Scanner hostname on port 3310. Uploads fail closed when scanning is unavailable. |
| AI_BASE_URL, AI_API_KEY, AI_MODEL | Compatible chat and image model endpoint, credential and model |
| VECTOR_SEARCH, EMBEDDING_MODEL | Enable PostgreSQL semantic retrieval and a 1536-dimensional embedding model |
| RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET, RAZORPAY_WEBHOOK_SECRET | Order creation and signed capture verification |
| SPRING_MAIL_HOST, SPRING_MAIL_PORT, SPRING_MAIL_USERNAME, SPRING_MAIL_PASSWORD, MAIL_FROM | SMTP provider for verified, opted-in updates, account verification and recovery |

Compose generates local secrets once into named volumes. Changing bootstrap variables afterward does not reset accounts or re-encrypt existing data. Keep the example free of secret values. Do not delete persistent volumes when restarting.

## AWS service

[CloudFormation template](../deploy/aws-service.yaml) defines an ECS Fargate API and portal task, an ECS service, logging, a deployment circuit breaker and ALB target group attachment. It targets an existing network and managed data services. AWS provisioning was not executed.

1. Build both Docker images, scan them, push them to ECR and record their digest URIs. Supply a private VPC, subnets with access to required services, a security group, an HTTPS ALB listener and an IP target group on port 8080. Set the target health path to `/actuator/health/liveness`.
2. Provision PostgreSQL with pgvector, separate migration and runtime roles, TLS trust material, encrypted backups, Redis and a reachable ClamAV service. Apply the migration files using Flyway with both shared and PostgreSQL-specific locations. Configure the JDBC trust store or root certificate for the RDS endpoint.
3. Create Secrets Manager entries for the JDBC password and independent signing and data keys. Grant the ECS execution role exact read access. Add approved broker, SMTP, model, bucket and payment settings to the task definition before using those features. Bootstrap the first administrator in a single task with temporary secret-backed bootstrap settings.
4. Deploy the template with actual parameter values. Confirm the task pulls exact image digests and that both private subnets reach storage, provider endpoints and the container registry.
5. Exercise tenant A/B isolation with the runtime role, a complete motor and health case, gateway capture replay, a document upload and restore. Verify logs redact credentials and evidence. Enable alarms for API errors, dead events, failed scans, storage, DB connections and recovery lag.

## Backup and restore

Use RDS point-in-time recovery or a PostgreSQL custom-format dump. Store database backups, private object versions, migration versions and encryption keys under independent access controls. Local database backup:

```sh
umask 077
docker compose exec -T db pg_dump -U insureai_owner -d insureai -Fc > insureai.dump
```

Restore first into an isolated target database with pgvector, the same runtime role and compatible PostgreSQL version. Use `pg_restore --exit-on-error --no-owner --dbname="$RESTORE_DATABASE_URL" insureai.dump` against that target. Restore the matching object versions and original data key. Verify tenant boundaries, document decryption, policy snapshots and receipt totals before accepting recovery. Freeze outbox and provider delivery during the rehearsal. Production RPO, RTO, key rotation and restore timing require a measured drill.

## Deployment workflow

The manual GitHub Actions workflow uses the selected environment's OIDC deploy role, ECR repository names, ECS/network identifiers, secret ARNs and endpoint configuration. The variable names are declared in [.github/workflows/deploy.yml](../.github/workflows/deploy.yml). The migration secret must contain the migration owner's password as its plain secret value. The application secret is a JSON object. Restrict the execution role to the required secrets and the deployment role to the target environment.

The release job tests both applications, pushes commit-tagged images, resolves their digests, runs a one-shot Flyway ECS task and checks its exit code before updating the CloudFormation service. Migrations must remain compatible with the previous service version during rollout. The service rolls back a failing ECS deployment. Database migrations require a separate recovery or forward-fix procedure.
