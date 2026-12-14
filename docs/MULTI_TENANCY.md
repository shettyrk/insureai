# Multi-tenancy

A public workspace slug selects the registration or sign-in realm. Registration grants the customer role only. A signed access token identifies a user and a rotating server-side session. Each request reloads the active user, role and active tenant. Domain operations obtain the tenant from that authenticated identity. Branches that accept a tenant UUID for onboarding, subscription billing or suspension require platform authorization.

Domain SQL qualifies records by tenant. Customer queries additionally use the owner ID. Inspectors and claims officers can open only their assigned work. A manager can assign staff only after validating the assignee's tenant and role. Claim evidence, assistant queries, downloads, OCR and fraud checks reuse the parent case access check.

The PostgreSQL connection wrapper sets the tenant session variable on **every** runtime connection checkout, including anonymous checkouts. Forced row policies apply to insurance, evidence, AI and servicing tables. Tables involved in pre-authentication and platform administration use explicit service checks. The authenticated payment provider resolves tenant context through a stored order reference and sets the transaction-local tenant before issuing a policy.

Migration and runtime credentials are separate in Compose. The runtime role has no superuser or BYPASSRLS privilege. A future dedicated-database router can select a DataSource at the same authenticated connection boundary. Moving a tenant would also require migrating its metadata, references, encrypted objects and key material.

Application isolation is covered by request tests. A Testcontainers test exercises SQL-level visibility and forbidden writes on a reused PostgreSQL connection. The sandbox lacked Docker access for the latter.

Workspace administrators can deny individual permissions within a role's predefined grants. The role and case-state checks still apply when a permission is enabled. This prevents a configuration change from giving a customer final claim authority. Customer drafts, KYC files, conversations and recovery challenges have independent access checks.
