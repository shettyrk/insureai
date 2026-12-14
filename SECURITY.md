# Security

The API uses BCrypt password hashes, signed expiring JWTs, hashed rotating refresh tokens and account/tenant suspension checks. Sensitive actions have server-side role and object-scope checks. Password recovery and verification challenges are random, hashed, single-use and time-limited. Redis can throttle attempts by a workspace and hashed account key. Nginx also bounds public authentication traffic.

The browser stores tokens in memory and uses Authorization headers. Same-origin routing avoids a broad CORS policy. Authentication endpoints use explicit JSON bodies. Private evidence downloads require authenticated authorization or a 60-second signed link bound to a live session and return an attachment with no-store caching. Uploads have size, declared MIME and signature checks and use ClamAV INSTREAM before storage. Development tests opt into the unscanned fixture path. Keep that setting disabled for shared deployments.

AES-256-GCM protects selected sensitive payloads with independently generated nonces. Keep signing and data encryption keys separate. A database restore requires the original data key. Production infrastructure must add managed key custody, key versioning and rotation, encrypted disks, TLS, restricted service networks and an evidence retention schedule.

The current runtime schema grants broad table permissions to its service account. RLS protects many domain tables, while identity, outbox and billing paths rely on application checks. Before external rollout, verify privileges against the deployment, exercise backup restoration and tenant suspension, review model-provider contracts, and validate applicable Indian insurance and privacy obligations with qualified reviewers. No regulatory certification has been obtained.

Outstanding controls include multilevel permission delegation, comprehensive withdrawal enforcement, automated deletion/legal hold, tamper-resistant external audit storage, stronger isolation of untrusted parsers, full rate-limit/load validation and independent security review.
