# Testing strategy

## Executed layers

Spring Boot tests use real security filters, request mapping, validation, SQL migrations, row locks, encryption and transaction boundaries with MockMvc and H2. Test fixtures create independent workspaces, administrators, employees and customers. Repeatable motor, health cashless and health reimbursement scenarios use published products. Financial examples exist only inside test fixtures.

The lifecycle cases exercise customer profile isolation, catalog publication, exact decimal quotes, eligible recommendations, grounded retrieval from approved text, motor inspection gates, payment idempotency, incident coverage checks, human decision roles, document requests, verified extraction of a synthetic invoice with Poppler, and settlement. The signed callback fixture checks authorization failure and duplicate delivery. Additional cases exercise session rotation, billing overlap, suspension and OpenAPI generation.

Frontend tests build the production JS/CSS, mount the bundle in jsdom and drive form interactions against a test transport. They check registration payloads, database-response display, customer comparison and role-appropriate navigation. JUnit and frontend results are recorded in [Development progress](DEVELOPMENT_PROGRESS.md).

## Environment-dependent suites

* Run `mvn -Dtest=PostgresIsolationIT test` in backend on a Docker-capable host to migrate pgvector PostgreSQL and test an ordinary SQL role on a reused connection.
* The GitHub Actions workflow builds the stack, checks health and OpenAPI, and runs a Playwright scenario with a real browser against Compose.
* Use processor fixtures containing rotated scans, unreadable images and inconsistent invoices to evaluate extraction accuracy before provider rollout. Use consented labeled inspection data and qualified human reviewers for vision quality.
* Rehearse a restore into an isolated environment, RabbitMQ redelivery and scanner outage. Run an authenticated staging load test with a declared workload and report latency percentiles, error rates, concurrency and resource usage.

The current results do not establish production throughput, regulatory compliance, model accuracy or real payment settlement.

A concurrent in-process smoke test executes 96 authenticated reads across two tenants on eight workers. It records the median, 95th percentile and maximum in backend/target/load-sample.txt. This measures the Spring/H2 request path on the current machine. It excludes network latency, PostgreSQL, external services and sustained production load.
