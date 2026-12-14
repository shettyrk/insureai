# Implementation decisions

* Use a modular monolith in one Java package with explicit domain controllers and shared authorization helpers. Spring Boot configures JPA and transaction management. Inbox reads use Spring Data JPA with a separate response DTO. Most other domain operations use parameterized JdbcTemplate SQL so tenant predicates, totals and locking are visible at the point of use.
* Pin Java 21 and Spring Boot 3.3.5 to the build environment's available dependencies. Evaluate a supported patched release and run dependency scanning before production rollout.
* Use independent business and evidence tables with encrypted structured profile details. Product wording is a text field, with normalized required documents, rating configuration and reference chunks. This supports the delivered workflows with fewer tables than the proposed target schema.
* Store browser tokens in memory. Page reload requires a new sign-in. A short-lived signed JWT is tied to a server-side session for immediate revocation. Browser clients call same-origin APIs.
* Use compatible HTTP model endpoints, with a restricted passage-selection response for policy questions. AI configuration begins disabled per tenant. When no provider is available, display the retrieval method and exact clauses.
* Keep premium capture and settlement separate. A recorded settlement represents a finance officer's attestation. No bank-transfer API runs when changing a claim status.
* Store outbound event metadata transactionally and retry delivery through RabbitMQ's management HTTP API. Consumers must deduplicate by event ID. Each API instance currently sends WebSocket refresh signals to its own local connections.
* Use H2 in PostgreSQL mode for repeatable in-process tests. Real PostgreSQL, pgvector and RLS behavior require a separate integration test. Docker and AWS deployment are distinct acceptance checks.
