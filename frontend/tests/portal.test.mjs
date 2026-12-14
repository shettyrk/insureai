import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { JSDOM } from "jsdom";
const dist = new URL("../dist/assets/", import.meta.url);
const script = readFileSync(
  new URL(
    readdirSync(dist).find((f) => f.endsWith(".js")),
    dist,
  ),
  "utf8",
);
const tick = () => new Promise((r) => setTimeout(r, 20));
async function wait(check) {
  for (let i = 0; i < 80; i++) {
    if (check()) return;
    await tick();
  }
  assert.ok(check(), "Timed out waiting for rendered state");
}
function render() {
  const dom = new JSDOM('<div id="root"></div>', {
    url: "https://workspace.test/",
    runScripts: "outside-only",
    pretendToBeVisual: true,
  });
  const w = dom.window,
    requests = [];
  class Transport extends w.EventTarget {
    upload = new w.EventTarget();
    onloadend = null;
    timeout = 0;
    open(method, url) {
      this.method = method;
      this.url = url;
    }
    setRequestHeader() {}
    getAllResponseHeaders() {
      return "content-type: application/json";
    }
    send(raw) {
      const path = new URL(this.url, w.location.href).pathname;
      const body = typeof raw === "string" ? JSON.parse(raw) : raw;
      requests.push({ path, body });
      const methodResult = (method) =>
        method === "GET"
          ? [
              {
                id: "claim-fixture",
                status: "DOCUMENTS_REQUIRED",
                kind: "MOTOR",
              },
            ]
          : { id: "claim-fixture" };
      const responses = {
        "/api/v1/auth/login": {
          name: "Test Customer",
          role: "CUSTOMER",
          accessToken: "test",
          refreshToken: "test",
        },
        "/api/v1/policies": [
          {
            id: "policy-fixture",
            name: "Approved motor policy",
            vertical: "MOTOR",
            status: "ACTIVE",
            price: 700,
            effective_from: "2026-01-01",
          },
        ],
        "/api/v1/claims": methodResult(this.method),
        "/api/v1/claims/claim-fixture": {
          id: "claim-fixture",
          status: "DOCUMENTS_REQUIRED",
        },
        "/api/v1/claims/claim-fixture/summary": {
          missingDocuments:["Repair invoice"],insurer:"fixture",policyVersion:"v2",filingInstructions:"Contact the claims desk.",
          deadlines:[{step:"NOTIFY_INSURER",label:"Notify your insurer of the claim",dueOn:"2026-10-11",daysRemaining:-2,status:"OVERDUE"},
            {step:"SUBMIT_DOCUMENTS",label:"Submit all required documents to your insurer",dueOn:"2026-10-20",daysRemaining:1,status:"DUE"}],
          uploads:[{id:"sample-photo",label:"Vehicle photo",review:"Received for review"}]
        },
        "/api/v1/dashboard": { "Active policies": 7 },
        "/api/v1/settings": { brand_name: "Example workspace" },
        "/api/v1/notifications": [],
        "/api/v1/coverage/insurers": ["fixture"],
        "/api/v1/coverage/link": {id:"policy-fixture"},
        "/api/v1/recommendations": [
          {
            id: "test",
            name: "Published fixture",
            insurer: "Test insurer",
            estimate: 650,
            terms: "Test wording",
            score: 100,
          },
        ],
        "/api/v1/notifications/ticket": "test-ticket",
      };
      this.status = 200;
      this.statusText = "OK";
      this.responseText = JSON.stringify({
        success: true,
        data: responses[path] ?? [],
      });
      this.readyState = 4;
      w.setTimeout(() => this.onloadend?.(), 0);
    }
  }
  w.XMLHttpRequest = Transport;
  w.WebSocket = class {
    close() {}
  };
  w.TextEncoder = TextEncoder;
  w.TextDecoder = TextDecoder;
  w.eval(script);
  const labels = () => [...w.document.querySelectorAll("label")];
  const fill = (label, value) => {
    const el = labels()
      .find((e) => e.textContent.includes(label))
      ?.querySelector("input,textarea");
    assert.ok(el, label);
    const setter = Object.getOwnPropertyDescriptor(
      el.tagName === "TEXTAREA"
        ? w.HTMLTextAreaElement.prototype
        : w.HTMLInputElement.prototype,
      "value",
    ).set;
    setter.call(el, value);
    el.dispatchEvent(new w.Event("input", { bubbles: true }));
    el.dispatchEvent(new w.Event("change", { bubbles: true }));
  };
  const submit = () =>
    w.document
      .querySelector("form")
      .dispatchEvent(
        new w.Event("submit", { bubbles: true, cancelable: true }),
      );
  return { dom, w, requests, fill, submit };
}
test("registration posts a customer in the selected workspace", async () => {
  const { dom, w, fill, submit, requests } = render();
  try {
    await wait(() => w.document.querySelector(".auth-card .link"));
    w.document.querySelector(".auth-card .link").click();
    await wait(
      () =>
        w.document.querySelector("h1") &&
        w.document.body.textContent.includes("Create an account"),
    );
    fill("Workspace code", "demo");
    fill("Full name", "Fixture Customer");
    fill("Email address", "customer@example.test");
    fill("Password", "test-only-password");
    submit();
    await wait(() => requests.some((r) => r.path.endsWith("/register")));
    assert.equal(requests[0].body.person.name, "Fixture Customer");
  } finally {
    dom.window.close();
  }
});
test("customer opens coverage and requests an insurer lookup", async () => {
  const { dom, w, fill, submit, requests } = render();
  try {
    await wait(() => w.document.querySelector(".auth-card form"));
    fill("Workspace code", "demo");
    fill("Email address", "customer@example.test");
    fill("Password", "test-only-password");
    submit();
    await wait(() => w.document.querySelector(".metric strong"));
    assert.equal(w.document.querySelector(".metric strong").textContent, "7");
    assert.equal(w.document.querySelector('a[href="/tenants"]'), null);
    assert.equal(w.document.querySelector('a[href="/advisor"]'),null);
    w.document.querySelector('a[href="/policies"]').click();
    await wait(()=>w.document.body.textContent.includes("Retrieve my coverage"));
    fill("Policy number","P-123");
    fill("Insurer lookup code","fixture-grant");
    submit();
    await wait(()=>requests.some(r=>r.path.endsWith("/coverage/link")));
    assert.equal(requests.find(r=>r.path.endsWith("/coverage/link")).body.insurer,"fixture");
  } finally {
    dom.window.close();
  }
});

