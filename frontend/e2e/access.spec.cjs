const { test, expect } = require("@playwright/test");
const { execFileSync } = require("node:child_process");
test("platform onboarding and customer registration through the portal", async ({
  page,
  request,
}) => {
  const base = "http://localhost:8088",
    workspace = "e2e-" + Date.now();
  // CI passes the bootstrap password in; locally it is read from the running stack.
  const password = process.env.E2E_BOOTSTRAP_PASSWORD || execFileSync(
    "docker",
    [
      "compose",
      "-p",
      "insureai",
      "exec",
      "-T",
      "backend",
      "cat",
      "/run/insureai/BOOTSTRAP_PASSWORD",
    ],
    { cwd: process.env.GITHUB_WORKSPACE || process.cwd(), encoding: "utf8" },
  ).trim();
  const login = await request.post(base + "/api/v1/auth/login", {
    data: { workspace: "platform", email: "admin@insureai.local", password },
  });
  expect(login.ok()).toBeTruthy();
  const root = (await login.json()).data.accessToken;
  const tenant = await request.post(base + "/api/v1/tenants", {
    headers: { Authorization: "Bearer " + root },
    data: {
      slug: workspace,
      name: "Browser test",
      admin: {
        name: "Administrator",
        email: "admin@example.test",
        password: "browser-test-only-123",
      },
    },
  });
  expect(tenant.ok()).toBeTruthy();
  await page.goto(base);
  await page.getByRole("button", { name: /register as a customer/i }).click();
  await page.getByLabel("Workspace code").fill(workspace);
  await page.getByLabel("Full name").fill("Browser Customer");
  await page.getByLabel("Email address").fill("customer@example.test");
  await page.getByLabel(/password/i).fill("browser-test-only-123");
  await page
    .getByRole("button", { name: "Create account", exact: true })
    .click();
  await expect(
    page.getByText("Account created. Sign in to continue."),
  ).toBeVisible();
  await page.getByLabel("Workspace code").fill(workspace);
  await page.getByLabel("Email address").fill("customer@example.test");
  await page
    .getByLabel("Password", { exact: true })
    .fill("browser-test-only-123");
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await expect(
    page.getByRole("heading", { name: "Workspace overview" }),
  ).toBeVisible();
  await expect(
    page.getByRole("link", { name: "Workspaces", exact: true }),
  ).toHaveCount(0);
  await page
    .getByRole("navigation", { name: "Workspace" })
    .getByRole("link", { name: "Claims", exact: true })
    .click();
  await expect(page.getByText("No records yet.")).toBeVisible();
});
