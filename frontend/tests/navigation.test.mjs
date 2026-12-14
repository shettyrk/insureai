import test from "node:test";
import assert from "node:assert/strict";
import { allowed } from "../src/navigation.ts";
test("customer can prepare claims on existing coverage", () => {
  const links = allowed("CUSTOMER");
  for (const k of ["claims", "policies", "inspections", "profile"])
    assert.ok(links.includes(k));
  for (const k of ["products", "advisor", "tenants", "employees", "audit", "payments"])
    assert.ok(!links.includes(k));
});
test("inspector has a scoped queue", () => {
  assert.deepEqual(allowed("INSPECTOR"), [
    "dashboard",
    "inspections",
    "notifications",
  ]);
});
test("platform administrator manages billing and tenants", () => {
  const links = allowed("SUPER_ADMIN");
  assert.ok(links.includes("tenants"));
  assert.ok(links.includes("invoices"));
  assert.ok(!links.includes("claims"));
});
test("claim decision roles do not manage tenants", () => {
  for (const role of ["CLAIMS_MANAGER", "CLAIMS_OFFICER"]) {
    assert.ok(allowed(role).includes("claims"));
    assert.ok(!allowed(role).includes("tenants"));
  }
});