test("customer submits a motor claim and uploads requested evidence", async () => {
  const { dom, w, fill, submit, requests } = render();
  try {
    await wait(() => w.document.querySelector(".auth-card form"));
    fill("Workspace code", "demo");
    fill("Email address", "customer@example.test");
    fill("Password", "test-only-password");
    submit();
    await wait(() => w.document.querySelector('a[href="/policies"]'));
    w.document.querySelector('a[href="/policies"]').click();
    const button = (name) =>
      [...w.document.querySelectorAll("button")].find(
        (b) => b.textContent.trim() === name,
      );
    await wait(() => button("Open"));
    button("Open").click();
    await wait(() => button("Submit claim"));
    fill("Incident date", "2026-10-10");
    fill("Claimed amount", "65");
    fill("Incident or hospitalization details", "Damaged window");
    button("Submit claim")
      .closest("form")
      .dispatchEvent(
        new w.Event("submit", { bubbles: true, cancelable: true }),
      );
    await wait(() =>
      requests.some(
        (r) =>
          r.path === "/api/v1/claims" && r.body?.policyId === "policy-fixture",
      ),
    );
    w.document.querySelector('a[href="/claims"]').click();
    await wait(
      () =>
        w.document.body.textContent.includes("DOCUMENTS_REQUIRED") &&
        button("Open"),
    );
    button("Open").click();
    await wait(() => button("Upload evidence"));
    await wait(() => w.document.body.textContent.includes("Contact the claims desk."));
    assert.ok(w.document.body.textContent.includes("Repair invoice"));
    assert.ok(w.document.body.textContent.includes("Received for review"));
    const deadlines=w.document.querySelector('[aria-label="Insurer deadlines"]').textContent;
    assert.ok(deadlines.includes("Overdue by 2 days") && deadlines.includes("1 day left") && deadlines.includes("A deadline has passed"));
    button("Record filing with insurer").click();
    await wait(()=>button("Save acknowledgement"));
    fill("Reference from your insurer","REF-123");
    fill("Date filed with insurer","2026-10-12");
    button("Save acknowledgement").closest("form").dispatchEvent(new w.Event("submit",{bubbles:true,cancelable:true}));
    await wait(()=>requests.some(r=>r.path.endsWith("/filing-acknowledgement") && r.body.reference==="REF-123"));
    let downloaded;
    w.URL.createObjectURL=()=>"blob:fixture";
    w.URL.revokeObjectURL=()=>{};
    w.HTMLAnchorElement.prototype.click=function(){ downloaded=this.download; };
    button("Download preparation summary").click();
    await wait(()=>downloaded==="claim-preparation-claim-fixture.txt");
    assert.ok(requests.some(r=>r.path.endsWith("/claims/claim-fixture/preparation-summary")));
    const upload = button("Upload evidence").closest("form");
    upload.querySelector("[name=label]").value = "Invoice";
    upload.dispatchEvent(
      new w.Event("submit", { bubbles: true, cancelable: true }),
    );
    await wait(() =>
      requests.some((r) => r.path === "/api/v1/claims/claim-fixture/documents"),
    );
    const entry = requests.find((r) => r.path.endsWith("/documents"));
    assert.equal(entry.body.get("label"), "Invoice");
  } finally {
    dom.window.close();
  }
});
