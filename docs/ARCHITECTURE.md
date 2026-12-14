# Architecture

A single Spring Boot process owns identity and domain transactions. React requests same-origin JSON and private evidence through Nginx. The database remains authoritative for status, payment totals, source references, operation history and notifications.

```mermaid
flowchart LR
  Browser[Role-aware React portal] --> Nginx
  Nginx --> API[Spring Security and domain controllers]
  API --> PG[(PostgreSQL and pgvector)]
  API --> Redis[(Login rate counters)]
  API --> Scan[ClamAV]
  API --> Object[Private S3-compatible store]
  API --> OCR[Poppler and Tesseract]
  API --> Model[Compatible chat, vision and embedding API]
  API --> Orders[Razorpay orders]
  Orders -->|signed webhook| API
  PG --> Relay[Scheduled outbox relay]
  Relay --> MQ[RabbitMQ durable queue]
  API -->|after commit| WS[WebSocket refresh signal]
  WS --> Browser
```

```mermaid
sequenceDiagram
  actor Customer
  participant Portal
  participant Backend
  participant Inspector
  participant Underwriter
  participant Finance
  Customer->>Portal: Select published plan and risk inputs
  Portal->>Backend: Apply using product version
  Backend->>Backend: Calculate quote and retain snapshot
  opt Motor
    Inspector->>Backend: Upload assigned views and submit report
  end
  Underwriter->>Backend: Review and record reason
  Finance->>Backend: Record reconciled receipt
  Backend->>Customer: Issue dated policy
```

```mermaid
stateDiagram-v2
  [*] --> SUBMITTED
  SUBMITTED --> DOCUMENT_VERIFICATION
  DOCUMENT_VERIFICATION --> DOCUMENTS_REQUIRED
  DOCUMENTS_REQUIRED --> DOCUMENT_VERIFICATION
  DOCUMENT_VERIFICATION --> UNDER_REVIEW
  UNDER_REVIEW --> INVESTIGATION_PENDING
  INVESTIGATION_PENDING --> UNDER_REVIEW
  UNDER_REVIEW --> APPROVED
  UNDER_REVIEW --> PARTIALLY_APPROVED
  UNDER_REVIEW --> REJECTED
  APPROVED --> SETTLEMENT_PENDING
  PARTIALLY_APPROVED --> SETTLEMENT_PENDING
  SETTLEMENT_PENDING --> SETTLED
  SETTLED --> CLOSED
  REJECTED --> CLOSED
```

The complete state graph, including inspection and additional-information branches, lives in Cases. Claim rows are locked while evaluating transitions. WebSocket messages carry a refresh signal. The browser re-fetches authorized data using the current access token.

## Source tree

```text
backend/            Spring Boot 3 API (Java 21), Flyway migrations, tests
  src/main/java/io/insureai/       one class per domain area (Cases, Identity, Catalog, ...)
  src/main/resources/db/migration  portable schema migrations (H2 + PostgreSQL)
  src/main/resources/db/vendor     PostgreSQL-only row-level-security policies
frontend/           React 18 + Vite portal, served by Nginx in production
  src/              pages and components
  tests/            jsdom tests run against the built bundle
  e2e/              Playwright scenario run in CI against Docker Compose
deploy/             Compose helpers, AWS ECS and Oracle Cloud release tooling
docs/               architecture, data model, API, operations and status
.github/            CI, image release and deployment workflows
```
