# Database design

Flyway applies shared relational migrations and PostgreSQL-specific vector and RLS migrations. UUID primary keys and tenant-qualified foreign keys prevent, for example, a claim referencing a policy belonging to a different company. Amounts use fixed-point decimals. Duplicate receipts and duplicate renewal applications have database uniqueness constraints.

```mermaid
erDiagram
 TENANTS ||--o{ USERS : employs
 USERS ||--o{ REFRESH_TOKENS : authenticates
 TENANTS ||--o{ PRODUCT_VERSIONS : publishes
 PRODUCT_VERSIONS ||--o{ REQUIRED_DOCUMENTS : specifies
 PRODUCT_VERSIONS ||--o{ AI_KNOWLEDGE_DOCUMENTS : approves
 AI_KNOWLEDGE_DOCUMENTS ||--o{ AI_DOCUMENT_CHUNKS : contains
 PRODUCT_VERSIONS ||--o{ POLICIES : underwrites
 USERS ||--o{ POLICIES : owns
 POLICIES ||--o| INSPECTIONS : requires
 POLICIES ||--o| POLICY_PAYMENTS : receives
 POLICIES ||--o{ CLAIMS : covers
 CLAIMS ||--o{ DOCUMENTS : supports
 INSPECTIONS ||--o{ DOCUMENTS : photographs
 DOCUMENTS ||--o{ AI_ASSESSMENT_RECORDS : produces
 CLAIMS ||--o{ CLAIM_NOTES : records
 CLAIMS ||--o{ CLAIM_DEADLINE_REMINDERS : reminds
 POLICIES ||--o{ POLICY_CHANGES : requests
 TENANTS ||--o{ BILLING_INVOICES : receives
```

The SQL migrations are the complete schema. Identity challenges store only token digests. Policy snapshots capture approved wording, rates, version and eligibility at application time. Quote history on each application includes the original inputs and line items. Published pricing changes require a new product revision. Endorsement narratives and cancellations are tracked independently of the original snapshot.

Customer profile content, uploaded bytes, claim narratives, observations and audit reasons use authenticated encryption. The encrypted database evidence fallback is intended for local use. Object storage stores encrypted bytes under a tenant and case prefix. Claim financials, searchable metadata and workflow states remain queryable for operations.

Shared migrations are in [db/migration](../backend/src/main/resources/db/migration). PostgreSQL extension and policy DDL are in [db/vendor/postgresql](../backend/src/main/resources/db/vendor/postgresql).

Claim drafts contain encrypted customer-owned content. Submission validates the full payload, reruns coverage checks and links the draft to one submitted claim. Drafts stay outside operational case counts. An idempotency receipt locks customer submissions against concurrent replay. Finance receipts distinguish reconciled manual payments from signed gateway captures. Refunds reference a captured payment on an authorized cancellation.

Migration V23 adds an optional AES-GCM-encrypted filing acknowledgement to each claim. For insurer-linked cases it stores the reference and filing date supplied by the customer. The claim row's existing tenant isolation covers the new field. The generic claim-detail response omits the ciphertext. The case summary exposes the acknowledgement through the existing case access checks.

Migration V24 adds claim_deadline_reminders, keyed by tenant, claim and deadline step, so the maintenance job sends each filing-deadline reminder once. PostgreSQL migration V25 enables forced tenant row-level security on it. The deadline windows themselves live in the linked policy snapshot, so existing cases keep the windows of the version they were opened against.
