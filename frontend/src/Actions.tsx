
import { Compare } from "./Extras";
import { useState } from "react";
import { api, get, post, message, queries } from "./api";
import { Form, Data, field, type Values, type Field } from "./forms";
const riskFields = [
  field("age", "Age (years)", "number"),
  field("members", "Insured members", "number"),
  field("insuredValue", "Requested coverage (INR)", "number"),
  {
    ...field(
      "rating",
      "Rating choices (attribute=value, one per line)",
      "area",
    ),
    optional: true,
  },
];
const risk = (v: Values) => ({
  age: +v.age,
  members: +v.members,
  insuredValue: +v.insuredValue,
  preferences: (v.preferences || "")
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean),
  providerConsent: v.providerConsent === "Yes",
  attributes: Object.fromEntries(
    (v.rating || "")
      .split("\n")
      .filter(Boolean)
      .map((line) => line.split("=").map((x) => x.trim())),
  ),
});
const roles = [
  "TENANT_ADMIN",
  "INSURANCE_AGENT",
  "INSPECTOR",
  "UNDERWRITER",
  "CLAIMS_OFFICER",
  "CLAIMS_MANAGER",
  "FRAUD_INVESTIGATOR",
  "FINANCE_OFFICER",
];
const personFields = [
  field("name", "Full name"),
  field("email", "Email", "email"),
  field("password", "Initial password (12+ characters)", "password"),
];
const person = (v: Values) => ({
  name: v.name,
  email: v.email,
  password: v.password,
});
export function Actions({
  page,
  role,
  row,
}: {
  page: string;
  role: string;
  row?: Record<string, any>;
}) {
  const [output, setOutput] = useState<any>();
  const [conversation, remember] = useState<string>();
  const [error, setError] = useState("");
  const customer = ["CUSTOMER", "CORPORATE_CUSTOMER"].includes(role);
  const id = row?.id,
    path = "/" + page + "/" + id;
  const form = (
    title: string,
    fields: Field[],
    submit: (v: Values) => Promise<unknown>,
    button = title,
  ) => (
    <Form
      key={title}
      {...{ title, fields, submit, button }}
      after={setOutput}
    />
  );
  const reason = [field("reason", "Reason or findings", "area")];
  const question = [
    field("question", "Your question", "area"),
    field(
      "consent",
      "Share question and clauses with configured AI provider?",
      "text",
      ["No", "Yes"],
    ),
  ];
  const ask = async (v: Values) => {
    const response = await post(path + "/assistant", {
      question: v.question,
      providerConsent: v.consent === "Yes",
      conversationId: conversation,
    });
    remember(response.conversationId);
    return response;
  };
  return (
    <div className="action-stack">
      {page === "tenants" &&
        role === "SUPER_ADMIN" &&
        form(
          "Create workspace",
          [
            field("slug", "Workspace code"),
            field("company", "Company name"),
            ...personFields,
          ],
          (v) =>
            post("/tenants", {
              slug: v.slug,
              name: v.company,
              admin: person(v),
            }),
        )}
      {page === "tenants" &&
        id &&
        role === "SUPER_ADMIN" &&
        form(
          "Update subscription",
          [
            field("subscription", "Plan", "text", [
              "TRIAL",
              "MONTHLY",
              "ANNUAL",
              "SUSPENDED",
            ]),
            field("active", "Access", "text", ["Enabled", "Suspended"]),
          ],
          (v) =>
            api
              .put(path, undefined, {
                params: {
                  active: v.active === "Enabled",
                  subscription: v.subscription,
                },
              })
              .then((r) => r.data.data),
        )}
      {page === "employees" &&
        role === "TENANT_ADMIN" &&
        form(
          "Add employee",
          [...personFields, field("role", "Role", "text", roles)],
          (v) => post("/employees", { person: person(v), role: v.role }),
        )}
      {page === "products" &&
        role === "TENANT_ADMIN" &&
        !id &&
        form(
          "Create product version",
          [
            field("code", "Product code"),
            field("name", "Product name"),
            field("vertical", "Category", "text", ["MOTOR", "HEALTH"]),
            field(
              "terms",
              "Approved benefits, exclusions and required evidence",
              "area",
            ),
            ...[
              "coverage",
              "baseRate",
              "percentRate",
              "taxRate",
              "minAge",
              "maxAge",
              "durationMonths",
            ].map((n) =>
              field(
                n,
                n.replace(/[A-Z]/g, (m) => " " + m.toLowerCase()),
                "number",
              ),
            ),
          ],
          (v) => post("/products", v),
          "Save draft",
        )}
      {page === "products" &&
        id &&
        role === "TENANT_ADMIN" &&
        form(
          row.status === "DRAFT" ? "Publish product" : "Retire product",
          [],
          () =>
            post(path + "/" + (row.status === "DRAFT" ? "publish" : "retire")),
        )}
      {page === "products" &&
        id &&
        form("Policy advisor", question, ask, "Find supporting clauses")}
      {page === "advisor" &&
        form(
          "Compare eligible plans",
          [
            field("vertical", "Insurance category", "text", [
              "MOTOR",
              "HEALTH",
            ]),
            ...riskFields,
            field("budget", "Budget (INR)", "number"),
            {
              ...field(
                "preferences",
                "Coverage preferences, separated by commas",
              ),
              optional: true,
            },
            field(
              "providerConsent",
              "Use configured AI to explain matches?",
              "text",
              ["No", "Yes"],
            ),
          ],
          (v) =>
            post(
              "/recommendations?vertical=" +
                v.vertical +
                "&budget=" +
                encodeURIComponent(v.budget),
              risk(v),
            ),
          "Compare plans",
        )}
      {page === "profile" &&
        form(
          "Customer profile",
          [
            field("address", "Address", "area"),
            field("nominee", "Nominee"),
            ...["dependents", "vehicle", "health"].map((n) => ({
              ...field(n, n[0].toUpperCase() + n.slice(1)),
              optional: true,
            })),
            field("consent", "I consent to processing these details", "text", [
              "No",
              "Yes",
            ]),
          ],
          (v) =>
            api
              .put("/profile", { ...v, consent: v.consent === "Yes" })
              .then((r) => r.data.data),
        )}
      {page === "policies" &&
        id &&
        role === "UNDERWRITER" &&
        row.status === "UNDER_REVIEW" &&
        form(
          "Underwriting decision",
          [
            field("decision", "Decision", "text", ["Approve", "Decline"]),
            ...reason,
          ],
          (v) =>
            post(path + "/underwrite?approve=" + (v.decision === "Approve"), {
              reason: v.reason,
            }),
        )}
      {page === "policies" &&
        id &&
        role === "FINANCE_OFFICER" &&
        row.status === "AWAITING_PAYMENT" &&
        form(
          "Record reconciled payment",
          [field("reason", "Verified receipt reference")],
          (v) => post(path + "/record-payment", v),
        )}
      {page === "policies" &&
        id &&
        customer &&
        ["ACTIVE","LINKED","CANCELLED"].includes(row.status) &&
        form(
          row.status === "LINKED" ? "Open assistance case" : "Submit claim",
          [
            field(
              "kind",
              "Claim type",
              "text",
              row.vertical === "MOTOR"
                ? ["MOTOR"]
                : ["CASHLESS", "REIMBURSEMENT"],
            ),
            field("incidentDate", "Incident date", "date"),
            field("amount", "Claimed amount (INR)", "number"),
            field("description", "Incident or hospitalization details", "area"),
          ],
          (v) => post("/claims", { ...v, policyId: id }),
        )}
      {id &&
        ((page === "claims" && role === "CLAIMS_MANAGER") ||
          (page === "inspections" &&
            ["UNDERWRITER", "TENANT_ADMIN"].includes(role))) &&
        form(
          "Assign employee",
          [field("employee", "Employee ID (from employee directory)")],
          (v) =>
            post(path + "/assign?employee=" + encodeURIComponent(v.employee)),
        )}
      {id &&
        page === "inspections" &&
        role === "INSPECTOR" &&
        row.status === "ASSIGNED" &&
        form("Complete inspection", reason, (v) => post(path + "/report", v))}
      {id &&
        page === "claims" &&
        form("Case summary", [], () => get(path + "/summary"))}
      {id &&
        page === "claims" &&
        form("Claim assistant", question, ask, "Find policy clauses")}
      {id &&
        page === "claims" &&
        ["CLAIMS_MANAGER", "CLAIMS_OFFICER", "FRAUD_INVESTIGATOR"].includes(
          role,
        ) &&
        form("Investigate evidence", [], () => get(path + "/fraud"))}
      {id &&
        page === "claims" &&
        form(
          "Record workflow action",
          [
            field(
              "status",
              "Next status",
              "text",
              customer
                ? ["DOCUMENT_VERIFICATION"]
                : role === "FINANCE_OFFICER"
                  ? ["SETTLEMENT_PENDING", "SETTLED"]
                  : [
                      "DOCUMENT_VERIFICATION",
                      "DOCUMENTS_REQUIRED",
                      "UNDER_REVIEW",
                      "INSPECTION_PENDING",
                      "INVESTIGATION_PENDING",
                      "ADDITIONAL_INFORMATION_REQUIRED",
                      ...(role === "CLAIMS_MANAGER"
                        ? [
                            "APPROVED",
                            "PARTIALLY_APPROVED",
                            "REJECTED",
                            "CLOSED",
                          ]
                        : []),
                    ],
            ),
            ...reason,
            {
              ...field(
                "approvedAmount",
                "Approved amount for decision (INR)",
                "number",
              ),
              optional: true,
            },
          ],
          (v) =>
            post(path + "/transition", {
              ...v,
              approvedAmount: v.approvedAmount || null,
            }),
        )}
      {id && ["claims", "inspections"].includes(page) && (
        <section className="card">
          <h2>Case evidence</h2>
          <button
            className="btn secondary"
            onClick={async () => {
              try {
                setOutput(await get(path + "/documents"));
              } catch (e) {
                setError(message(e));
              }
            }}
          >
            View documents
          </button>
          <form
            onSubmit={async (e) => {
              e.preventDefault();
              const body = new FormData(e.currentTarget);
              try {
                setOutput(await post(path + "/documents", body));
                setError("");
                await queries.invalidateQueries();
              } catch (e) {
                setError(message(e));
              }
            }}
          >
            <label>
              Evidence type
              {page === "inspections" ? (
                <select name="label">
                  {[
                    "FRONT",
                    "REAR",
                    "LEFT",
                    "RIGHT",
                    "DASHBOARD",
                    "VIN",
                    "DAMAGE",
                  ].map((v) => (
                    <option key={v}>{v}</option>
                  ))}
                </select>
              ) : (
                <input name="label" required />
              )}
            </label>
            <label>
              File
              <input
                type="file"
                name="file"
                required
                accept={
                  page === "claims"
                    ? "application/pdf,image/jpeg,image/png"
                    : "image/jpeg,image/png"
                }
              />
            </label>
            <button type="submit">Upload evidence</button>
          </form>
          {[
            "CLAIMS_MANAGER",
            "CLAIMS_OFFICER",
            "UNDERWRITER",
            "INSPECTOR",
          ].includes(role) &&
            form(
              "Analyze document",
              [
                field("document", "Document ID"),
                field("consent", "Provider processing authorized", "text", [
                  "No",
                  "Yes",
                ]),
              ],
              (v) =>
                post(
                  "/documents/" +
                    encodeURIComponent(v.document) +
                    "/analyze?providerConsent=" +
                    (v.consent === "Yes"),
                ),
            )}
        </section>
      )}
      {id &&
        ["inspections", "claims"].includes(page) &&
        [
          "INSPECTOR",
          "UNDERWRITER",
          "CLAIMS_MANAGER",
          "CLAIMS_OFFICER",
        ].includes(role) &&
        form(
          "Review AI assessment",
          [
            field("assessment", "Assessment ID"),
            field("outcome", "Finding", "text", [
              "CONFIRMED",
              "CORRECTED",
              "DISMISSED",
            ]),
            ...reason,
          ],
          (v) =>
            post("/assessments/" + v.assessment + "/review", {
              outcome: v.outcome,
              reason: v.reason,
            }),
        )}
      {error && <p role="alert">{error}</p>}
      {output !== undefined && (
        <section className="card">
          <h2>{page === "advisor" ? "Plan comparison" : "Result"}</h2>
          {Array.isArray(output) && !output.length ? (
            <p>No matching records.</p>
          ) : page === "advisor" && Array.isArray(output) ? (
            <Compare rows={output} />
          ) : (
            <Data value={output} />
          )}
        </section>
      )}
    </div>
  );
}
