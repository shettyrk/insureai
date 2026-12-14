# Development progress

## Acceptance status

The repository contains executable workflows across all ten phases. Production acceptance is open.

| Phase | Delivered | Remaining work |
|---|---|---|
| 1 Foundation | Java API, React portal, Flyway, PostgreSQL/pgvector, Redis, RabbitMQ, ClamAV, Nginx, Dockerfiles, Compose, OpenAPI, health checks | Run complete stack and verify service health on a Docker-capable host |
| 2 Identity and tenancy | Tenant bootstrap and suspension, JWT, rotating sessions, recovery, email verification, phone OTP adapter, account suspension, editable permission denials, SQL scoping and RLS | Run PostgreSQL isolation and SMTP/OTP acceptance, extend permission delegation and enterprise identity support |
| 3 Customers and products | Encrypted profile, consent events, private KYC upload and human review, addresses, family/nominee records, motor/health fields, corporate registration, versioned products and rating configuration | External identity verification, detailed corporate applications, comprehensive consent withdrawal and erasure handling |
| 4 Advisor | Deterministic prices, eligibility, preference ranking, comparison, consented model explanations from approved passages, conversation history, scoped retrieval, approved text/PDF ingestion and optional embeddings | Live model evaluation, fuller conversational intake, long-document processing and authorized insurer pricing feeds |
| 5 Policies and payments | Snapshots, underwriting, issue certificate, endorsements, cancellation, renewal, expiry reminders, hosted checkout, signed capture, authorized refund adapter, manual reconciliation, SaaS plans and invoices | Live checkout/refund verification, asynchronous refund reconciliation, subscription collection and bank payout integration |
| 6 Motor inspection | Assignments, required views, upload, private reads, optional vision analysis, recorded human assessment validation, report and underwriting gate | Calibrate vision findings and integrate configurable inspection items and field-specific sign-off |
| 7 Health documents | Encrypted evidence, private S3 adapter, malware scan adapter, Poppler, Tesseract, bounded PDF rasterization, extracted fields, missing fields, duplicate invoice index and evidence-linked assessments | Calibrate extraction across medical layouts, full line-item reconciliation, provider redaction review and native-parser isolation |
| 8 Claims | Editable customer claim drafts, motor, health cashless and reimbursement submission, assignments, information requests, reasoned transitions, approval caps, internal notes, human decisions, SLA deadlines, escalations and finance settlement records | Multilevel approval routing, broader hospital preauthorization and automatic payout reconciliation |
| 9 Fraud and analytics | Configurable duplicate, amount and frequency signals, tenant-scoped invoice fingerprints, model extension interface, case summaries, database dashboards, monthly premiums, claim status charts, CSV export | Trained ML model, tamper analysis and insurer-specific reporting |
| 10 Hardening | CI, separate DB runtime credentials, Redis throttling, transactional event relay, retries/dead events, opt-in SMTP/SMS, in-app/WebSocket updates, private evidence links, ECS template, recovery instructions, PostgreSQL and browser test suites | Live staging, broker and scanner validation, distributed socket fan-out, security review, representative load test and restore drill |

## Verification boundaries

* Spring Boot application tests use MockMvc, H2 in PostgreSQL mode and actual Flyway migrations. Motor, cashless and reimbursement cases pass through human review and settlement. A synthetic invoice is extracted with the installed Poppler executable. Payment signatures and repeated deliveries use local fixtures. Model grounding tests inject a model response containing an unsupported passage index and invented prose.
* React tests build the shipped bundle, exercise it in jsdom and verify role navigation. They cover registration, sign-in, dashboard values, plan comparison, claim submission and the evidence-upload request. Transport responses in frontend tests are fixtures.
* The PostgreSQL Testcontainers test was invoked and stopped at Docker discovery. Docker denied daemon socket access. Compose validates, but service startup and actual PostgreSQL RLS remain unverified.
* The sandbox denied loopback binding for the Vite preview. The Playwright scenario and Compose smoke checks are included in CI and await a Docker-capable runner.
* Order and refund requests were verified using a test transport. No live model, embedding model, private bucket, Razorpay sandbox, Twilio, SMTP server, ClamAV service, AWS account or insurer endpoint was exercised. The standard offline Maven repackage lacked JAR-plugin dependencies. Docker uses a separate runtime assembly built with Maven and the JDK jar tool.
* Differences from the requested stack include a direct compatible model adapter in place of Spring AI, JdbcTemplate for most domains with Spring Data JPA for notifications, MockMvc for HTTP-layer tests, and jsdom/React tests in place of React Testing Library. The schema and domain table layout reflect the delivered workflows. Full retention/legal-hold processing, recurring subscription payments, broad insurer integrations and managed backup automation remain open.

The latest measured results are in [Verification results](VERIFICATION.md).

## Existing-policy claim assistance

Added tenant-scoped insurer lookup, verified-holder matching, versioned linked coverage, customer case guidance and label-based evidence checklists. External claim filing and insurer-specific sandbox certification remain open. See [insurer setup](INSURER_CONNECTIONS.md).

Verification on 2026-12-03: Maven ran 10 backend tests with the V22 migration on H2. The frontend build and 7 tests passed. Cases covered verified ownership, cross-tenant access, motor evidence, health route checklists and unreadable-document guidance using a simulated insurer. Compose configuration and the OCI release-script simulation passed. The Docker socket was unavailable for a PostgreSQL container run. Live insurer lookup and carrier filing remain unverified and unimplemented respectively.

## Claim preparation and filing acknowledgement

Customers can download a case-specific text summary and save a reference from the insurer after filing. The summary lists review status and outstanding evidence, and distinguishes customer-reported filing from insurer-supplied instructions. Migration V23 stores the reference and date encrypted. Download and update actions generate audit events. The customer still submits through the external insurer's channel.

Verification: 10 backend tests and 7 frontend tests passed. The H2 test database applied V23. Tests covered download contents, customer and tenant access boundaries, acknowledgement date validation and duplicate writes. Docker Compose configuration validated. No live carrier filing or production deployment was performed.

## Insurer filing deadlines

Claims are often refused because they were reported or documented late. Insurer connections can now supply notification and document-submission windows for each claim type. Cases show dated deadlines with their status, the preparation summary lists them, and the maintenance job sends one reminder per open deadline through the customer's notification channels. Migration V24 records sent reminders. PostgreSQL migration V25 applies tenant row-level security to that table.

Verification on 2026-12-14: 13 backend tests passed, including 3 new deadline unit tests and API coverage of deadline status, completion, reminder de-duplication and the export. The PostgreSQL Testcontainers test passed against pgvector 16 with all 25 migrations, after Testcontainers was raised to 1.21.4 for Docker Engine 29. The frontend build and 7 tests passed, including deadline rendering. The full Docker Compose stack started healthy, with Flyway at V25 on PostgreSQL. The liveness and OpenAPI smoke checks passed. The Playwright scenario passed after an ambiguous Claims link selector was scoped to the sidebar. Real carrier windows still need confirmation for each insurer.
