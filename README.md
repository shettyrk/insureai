# InsureAI

[![CI](https://github.com/shettyrk/insureai/actions/workflows/ci.yml/badge.svg)](https://github.com/shettyrk/insureai/actions/workflows/ci.yml)
[![Release](https://github.com/shettyrk/insureai/actions/workflows/release.yml/badge.svg)](https://github.com/shettyrk/insureai/actions/workflows/release.yml)

InsureAI is a multi-tenant claims-assistance and insurance-operations platform for motor and health cover. It has a Java 21 / Spring Boot API and a React portal.

**For policyholders**, it helps file a claim correctly and on time:

- **Link existing coverage** from a connected insurer, using a single-use lookup code. The holder's verified email must match the policy.
- **Know what to submit.** Each case shows the insurer's filing instructions and an evidence checklist for that claim type (motor, cashless, reimbursement). Uploads clear checklist items as they arrive.
- **Never miss a deadline.** Insurers can publish windows for reporting a claim and submitting documents. Each case shows dated deadlines with days remaining. Customers get a reminder two days before a deadline, or as soon as one is overdue, in-app and by email or SMS if enabled.
- **Take a filing packet to the insurer.** A downloadable preparation summary lists the incident, policy version, instructions, deadlines, uploaded evidence and outstanding items. Customers can then record the insurer's reference number.

**For insurers and staff**, it covers the full operations workflow:

- Versioned product catalog and rating, underwriting, and motor inspection with five required photo views
- Premium receipts, either posted manually by finance or from verified gateway captures
- A controlled claim workflow: assignment, document requests, investigation, human decision with a reason, and finance settlement
- Evidence OCR and extraction, duplicate-invoice and amount fraud signals, dashboards and CSV export
- Tenant isolation enforced in SQL and by PostgreSQL row-level security, encrypted personal data, and audit logs

## Quick start

Requires Docker Compose v2.24+.

```sh
make up          # or: docker compose up --build
make password    # prints the generated bootstrap admin password
```

Open http://localhost:8088 and sign in to workspace `platform` as `admin@insureai.local`. Swagger UI is at http://localhost:8088/swagger-ui/index.html.

Compose generates the database passwords, encryption key and signing key on first run. To choose the admin password, set `BOOTSTRAP_PASSWORD` in a local `.env` (see [.env.example](.env.example)). Model, S3, Razorpay, SMTP, Twilio and insurer-connection settings are optional and are configured there too.

<details>
<summary>First-run walkthrough</summary>

1. Under **Workspaces**, create a workspace and its first tenant administrator, then sign in to that workspace.
2. Under **Employee directory**, create staff accounts. Motor issuance needs an inspector and an underwriter. Premium posting and settlement need a finance officer. Claim decisions need a claims manager.
3. Under **Insurance products**, create a motor or health product with approved terms, coverage and pricing. Attach the required document labels and source text, then publish it.
4. Register a customer against the workspace code. They can compare plans, apply and follow the application under **Policies**. Motor applications need an assigned inspector to complete the five photo views.
5. An underwriter approves the application, and finance records the premium (or the gateway capture issues the policy).
6. The customer opens a claim and uploads evidence. A manager assigns a reviewer, verifies the documents and records a decision. Finance records the settlement.

To use claims assistance on externally held policies, connect an insurer as described in [Insurer connections](docs/INSURER_CONNECTIONS.md).
</details>

## Development

| Command | What it does |
|---|---|
| `make test` | Backend (Java 21, Maven, `pdftotext`) and frontend (Node 24) test suites |
| `make test-postgres` | Row-level-security test against a real PostgreSQL in Docker |
| `make check` | Validates Compose and the Oracle Cloud release scripts |
| `make up` / `make down` / `make logs` | Run the full stack locally |

Run `make help` for the full list. To build a plain Java distribution, run `(cd backend && ./build-runtime.sh)` and start it with `java -cp 'insureai.jar:lib/*' io.insureai.InsureAI` from `backend/target/runtime`.

```
backend/    Spring Boot API, Flyway migrations (db/migration, PostgreSQL-only db/vendor/postgresql), tests
frontend/   React + Vite portal served by Nginx; jsdom tests and a Playwright e2e scenario
deploy/     Compose helpers, AWS ECS and Oracle Cloud release tooling
docs/       Architecture, data model, API, operations and project status
```

## CI/CD

| Workflow | Trigger | What it does |
|---|---|---|
| [CI](.github/workflows/ci.yml) | Pull requests, pushes to `main` | Runs the backend, frontend and config checks in parallel, then the full Compose stack with a Playwright browser scenario. Test reports and logs are uploaded on failure. |
| [Release](.github/workflows/release.yml) | Tag `vX.Y.Z` | Re-runs CI, publishes `ghcr.io/<owner>/insureai-api` and `-portal` images tagged with the version, `X.Y`, commit SHA and `latest`, and creates a GitHub release with notes. |
| [Oracle Cloud](.github/workflows/deploy-oracle.yml) | Green CI on `main`, when `OCI_CD_ENABLED=true` | Publishes images and promotes them to the Oracle Cloud host. See [deploy/oracle-cloud](deploy/oracle-cloud/README.md). |
| [AWS](.github/workflows/deploy.yml) | Manual, per environment | Tests, pushes to ECR and rolls out ECS. See [Deployment](docs/DEPLOYMENT.md). |

To cut a release, run `git tag v1.1.0 && git push origin v1.1.0`. Dependabot proposes weekly dependency updates.

## Documentation

| Topic | Document |
|---|---|
| Architecture and source layout | [Architecture](docs/ARCHITECTURE.md) |
| Tables, constraints and ER diagram | [Database design](docs/DATABASE_DESIGN.md) |
| Routes and payloads | [API](docs/API_DOCUMENTATION.md) · [OpenAPI](docs/openapi.json) |
| Tenant and ownership boundaries | [Multi-tenancy](docs/MULTI_TENANCY.md) |
| Assistant, evidence and retrieval | [AI architecture](docs/AI_ARCHITECTURE.md) |
| Insurer partner contract and deadlines | [Insurer connections](docs/INSURER_CONNECTIONS.md) |
| Product scope and lifecycle | [Business requirements](docs/BUSINESS_REQUIREMENTS.md) |
| Runtime choices | [Implementation decisions](docs/IMPLEMENTATION_DECISIONS.md) |
| Security controls and release gaps | [Security](SECURITY.md) |
| Environments, AWS, backup and recovery | [Deployment](docs/DEPLOYMENT.md) |
| Testing and release checks | [Testing strategy](docs/TESTING_STRATEGY.md) |
| Acceptance status and remaining work | [Development progress](docs/DEVELOPMENT_PROGRESS.md) · [Verification](docs/VERIFICATION.md) |

## Status

The workflows are exercised by request-level, component and PostgreSQL tests. Live insurer, payment, messaging and model providers have not been accepted against production accounts. Carriers still file and decide claims through their own channels. See [Development progress](docs/DEVELOPMENT_PROGRESS.md) for details.
