# Provider setup and acceptance

Use the implementation and test inventory in [Development progress](../docs/DEVELOPMENT_PROGRESS.md) to determine which integrations exist in this checkout. This runbook records provider prerequisites and acceptance checks for the target deployment. It does not attest to a successful provider call.

## Local preflight

| Capability | Observation from the build sandbox |
| --- | --- |
| Containers | Docker Compose reported v5.4.0. The Docker daemon denied access to its Unix socket. |
| Database | The host has libpq. The PostgreSQL server, psql, initdb and pgvector extension files were unavailable on the searched executable and system paths. |
| Messaging and cache | RabbitMQ and Redis server executables were unavailable on PATH. |
| Documents | Poppler extracted the title and body text from a system-supplied PDF. Its page rasterizer reported version 26.01.0. The Tesseract executable, language packs and ClamAV scanner were unavailable on the searched paths. |
| Model runtime | Ollama CLI was present. Its request to the local API failed because the sandbox denied the loopback socket. |
| Cloud | AWS CLI and Terraform were unavailable on PATH. No cloud resources were provisioned in this check. |

## PostgreSQL and retrieval

Provision a PostgreSQL instance with pgvector available for the chosen engine version. An administrator can run the following SQL in the application database. On RDS, check extension support for the exact engine version first. [pgvector installation](https://github.com/pgvector/pgvector#installation) · [RDS extension support](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/PostgreSQL.Concepts.General.FeatureSupport.Extensions.html)

```sql
SELECT name, default_version FROM pg_available_extensions WHERE name = 'vector';
CREATE EXTENSION IF NOT EXISTS vector;
SELECT extversion FROM pg_extension WHERE extname = 'vector';
```

Run migrations with a dedicated database owner. Use a separate runtime role with only the required table and sequence privileges. Exercise row-level security using that runtime role. Superusers and roles granted BYPASSRLS bypass policies, and table owners ordinarily bypass policies. Test both tenant A and B using successive requests on a reused connection. For vector queries include identical, highly similar text in both tenants and verify the returned chunk IDs and policy versions. [PostgreSQL row security](https://www.postgresql.org/docs/current/ddl-rowsecurity.html)

## Broker and cache

For RabbitMQ, configure a service account and vhost, durable event queues, bounded retries and a dead-letter exchange with a bound queue. Exercise temporary failure, permanent failure and re-delivery of an already processed event. Verify that retries retain the originating tenant and that consuming a duplicate has one business effect. Dead-letter exchange routing and permissions must cover the destination. For Redis, run two tenants with the same logical cache key and verify isolated reads and invalidation. [RabbitMQ dead lettering](https://www.rabbitmq.com/docs/dlx)

## Private documents and extraction

Provision a private storage bucket in the selected region. Enable versioning, encryption, access logging with sensitive URL data excluded, and restricted access for the application runtime identity. Derive each object key from the authenticated tenant and an application-generated document ID. Issue a short-lived read URL after checking the requesting user's permission on that document. Validate the content fingerprint and scan an upload before release. Confirm access denial for the second tenant, expiration of the URL and retrieval of a historical object version. S3 presigned links can be reused while valid, so protect them as bearer credentials. [Amazon S3 presigned URLs](https://docs.aws.amazon.com/AmazonS3/latest/userguide/using-presigned-url.html)

For text PDFs, verify extraction against known page text. Scanned PDFs require rendering pages before image OCR. Provide the required language data for Tesseract or configure a contracted OCR provider. Test a rotated bilingual bill, an unreadable image and a multi-page scan using synthetic records. Keep extracted amounts, evidence references and confidence available for human correction. [Tesseract input formats](https://tesseract-ocr.github.io/tessdoc/InputFormats.html)

## AI, payments and communications

Run model tests against an authorized endpoint with named text, vision and embedding models. Confirm the configured embedding dimension matches the database. Exercise provider errors, invalid structured responses, missing citations, inaccessible source versions and a document containing untrusted instructions. A model timeout must leave the business decision available for authorized human review.

For a Razorpay sandbox rehearsal, create a server-side order from the stored premium, exercise test checkout and deliver signed webhooks to an HTTPS endpoint. Verify the raw request before parsing, reconcile the order, currency and captured amount, then retry the same event and confirm there is exactly one payment entry. Test failed and refunded states separately. Subscription charges use a separate ledger from policy premiums. [Razorpay checkout integration](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/) · [Razorpay webhook validation](https://razorpay.com/docs/webhooks/validate-test/)

Configure designated test recipients for email and SMS. Verify both delivery and failed-delivery handling, notification preferences and absence of sensitive medical information in message previews. Check that reconnecting an authenticated WebSocket client never reveals another account's notifications.

## AWS release evidence

Select the account, region, TLS domain, private subnets, container registry and database restore target. Inject provider secrets at runtime. On ECS, the task role grants application-level access such as private bucket operations. The execution role provides deployment permissions such as pulling the image. Record image digests, migration version, health check results, backup restore time and the synthetic cross-tenant smoke results for each environment. [Amazon ECS task roles](https://docs.aws.amazon.com/AmazonECS/latest/developerguide/task-iam-roles.html)

## Checkout and refund contract

The portal loads hosted checkout on an explicit payment action. A signed capture webhook issues the policy. Finance creates a refund against a cancelled policy and dispatches it with a stable refund request identifier. Verify duplicate delivery and final provider status in staging. [Hosted checkout](https://hdfcbank-collectnow-docs.razorpay.com/payments/server-integration/python/integration-steps/) · [Refund idempotency](https://hdfcbank-collectnow-docs.razorpay.com/api/refunds/normal-refunds-idempotent/)
