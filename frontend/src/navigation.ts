const customer = ["CUSTOMER", "CORPORATE_CUSTOMER"];
const review = ["CLAIMS_OFFICER", "CLAIMS_MANAGER", "FRAUD_INVESTIGATOR"];
export const pages: Record<string, { name: string; roles: string[] }> = {
  dashboard: { name: "Overview", roles: [] },
  advisor: { name: "Plan comparison", roles: ["INSURANCE_AGENT"] },
  products: {
    name: "Insurance products",
    roles: ["TENANT_ADMIN", "INSURANCE_AGENT", "UNDERWRITER"],
  },
  policies: {
    name: "Policies",
    roles: [
      ...customer,
      "TENANT_ADMIN",
      "INSURANCE_AGENT",
      "UNDERWRITER",
      "CLAIMS_OFFICER",
      "CLAIMS_MANAGER",
      "FINANCE_OFFICER",
    ],
  },
  inspections: {
    name: "Inspections",
    roles: [...customer, "TENANT_ADMIN", "INSPECTOR", "UNDERWRITER"],
  },
  claims: {
    name: "Claims",
    roles: [...customer, ...review, "TENANT_ADMIN", "FINANCE_OFFICER"],
  },
  payments: { name: "Payments", roles: ["TENANT_ADMIN", "FINANCE_OFFICER"] },
  customers: {
    name: "Customer directory",
    roles: ["TENANT_ADMIN", "INSURANCE_AGENT"],
  },
  employees: {
    name: "Employee directory",
    roles: ["TENANT_ADMIN", "CLAIMS_MANAGER", "UNDERWRITER"],
  },
  profile: { name: "Customer profile", roles: customer },
  tenants: { name: "Workspaces", roles: ["SUPER_ADMIN", "PLATFORM_SUPPORT"] },
  audit: { name: "Audit trail", roles: ["TENANT_ADMIN", "SUPER_ADMIN"] },
  notifications: { name: "Notifications", roles: [] },
  reports: {
    name: "Reports",
    roles: ["TENANT_ADMIN", "CLAIMS_MANAGER", "FINANCE_OFFICER"],
  },
  settings: { name: "Settings", roles: ["TENANT_ADMIN"] },
  "subscription-plans": {
    name: "Subscription plans",
    roles: ["SUPER_ADMIN", "TENANT_ADMIN"],
  },
  invoices: {
    name: "Billing invoices",
    roles: ["SUPER_ADMIN", "TENANT_ADMIN"],
  },
  "claim-drafts": { name: "Claim drafts", roles: customer },
  refunds: { name: "Refunds", roles: ["TENANT_ADMIN", "FINANCE_OFFICER"] },
};
export function allowed(role: string) {
  return Object.keys(pages).filter(
    (k) => !pages[k].roles.length || pages[k].roles.includes(role),
  );
}
