import { expect, test } from "../support/test";
import { register, siteClient } from "../support/api";
import { settings } from "../support/settings";

test.describe("Who can see what", () => {
  test("signed-out visitors are sent to sign in, and back where they were going", async ({ page }) => {
    await page.goto("/dashboard/account");
    await expect(page).toHaveURL(/\/login\?next=%2Fdashboard%2Faccount$/);

    const client = await siteClient();
    const donor = await register(client, "DONOR", "returning-donor");
    await client.dispose();

    await page.getByLabel("Email").fill(donor.email);
    await page.getByLabel("Password").fill(donor.password);
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page).toHaveURL(/\/dashboard\/account$/);
    await expect(page.getByRole("heading", { name: "Your account" })).toBeVisible();
  });

  test("a donor cannot open the administration pages or use their API", async ({ page }) => {
    await register(page.request, "DONOR", "curious-donor");

    for (const path of ["/admin", "/admin/payouts", "/admin/users", "/admin/audit"]) {
      await page.goto(path);
      await expect(page.getByRole("heading", { name: "This page does not exist" })).toBeVisible();
      await expect(page.getByRole("navigation", { name: "Administration" })).toHaveCount(0);
    }
    for (const path of [
      "/api/v1/payouts",
      "/api/v1/admin/beneficiaries",
      "/api/v1/admin/audit",
      "/api/v1/reconciliation/runs",
    ]) {
      expect((await page.request.get(path)).status(), path).toBe(403);
    }
  });

  test("the session is kept in httpOnly cookies, never in page storage", async ({ page, context }) => {
    const client = await siteClient();
    const donor = await register(client, "DONOR", "careful-donor");
    await client.dispose();

    await page.goto("/login");
    await page.getByLabel("Email").fill(donor.email);
    await page.getByLabel("Password").fill(donor.password);
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page).toHaveURL(/\/dashboard$/);

    const cookies = await context.cookies();
    for (const name of ["ml_at", "ml_rt"]) {
      const cookie = cookies.find((candidate) => candidate.name === name);
      expect(cookie, `${name} is set`).toBeDefined();
      expect(cookie?.httpOnly, `${name} is httpOnly`).toBe(true);
      expect(cookie?.sameSite, `${name} is SameSite=Lax`).toBe("Lax");
    }
    const seenByScripts = await page.evaluate(() => ({
      cookie: document.cookie,
      stored: JSON.stringify({ ...window.localStorage }) + JSON.stringify({ ...window.sessionStorage }),
    }));
    expect(seenByScripts.cookie).not.toMatch(/ml_at|ml_rt/);
    // A token is a JWT ("eyJ...") or carries one of the session's names; neither may be in storage.
    expect(seenByScripts.stored).not.toMatch(/eyJ|ml_at|ml_rt|token/i);
  });

  test("a sign-in pressed before the page is ready keeps the password out of the address", async ({ page }) => {
    // Hold back the app's scripts: the form is on screen, but the browser itself sends it.
    await page.route("**/_next/static/chunks/**", (route) => route.abort());
    await page.goto("/login");
    await page.getByLabel("Email").fill("early.bird@example.org");
    await page.getByLabel("Password").fill("typed-before-ready");

    const sent = page.waitForRequest((request) => request.isNavigationRequest() && request.method() === "POST");
    await page.getByRole("button", { name: "Sign in" }).click();
    const request = await sent;
    expect(request.url()).not.toMatch(/typed-before-ready|early\.bird/);
    await page.waitForLoadState();
    expect(page.url()).not.toMatch(/typed-before-ready|early\.bird/);
  });

  test("writes from another site are refused", async ({ request }) => {
    const answer = await request.post("/api/session", {
      headers: { origin: "https://attacker.example" },
      data: { email: "someone@example.org", password: "whatever-it-is" },
    });
    expect(answer.status()).toBe(403);
    const sameSite = await request.post("/api/session", {
      headers: { origin: settings.baseUrl },
      data: { email: "nobody.here@example.org", password: "not-the-password" },
    });
    expect(sameSite.status()).toBe(401);
  });
});
