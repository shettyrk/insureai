# Insurer connections and claim assistance

A customer opens **Policies**, selects a connected insurer and presents a single-use lookup code from that insurer. InsureAI checks the policyholder email against the verified workspace account. Under **Claims**, each assistance case uses the retrieved terms, filing instructions and checklist from its linked policy version. Uploads clear matching checklist labels. Reviewers assess the contents separately. The customer files through the channel specified by the insurer. Filing, status synchronization and settlement at the carrier require separate integrations.

## Connect a carrier

Obtain the carrier's authorization, sandbox endpoint and supported consent flow. Implement a carrier-side or approved integration adapter if its native protocol differs from the contract below. The adapter must redeem the code, check its scope and policy binding, and return the coverage period applicable to the requested version, including any early termination. A carrier whose API cannot establish this information should remain disconnected.

On the backend, set the following Spring properties through a secrets manager or protected runtime configuration. For Compose, supply the equivalent object in the **INSURER_PARTNERS_JSON** environment variable. Protect access to the host environment. Replace TENANT_UUID with the workspace UUID. The browser receives only the configured insurer names.

```json
{
  "insureai.partners.TENANT_UUID.insurers": "carrier-a,carrier-b",
  "insureai.partners.TENANT_UUID.carrier-a.url": "https://adapter.example.invalid/policy-lookup",
  "insureai.partners.TENANT_UUID.carrier-a.token": "<server-side partner credential>"
}
```

Configure a URL and credential for each listed carrier. The backend sends an HTTPS POST with bearer authentication and a JSON body containing policyNumber and consentCode. The adapter must return HTTP 200 with this shape. All values below are illustrative fixtures.

```json
{
  "holderEmail": "holder@example.test", "policyNumber": "DEMO-1",
  "version": "2026-01", "name": "Fixture policy", "vertical": "MOTOR",
  "from": "2026-01-01", "until": "2026-12-31",
  "terms": "Fixture clause text.", "requiredDocuments": ["Repair invoice"],
  "claimInstructions": "Filing instructions supplied by the carrier."
}
```

Optionally return filingWindows to give customers dated deadlines. It is keyed by MOTOR, CASHLESS or REIMBURSEMENT. Each value can hold notifyWithinDays (the window to report the claim to the carrier) and documentsWithinDays (the window to submit complete documents). Both are counted in calendar days from the incident date and range from 0 to 365. For example, `"filingWindows": {"MOTOR": {"notifyWithinDays": 2, "documentsWithinDays": 30}}`. Use the carrier's published claim-intimation rules. Omit the field when they are not confirmed.

Return MOTOR or HEALTH. The checklist and instructions must apply to the linked coverage. Use requiredDocuments for shared labels and the optional documentsByClaimType object for additional MOTOR, CASHLESS or REIMBURSEMENT label arrays. Delegated family access and automatic carrier updates are outstanding. Issue a new version when terms or requirements change. A repeated lookup of the same version reuses the local snapshot. Existing cases keep their original version.

Validate a matching holder, mismatched holder, expired consent, unavailable carrier and repeat lookup in the carrier sandbox before enabling that carrier. Verify the filing instructions with the carrier. No carrier credentials or live carrier integration were available for this implementation.

Under **Claims**, open a case and select **Download preparation summary** to save a text copy for filing. It contains the reported incident and amount, the recorded policy version, filing instructions when available and an evidence checklist. Supply original evidence separately when the insurer requests it.

After filing with the insurer, select **Record filing with insurer** and enter the reference and filing date from its acknowledgement. The portal and exported summary identify this information as customer-reported. The workspace case status is independent of that entry.

## Filing deadlines and reminders

When the linked policy version carries filingWindows, each case shows **Insurer deadlines** with the due date and days remaining. The preparation summary includes the same list. Recording a filing acknowledgement completes the notification step. Uploading every checklist label completes the document step. The hourly maintenance job sends one in-app reminder for each open step, starting two days before the due date or as soon as a step is overdue. Customers who enabled email or SMS also receive it on those channels. Policies linked before this field existed show no deadlines until the customer links a new version.
