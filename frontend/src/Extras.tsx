import { download } from "./download";
import Recharts from "recharts";
import { useState, useEffect } from "react";
import { useQuery } from "@tanstack/react-query";
import { api, post, get, queries, message } from "./api";
import { Form, field, Data, type Field } from "./forms";
export function LiveSignal() {
  useEffect(() => {
    let stopped = false,
      socket: WebSocket | undefined,
      timer: ReturnType<typeof setTimeout>;
    const connect = async () => {
      try {
        const ticket = await post("/notifications/ticket");
        if (stopped) return;
        socket = new WebSocket(
          (location.protocol === "https:" ? "wss://" : "ws://") +
            location.host +
            "/ws/notifications",
          ticket,
        );
        socket.onmessage = () => {
          queries.invalidateQueries({ queryKey: ["notifications"] });
          queries.invalidateQueries({ queryKey: ["stats"] });
        };
        socket.onclose = () => {
          if (!stopped) timer = setTimeout(connect, 15000);
        };
      } catch {
        if (!stopped) timer = setTimeout(connect, 30000);
      }
    };
    connect();
    return () => {
      stopped = true;
      clearTimeout(timer);
      socket?.close();
    };
  }, []);
  return null;
}
export function BrandName() {
  const q = useQuery({
    queryKey: ["settings"],
    queryFn: () => get("/settings"),
  });
  return (
    <span
      style={{
        borderLeft: "3px solid " + (q.data?.accent || "#195ba5"),
        paddingLeft: 8,
      }}
    >
      {q.data?.brand_name || "Workspace"}
    </span>
  );
}
export function Extras({
  page,
  role,
  row,
}: {
  page: string;
  role: string;
  row?: Record<string, any>;
}) {
  const [result, show] = useState<any>();
  const id = row?.id,
    path = "/" + page + "/" + id;
  const form = (
    title: string,
    fields: Field[],
    submit: (v: Record<string, string>) => Promise<unknown>,
  ) => <Form key={title} {...{ title, fields, submit }} after={show} />;
  const reason = [field("reason", "Documented reason", "area")];
  return (
    <div className="action-stack">
      {page === "settings" && role === "TENANT_ADMIN" && (
        <>
          {form("Review role permissions", [], () => get("/permissions"))}
          {form(
            "Change role permission",
            [
              field("role", "Role code"),
              field("permission", "Permission code"),
              field("enabled", "Permission", "text", ["Enabled", "Denied"]),
            ],
            (v) =>
              api
                .put("/permissions", null, {
                  params: { ...v, enabled: v.enabled === "Enabled" },
                })
                .then((r) => r.data.data),
          )}
          {form("Review workflow", [], () => get("/workflow"))}
          {form(
            "Configure claim review",
            [
              field("hours", "SLA hours", "number"),
              {
                ...field("limit", "Manager approval limit (INR)", "number"),
                optional: true,
              },
              {
                ...field(
                  "disabled",
                  "Disabled transitions, FROM > TO, one per line",
                  "area",
                ),
                optional: true,
              },
            ],
            (v) =>
              api
                .put("/workflow", {
                  reviewHours: +v.hours,
                  managerLimit: v.limit || null,
                  transitions: (v.disabled || "")
                    .split("\n")
                    .filter(Boolean)
                    .map((s) => {
                      const [from, to] = s.split(">").map((x) => x.trim());
                      return { from, to, enabled: false };
                    }),
                })
                .then((r) => r.data.data),
          )}
        </>
      )}
      {page === "policies" &&
        id &&
        role.includes("CUSTOMER") &&
        ["ACTIVE","LINKED","CANCELLED"].includes(row.status) &&
        form(
          "Start claim draft",
          [
            {
              ...field("description", "Incident details so far", "area"),
              optional: true,
            },
          ],
          (v) =>
            post("/claim-drafts", { policyId: id, description: v.description }),
        )}
      {page === "claim-drafts" && id && (
        <>
          {form(
            "Update draft",
            [
              field("kind", "Claim type", "text", [
                "MOTOR",
                "CASHLESS",
                "REIMBURSEMENT",
              ]),
              field("incidentDate", "Incident date", "date"),
              field("amount", "Claimed amount", "number"),
              field("description", "Incident details", "area"),
            ],
            (v) =>
              api
                .put(path, { ...v, policyId: row.policy_id })
                .then((r) => r.data.data),
          )}
          {form("Submit completed draft", [], () => post(path + "/submit"))}
        </>
      )}
      {page === "profile" && (
        <>
          {form("Customer intake history", [], () => get("/profile/intake"))}
          {form(
            "Add an address",
            [
              field("label", "Address label"),
              field("address", "Street, city and postal code", "area"),
            ],
            (v) => post("/profile/addresses", v),
          )}
          {form(
            "Add a family member",
            [
              field("name", "Name"),
              field("relationship", "Relationship"),
              field("age", "Age", "number"),
              field("nominee", "Nominee", "text", ["No", "Yes"]),
            ],
            (v) =>
              post("/profile/family", { ...v, nominee: v.nominee === "Yes" }),
          )}
          {form(
            "Processing consent",
            [
              field("purpose", "Purpose", "text", [
                "KYC",
                "PROFILE",
                "HEALTH",
                "AI",
              ]),
              field("granted", "Decision", "text", ["Grant", "Withdraw"]),
            ],
            (v) =>
              post("/profile/consents", {
                purpose: v.purpose,
                granted: v.granted === "Grant",
              }),
          )}
          <section className="card">
            <h2>Submit KYC evidence</h2>
            <form
              onSubmit={async (e) => {
                e.preventDefault();
                try {
                  show(
                    await post(
                      "/profile/kyc/documents",
                      new FormData(e.currentTarget),
                    ),
                  );
                } catch (err) {
                  show(message(err));
                }
              }}
            >
              <label>
                Evidence type
                <select name="kind">
                  {["IDENTITY", "ADDRESS", "CORPORATE"].map((k) => (
                    <option key={k}>{k}</option>
                  ))}
                </select>
              </label>
              <label>
                Document
                <input
                  required
                  type="file"
                  name="file"
                  accept="application/pdf,image/jpeg,image/png"
                />
              </label>
              <button type="submit">Submit for verification</button>
            </form>
          </section>
        </>
      )}
      {page === "customers" && id && role === "TENANT_ADMIN" && (
        <>
          {form("Read KYC submission", [], () => get(path + "/kyc"))}
          {form(
            "Review KYC",
            [
              field("approve", "Decision", "text", [
                "Verify",
                "Request information",
              ]),
              ...reason,
            ],
            (v) =>
              post(path + "/kyc/review?approve=" + (v.approve === "Verify"), {
                reason: v.reason,
              }),
          )}
        </>
      )}
      {page === "policies" &&
        id &&
        row.status === "CANCELLED" &&
        role === "FINANCE_OFFICER" &&
        form(
          "Request premium refund",
          [field("amount", "Refund amount (INR)", "number"), ...reason],
          (v) => post(path + "/refunds", v),
        )}
      {page === "refunds" &&
        id &&
        row.status === "REQUESTED" &&
        role === "FINANCE_OFFICER" &&
        form("Send authorized refund", [], () => post(path + "/send"))}
      {page === "notifications" && (
        <>
          {form(
            "Verify mobile number",
            [field("phone", "Mobile number with country code")],
            (v) => post("/notifications/verify-phone", v),
          )}
          {form(
            "Notification preferences",
            [
              field("email", "Email updates", "text", ["Off", "On"]),
              field("sms", "SMS updates", "text", ["Off", "On"]),
              { ...field("phone", "Verified mobile number"), optional: true },
              { ...field("code", "Verification code"), optional: true },
            ],
            (v) =>
              api
                .put("/notifications/preferences", {
                  email: v.email === "On",
                  sms: v.sms === "On",
                  phone: v.phone || null,
                  code: v.code || null,
                })
                .then((r) => r.data.data),
          )}
        </>
      )}
      {page === "claims" &&
        role === "CLAIMS_MANAGER" &&
        form("Overdue cases", [], () => get("/claims/overdue"))}
      {page === "claims" &&
        id &&
        role === "CLAIMS_MANAGER" &&
        form("Escalate claim", reason, (v) => post(path + "/escalate", v))}
      {page === "settings" &&
        role === "TENANT_ADMIN" &&
        form(
          "Workspace preferences",
          [
            field("brandName", "Workspace display name"),
            { ...field("accent", "Brand colour", "color"), initial: "#195ba5" },
            field("ai", "External AI processing", "text", [
              "Disabled",
              "Enabled",
            ]),
          ],
          (v) =>
            api
              .put("/settings", {
                brandName: v.brandName,
                accent: v.accent,
                aiEnabled: v.ai === "Enabled",
              })
              .then((r) => r.data.data),
        )}
      {page === "subscription-plans" &&
        role === "SUPER_ADMIN" &&
        form(
          "Add subscription plan",
          [
            field("code", "Plan code"),
            field("label", "Plan name"),
            field("monthly", "Monthly fee", "number"),
            field("annual", "Annual fee", "number"),
          ],
          (v) => post("/subscription-plans", v),
        )}
      {page === "tenants" &&
        id &&
        role === "SUPER_ADMIN" &&
        form(
          "Issue billing invoice",
          [
            field("planId", "Subscription plan ID"),
            field("frequency", "Billing period", "text", ["MONTHLY", "ANNUAL"]),
            field("start", "Period start", "date"),
          ],
          (v) => post(path + "/invoice?" + new URLSearchParams(v)),
        )}
      {["customers", "employees"].includes(page) &&
        id &&
        role === "TENANT_ADMIN" &&
        form(
          "Account access",
          [field("active", "Status", "text", ["Enabled", "Suspended"])],
          (v) =>
            api
              .put(
                "/users/" + id + "/active?active=" + (v.active === "Enabled"),
              )
              .then((r) => r.data.data),
        )}
      {page === "products" &&
        id &&
        role === "TENANT_ADMIN" &&
        row.status === "DRAFT" && (
          <>
            {form(
              "Required claim documents",
              [field("labels", "Evidence labels, one per line", "area")],
              (v) =>
                api
                  .put(
                    path + "/checklist",
                    v.labels
                      .split("\n")
                      .map((x) => x.trim())
                      .filter(Boolean),
                  )
                  .then((r) => r.data.data),
            )}
            {form(
              "Approve policy reference",
              [
                field("title", "Document title"),
                field("text", "Approved document text", "area"),
                field("approval", "Approval", "text", ["Pending", "Approved"]),
              ],
              (v) =>
                post(path + "/knowledge", {
                  title: v.title,
                  text: v.text,
                  approved: v.approval === "Approved",
                }),
            )}
          </>
        )}
      {["claims", "inspections"].includes(page) &&
        id &&
        form(
          "Download private evidence",
          [field("doc", "Document ID")],
          async (v) => {
            const link = await post("/documents/" + v.doc + "/link");
            const anchor = document.createElement("a");
            anchor.href = link.url;
            anchor.download = v.doc;
            anchor.click();
            return "Download started";
          },
        )}
      {["claims", "inspections"].includes(page) &&
        id &&
        [
          "CLAIMS_MANAGER",
          "CLAIMS_OFFICER",
          "UNDERWRITER",
          "INSPECTOR",
        ].includes(role) &&
        form("Read evidence assessments", [field("doc", "Document ID")], (v) =>
          get("/documents/" + v.doc + "/assessments"),
        )}
      {page === "claims" && id && (
        <>
          {form("Claim timeline", [], () => get(path + "/history"))}
          {form("Check missing documents", [], () => get(path + "/missing"))}
          {["CLAIMS_OFFICER", "CLAIMS_MANAGER", "FRAUD_INVESTIGATOR"].includes(
            role,
          ) && (
            <>
              {form("Add internal note", reason, (v) =>
                post(path + "/notes", v),
              )}
              {form("Read internal notes", [], () => get(path + "/notes"))}
            </>
          )}
        </>
      )}
      {page === "policies" && id && row.status !== "LINKED" && (
        <>
          {row.effective_from &&
            form("Download certificate", [], async () => {
              const r = await api.get(path + "/certificate", {
                responseType: "blob",
              });
              download(r.data, "policy-" + id + ".txt");
              return "Downloaded";
            })}
          {form("View change requests", [], () => get(path + "/changes"))}
          {role.includes("CUSTOMER") &&
            row.status === "ACTIVE" &&
            form(
              "Request policy change",
              [
                field("kind", "Type", "text", ["ENDORSEMENT", "CANCELLATION"]),
                ...reason,
              ],
              (v) => post(path + "/changes", v),
            )}
          {role === "UNDERWRITER" &&
            form(
              "Review change request",
              [
                field("changeId", "Request ID"),
                field("decision", "Decision", "text", ["Approve", "Decline"]),
                ...reason,
              ],
              (v) =>
                post(
                  "/policy-changes/" +
                    v.changeId +
                    "/review?approve=" +
                    (v.decision === "Approve"),
                  { reason: v.reason },
                ),
            )}
        </>
      )}
      {page === "advisor" &&
        form("Recommendation history", [], () =>
          get("/recommendations/history"),
        )}
      {result !== undefined && (
        <section className="card">
          <h2>Result</h2>
          <Data value={result} />
        </section>
      )}
    </div>
  );
}
export function Reports({ data }: { data: any }) {
  const { ResponsiveContainer, LineChart, Line, XAxis, YAxis, Tooltip } =
    Recharts;
  const monthly = data.monthlyPremium.map(
    (r: { yr: number; mo: number; premium: number }) => ({
      period: r.yr + "-" + String(r.mo).padStart(2, "0"),
      premium: Number(r.premium),
    }),
  );
  const statuses = data.claimStatuses as { status: string; quantity: number }[];
  const maximum = Math.max(1, ...statuses.map((r) => r.quantity));
  return (
    <>
      <section className="card">
        <div className="card-head">
          <h2>Claim status distribution</h2>
          <button
            className="btn secondary"
            onClick={() =>
              download(
                new Blob(
                  [
                    "Status,Claims\n" +
                      statuses
                        .map((r) => r.status + "," + r.quantity)
                        .join("\n"),
                  ],
                  { type: "text/csv" },
                ),
                "claims-summary.csv",
              )
            }
          >
            Export CSV
          </button>
        </div>
        {statuses.length ? (
          statuses.map((r) => (
            <div className="chart-row" key={r.status}>
              <span>{r.status.replaceAll("_", " ")}</span>
              <progress max={maximum} value={r.quantity} />
              <b>{r.quantity}</b>
            </div>
          ))
        ) : (
          <p>No claims recorded.</p>
        )}
      </section>
      <section className="card">
        <h2>Premium by month</h2>
        {monthly.length > 0 && (
          <div aria-label="Monthly premium collections in rupees" role="img">
            <ResponsiveContainer width="100%" height={220}>
              <LineChart data={monthly}>
                <XAxis dataKey="period" />
                <YAxis />
                <Tooltip />
                <Line dataKey="premium" stroke="#195ba5" type="monotone" />
              </LineChart>
            </ResponsiveContainer>
          </div>
        )}
        <Data value={data.monthlyPremium.length ? data.monthlyPremium : null} />
      </section>
      <section className="card">
        <h2>Product performance</h2>
        <Data
          value={
            data.productPerformance.length ? data.productPerformance : null
          }
        />
      </section>
    </>
  );
}
export function Compare({ rows }: { rows: Record<string, any>[] }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>Plan detail</th>
            {rows.map((r) => (
              <th key={r.id}>{r.name}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {Object.entries({
            insurer: "Insurer",
            estimate: "Premium estimate (INR)",
            coverage: "Maximum cover (INR)",
            terms: "Benefits and exclusions",
            min_age: "Minimum age",
            max_age: "Maximum age",
            score: "Budget fit / 100",
            reason: "Recommendation",
          }).map(([k, label]) => (
            <tr key={k}>
              <th>{label}</th>
              {rows.map((r) => (
                <td key={r.id}>{r[k]}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
