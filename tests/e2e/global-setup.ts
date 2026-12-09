import { mkdirSync, writeFileSync } from "node:fs";
import path from "node:path";
import { call, paymentGateway, signIn, siteClient } from "./support/api";
import { testPassword, uniqueEmail } from "./support/data";
import { linkFromEmail } from "./support/mail";
import type { Admin, RunInfo } from "./support/run";
import { adminState, authDir, bootstrapAdmin, runFile, settings } from "./support/settings";

/**
 * Prepares two administrators of the suite's own, so tests never use the bootstrap account
 * and the two-administrator payout rule can be tested. They are invited like real
 * administrators: an invitation email, a link to choose a password, then sign-in.
 */
export default async function globalSetup(): Promise<void> {
  mkdirSync(authDir, { recursive: true });

  const site = await siteClient();
  const health = await site.get("/healthz");
  if (!health.ok()) throw new Error(`The web app at ${settings.baseUrl} is not running (healthz ${health.status()}).`);

  const bootstrap = await siteClient();
  const { email, password } = bootstrapAdmin();
  await signIn(bootstrap, email, password);
  const bootstrapState = path.join(authDir, "bootstrap.json");
  await bootstrap.storageState({ path: bootstrapState });

  const admins = {} as Record<"A" | "B", Admin>;
  let gateway: RunInfo["gateway"] = "RAZORPAY";
  for (const which of ["A", "B"] as const) {
    const adminEmail = uniqueEmail(`admin-${which.toLowerCase()}`);
    const adminPassword = testPassword();
    const fullName = `E2E Admin ${which}`;
    const invited = await call<{ id: number }>(bootstrap, "POST", "/api/v1/admin/administrators", {
      email: adminEmail,
      fullName,
    });
    const link = await linkFromEmail(adminEmail, "/reset-password");
    const token = new URL(link, settings.baseUrl).searchParams.get("token");
    await call(site, "POST", "/api/v1/auth/reset-password", { token, newPassword: adminPassword });

    const client = await siteClient();
    await signIn(client, adminEmail, adminPassword);
    await client.storageState({ path: adminState(which) });
    admins[which] = { id: invited.id, email: adminEmail, fullName, state: adminState(which) };
    if (which === "A") gateway = await paymentGateway(client);
    await client.dispose();
  }

  const run: RunInfo = { gateway, admins, bootstrapState };
  writeFileSync(runFile, JSON.stringify(run, null, 2));
  await Promise.all([site.dispose(), bootstrap.dispose()]);
}
