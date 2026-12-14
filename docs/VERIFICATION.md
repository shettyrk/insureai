# Verification record

The following checks distinguish application behavior exercised in this workspace from checks that require an external runtime.

| Check | Result |
|---|---|
| Java 21 compilation and Maven runtime assembly | The Docker build path produced the application JAR and runtime-scope libraries |
| Spring Boot request tests | Motor, health reimbursement and health cashless cases, KYC and consent, authentication, RBAC/permission denial, tenant and owner isolation, historical terms, decision records, signed evidence access, payment idempotency, subscription billing, suspension and concurrent reads |
| Payment contract | Order creation, signed capture replay and refund dispatch exercised locally with a test transport and signed webhook fixture. No transaction reached Razorpay. |
| AI evaluation | A model test double returned invented prose and an out-of-range citation. Only an existing approved passage was returned. No live model quality measurement was performed. |
| Document extraction | Actual Poppler process extracted TEST-12345 from a synthetic invoice PDF |
| Packaged migration command | Flyway invoked from the assembled Java distribution against a clean H2 database |
| Frontend | TypeScript and Vite production build, four role-navigation tests and three jsdom portal interaction tests |
| Compose and deployment files | Compose configuration validation, shell syntax checks and YAML parsing passed |
| Docker deployment | Attempted. Docker daemon denied socket access |
| PostgreSQL RLS integration | Testcontainers attempted container discovery and reported no valid Docker environment. Database assertions did not run. |
| Browser and cloud deployment | Loopback preview bind denied. Playwright/ECS workflow definitions are included. Live browser, AWS, SMTP, SMS, S3, Redis, RabbitMQ, ClamAV and model-provider acceptance remain open. |

The concurrent smoke workload uses eight workers and two isolated tenants. Its timings apply to the in-process test environment only.

## Final execution

| Command or workload | Observed result |
|---|---|
| Backend Maven test suite | 9 tests, 0 failures, 0 errors, 0 skipped |
| Frontend npm test | 7 tests, 7 passed, including bundled portal interactions |
| Packaged migration command | 17 shared migrations applied through version 21 in a clean H2 database |
| Concurrent request smoke check | 96 requests, 8 workers, 0 failures. Median 10 ms, p95 39 ms, maximum 55 ms |
| Docker Compose launch retry | Docker socket returned permission denied |
