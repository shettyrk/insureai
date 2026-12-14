import { useState, useEffect } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, NavLink, useLocation } from "react-router-dom";
import { QueryClientProvider, useQuery } from "@tanstack/react-query";
import {
  ShieldCheck,
  Activity,
  Package,
  Layers,
  ClipboardCheck,
  Files,
  Wallet,
  Users,
  Contact,
  Building2,
  History,
  Bell,
  LayoutDashboard,
  ScanLine,
  ArrowUpRight,
  LogOut,
  Search,
  LockKeyhole,
} from "lucide-react";
import { z } from "zod";
import { queries, get, post, setSession, type Session, message } from "./api";
import { Form, Data, field } from "./forms";
import { LinkCoverage, ClaimHelp } from "./ClaimHelp";
import { Actions } from "./Actions";
import { pages, allowed } from "./navigation";
import { LiveSignal, BrandName, Reports, Extras } from "./Extras";
import { Brand } from "./Brand";
import "./design.css";
const icons = [
  LayoutDashboard,
  Activity,
  Package,
  Layers,
  ScanLine,
  Files,
  Wallet,
  Users,
  Contact,
  ClipboardCheck,
  Building2,
  History,
  Bell,
];
function Entry({ enter }: { enter: (s: Session) => void }) {
  const [registration, setRegistration] = useState(false),
    [note, setNote] = useState(""),
    [recovery, setRecovery] = useState(false),
    [sent, setSent] = useState(false),
    [purpose, setPurpose] = useState("RESET");
  return (
    <main className="auth-shell">
      <section className="auth-aside">
        <Brand />
        <div className="cover">
          <ShieldCheck size={84} strokeWidth={1} />
          <p className="kicker">INSURANCE OPERATIONS</p>
          <h1>Help with your insurance claim.</h1>
          <p>
            Find your existing coverage, gather the documents your insurer asks for and follow your case.
          </p>
        </div>
        <small>InsureAI Enterprise</small>
      </section>
      <section className="auth-main">
        <div className="auth-card">
          <LockKeyhole size={24} />
          <p className="eyebrow">Workspace access</p>
          <h1>
            {recovery
              ? "Account assistance"
              : registration
                ? "Create an account"
                : "Welcome back"}
          </h1>
          <p className="muted">
            {registration
              ? "Register in your insurer’s workspace."
              : "Sign in with your workspace credentials."}
          </p>
          {note && <p role="status">{note}</p>}
          {recovery ? (
            <>
              <Form
                key={sent ? "confirm" : "challenge"}
                fields={
                  sent
                    ? [
                        field("token", "Email verification code"),
                        ...(purpose === "RESET"
                          ? [
                              field(
                                "password",
                                "New password (12+ characters)",
                                "password",
                              ),
                            ]
                          : []),
                      ]
                    : [
                        field("workspace", "Workspace code"),
                        field("email", "Email address", "email"),
                        field("purpose", "Account request", "text", [
                          "RESET",
                          "VERIFY",
                        ]),
                      ]
                }
                button={sent ? "Confirm code" : "Email a code"}
                submit={async (v) => {
                  if (sent) {
                    await post("/auth/confirm", {
                      token: v.token,
                      newPassword: v.password || null,
                    });
                    setRecovery(false);
                    setSent(false);
                    setNote("Account updated. Sign in to continue.");
                  } else {
                    await post("/auth/challenge", v);
                    setPurpose(v.purpose);
                    setSent(true);
                  }
                }}
              />
            </>
          ) : (
            <Form
              key={String(registration)}
              fields={[
                field("workspace", "Workspace code"),
                ...(registration ? [field("name", "Full name")] : []),
                field("email", "Email address", "email"),
                field(
                  "password",
                  registration ? "Password (12+ characters)" : "Password",
                  "password",
                ),
              ]}
              button={registration ? "Create account" : "Sign in"}
              submit={async (v) => {
                const email = z.string().email().parse(v.email);
                if (registration) {
                  await post("/auth/register", {
                    workspace: v.workspace,
                    person: { email, password: v.password, name: v.name },
                  });
                  setNote("Account created. Sign in to continue.");
                  setRegistration(false);
                } else {
                  const s = await post("/auth/login", {
                    workspace: v.workspace,
                    email,
                    password: v.password,
                  });
                  enter(s);
                }
              }}
            />
          )}
          <button
            className="link"
            onClick={() => {
              setRecovery(false);
              setSent(false);
              setRegistration(recovery ? false : !registration);
              setNote("");
            }}
          >
            {registration || recovery
              ? "Return to sign in"
              : "Register as a customer"}{" "}
            ↗
          </button>
          {!registration && !recovery && (
            <button
              className="link"
              style={{ display: "block" }}
              onClick={() => {
                setRecovery(true);
                setNote("");
              }}
            >
              Recover password or verify email
            </button>
          )}
        </div>
      </section>
    </main>
  );
}
function Dashboard({ role }: { role: string }) {
  const stats = useQuery({
    queryKey: ["stats"],
    queryFn: () => get("/dashboard"),
  });
  const updates = useQuery({
    queryKey: ["notifications"],
    queryFn: () => get("/notifications"),
  });
  if (stats.error) return <p role="alert">{message(stats.error)}</p>;
  return (
    <>
      {role.includes("CUSTOMER") && <section className="card"><h2>Prepare a claim on your existing coverage</h2>
        <p>Choose your policy to open a case. For an existing case, check which documents to upload and how to file with your insurer.</p>
        <NavLink className="shortcut" to="/policies">Find my coverage <ArrowUpRight size={16}/></NavLink>
        <NavLink className="shortcut" to="/claims">Continue a claim <ArrowUpRight size={16}/></NavLink></section>}
      <div className="metrics">
        {stats.isPending ? (
          <p>Loading totals…</p>
        ) : (
          Object.entries(stats.data || {}).map(([k, v]) => (
            <section className="metric" key={k}>
              <span className="metric-label">{k}</span>
              <strong>{Number(v).toLocaleString("en-IN")}</strong>
            </section>
          ))
        )}
      </div>
      <div className="dashboard-grid">
        <section className="card">
          <div className="card-head">
            <h2>Workspace activity</h2>
            <Bell size={18} />
          </div>
          {updates.isPending ? (
            "Loading updates…"
          ) : updates.error ? (
            message(updates.error)
          ) : updates.data.length ? (
            updates.data.slice(0, 8).map((n: any) => (
              <p key={n.id}>
                {n.message}
                <br />
                <small>{new Date(n.created_at).toLocaleString()}</small>
              </p>
            ))
          ) : (
            <div className="empty">
              No notifications yet. Updates appear here when a case changes.
            </div>
          )}
        </section>
        <section className="card">
          <h2>Quick access</h2>
          {allowed(role)
            .filter((k) => k !== "dashboard")
            .slice(0, 4)
            .map((k) => (
              <NavLink className="shortcut" key={k} to={"/" + k}>
                {pages[k].name}
                <ArrowUpRight size={16} />
              </NavLink>
            ))}
        </section>
      </div>
    </>
  );
}
function Records({ page, role }: { page: string; role: string }) {
  const [search, setSearch] = useState(""),
    [selected, setSelected] = useState(""),
    [index, setIndex] = useState(0);
  const q = useQuery({
    queryKey: [page],
    queryFn: () => get("/" + page),
    enabled: page !== "advisor",
  });
  const list: Record<string, any>[] = Array.isArray(q.data) ? q.data : [];
  const row = list.find((r) => r.id === selected);
  const filtered = list.filter((r) =>
    Object.values(r).some((v) =>
      String(v).toLowerCase().includes(search.toLowerCase()),
    ),
  );
  const fields = [
    "name",
    "display_name",
    "code",
    "vertical",
    "kind",
    "role",
    "email",
    "status",
    "price",
    "amount",
    "coverage",
    "action",
    "message",
    "subscription",
    "provider_ref",
    "created_at",
    "id",
  ]
    .filter((k) => list.some((r) => k in r))
    .slice(0, 6);
  const detail = useQuery({
    queryKey: [page, selected],
    queryFn: () => get("/" + page + "/" + selected),
    enabled: !!row && ["claims", "inspections"].includes(page),
  });
  return (
    <>
      {page === "policies" && role.includes("CUSTOMER") && <LinkCoverage />}
      {page === "claims" && role.includes("CUSTOMER") && row && <ClaimHelp key={selected} id={selected} />}
      {page !== "advisor" &&
        (q.error ? (
          <p role="alert">{message(q.error)}</p>
        ) : q.isPending ? (
          <div className="card">Loading records…</div>
        ) : page === "reports" ? (
          <Reports data={q.data} />
        ) : page === "settings" ? (
          <section className="card">
            <Data value={q.data} />
          </section>
        ) : page === "profile" ? (
          q.data && (
            <section className="card">
              <Data value={JSON.parse(q.data)} />
            </section>
          )
        ) : (
          <section className="card">
            <div className="card-head">
              <h2>
                {list.length} {list.length === 1 ? "record" : "records"}
              </h2>
              <label className="search">
                <Search size={16} />
                <input
                  aria-label="Search records"
                  value={search}
                  placeholder="Search records"
                  onChange={(e) => {
                    setSearch(e.target.value);
                    setIndex(0);
                  }}
                />
              </label>
            </div>
            {filtered.length ? (
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      {fields.map((f) => (
                        <th key={f}>{f.replaceAll("_", " ")}</th>
                      ))}
                      <th>Details</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filtered.slice(index * 10, index * 10 + 10).map((r, i) => (
                      <tr key={r.id || i}>
                        {fields.map((f) => (
                          <td key={f}>
                            {f === "status" ? (
                              <span
                                className={
                                  "status " + String(r[f]).toLowerCase()
                                }
                              >
                                {r[f]}
                              </span>
                            ) : (
                              String(r[f] ?? "—")
                            )}
                          </td>
                        ))}
                        <td>
                          {r.id && (
                            <button
                              className="link"
                              onClick={() =>
                                setSelected(selected === r.id ? "" : r.id)
                              }
                            >
                              {selected === r.id ? "Close" : "Open"}
                            </button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <p className="empty">
                {search ? "No matching records." : "No records yet."}
              </p>
            )}
            {filtered.length > 10 && (
              <div className="actions">
                <button disabled={!index} onClick={() => setIndex(index - 1)}>
                  Previous
                </button>
                <small>Page {index + 1}</small>
                <button
                  disabled={(index + 1) * 10 >= filtered.length}
                  onClick={() => setIndex(index + 1)}
                >
                  Next
                </button>
              </div>
            )}
          </section>
        ))}
      {row && (
        <section className="card">
          <h2>Record details</h2>
          {detail.error ? (
            <p>{message(detail.error)}</p>
          ) : (
            row.status === "LINKED" && row.coverageDetails ? <><h3>{row.name}</h3>
            <p>{row.effective_from} to {row.effective_until}</p><p>{row.coverageDetails.claimInstructions}</p>
            <p>Opening an assistance case saves your documents here. File with the insurer using its instructions.</p>
            <h3>Documents for all claim types</h3><ul>{row.coverageDetails.requiredDocuments.map((label:string)=><li key={label}>{label}</li>)}</ul>
            {Object.entries(row.coverageDetails.documentsByClaimType || {}).map(([kind,labels]) => <p key={kind}>{kind}: {(labels as string[]).join(", ")}</p>)}
            <details><summary>Policy terms · {row.coverageDetails.id}</summary><p>{row.coverageDetails.terms}</p></details></> :
            <Data value={detail.data ?? row} />
          )}
        </section>
      )}
      <Actions key={page + selected} {...{ page, role, row }} />
      <Extras key={page + selected} {...{ page, role, row }} />
    </>
  );
}
function App() {
  const [session, update] = useState<Session | null>(null),
    [signoutError, setError] = useState("");
  const location = useLocation();
  useEffect(() => {
    const clear = () => update(null);
    window.addEventListener("signed-out", clear);
    return () => window.removeEventListener("signed-out", clear);
  }, []);
  if (!session)
    return (
      <Entry
        enter={(s) => {
          setSession(s);
          update(s);
        }}
      />
    );
  const keys = allowed(session.role),
    route = location.pathname.slice(1),
    page = keys.includes(route) ? route : "dashboard";
  return (
    <div className="app-shell">
      <LiveSignal />
      <aside className="sidebar">
        <Brand />
        <nav aria-label="Workspace">
          <p className="nav-label">Workspace</p>
          {keys.map((k) => {
            const Icon = icons[Object.keys(pages).indexOf(k)] || Files;
            return (
              <NavLink
                key={k}
                className={"nav-link " + (page === k ? "active" : "")}
                to={"/" + k}
              >
                <Icon size={17} />
                {pages[k].name}
              </NavLink>
            );
          })}
        </nav>
      </aside>
      <div className="workspace">
        <header className="topbar">
          <span>
            <BrandName /> <small> / {pages[page].name}</small>
          </span>
          <div className="actions">
            <strong>{session.name}</strong>
            <button
              className="link"
              aria-label="Sign out"
              onClick={async () => {
                try {
                  await post("/auth/logout");
                  setSession(null);
                  update(null);
                } catch (e) {
                  setError(message(e));
                }
              }}
            >
              <LogOut size={18} />
            </button>
          </div>
        </header>
        <main className="page">
          <header className="page-header">
            <div>
              <p className="eyebrow">{session.role.replaceAll("_", " ")}</p>
              <h1>
                {page === "dashboard" ? "Workspace overview" : pages[page].name}
              </h1>
            </div>
          </header>
          {signoutError && <p role="alert">{signoutError}</p>}
          {page === "dashboard" ? (
            <Dashboard role={session.role} />
          ) : (
            <Records key={page} page={page} role={session.role} />
          )}
        </main>
      </div>
    </div>
  );
}
createRoot(document.getElementById("root")!).render(
  <QueryClientProvider client={queries}>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </QueryClientProvider>,
);
