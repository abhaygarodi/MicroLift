import { existsSync } from "node:fs";
import { signOut, siteClient } from "./support/api";
import { runInfo } from "./support/run";
import { runFile, settings } from "./support/settings";

/**
 * Removes the suite's administrators and ends the bootstrap session, so no extra account with
 * administrator rights outlives the run. Donors, beneficiaries and campaigns made by the tests
 * stay; their addresses are e2e.*@example.org.
 */
export default async function globalTeardown(): Promise<void> {
  if (!existsSync(runFile)) return;
  const run = runInfo();
  const bootstrap = await siteClient(run.bootstrapState);
  try {
    for (const admin of Object.values(run.admins)) {
      const response = await bootstrap.fetch(`/api/v1/admin/users/${admin.id}`, {
        method: "DELETE",
        headers: { origin: settings.baseUrl },
      });
      if (!response.ok() && response.status() !== 404) {
        console.warn(`Could not remove test administrator ${admin.email}: status ${response.status()}`);
      }
    }
  } finally {
    await signOut(bootstrap);
    await bootstrap.dispose();
  }
}
