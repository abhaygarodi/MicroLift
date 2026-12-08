import { expect, test } from "../support/test";
import { liveCampaign, siteClient } from "../support/api";
import { testPassword, uniqueEmail } from "../support/data";
import { linkFromEmail } from "../support/mail";
import { runInfo } from "../support/run";

test.describe("Donor", () => {
  test("registers, confirms the email address and gives to a live campaign", async ({ page }) => {
    const run = runInfo();
    const admin = await siteClient(run.admins.A.state);
    const { title, campaignId } = await liveCampaign(admin, "campaign-for-donor");
    await admin.dispose();

    const email = uniqueEmail("new-donor");
    const password = testPassword();
    await page.goto("/register");
    await page.getByText("Donor", { exact: true }).click();
    await page.getByLabel("Full name").fill("E2E New Donor");
    await page.getByLabel("Email").fill(email);
    await page.getByLabel("Password", { exact: true }).fill(password);
    await page.getByLabel("Repeat the password").fill(password);
    await page.getByLabel(/I accept the terms/).check();
    await page.getByRole("button", { name: "Create account", exact: true }).click();

    await expect(page).toHaveURL(/\/dashboard\?welcome=1$/);
    await expect(page.getByText("Your account is ready")).toBeVisible();
    await expect(page.getByText("Please confirm your email address")).toBeVisible();

    await page.goto(await linkFromEmail(email, "/verify-email"));
    await page.getByRole("button", { name: "Confirm my email" }).click();
    await expect(page.getByText("Thank you, your email address is confirmed.")).toBeVisible();
    await page.goto("/dashboard");
    await expect(page.getByText("Please confirm your email address")).toHaveCount(0);

    await page.goto(`/campaigns/${campaignId}`);
    await expect(page.getByRole("heading", { name: title })).toBeVisible();
    await page.getByRole("button", { name: "₹100", exact: true }).click();
    await page.getByRole("button", { name: "Donate ₹100 via UPI / Card" }).click();

    if (run.gateway === "RAZORPAY") {
      // Razorpay's checkout opens under the page's security policy; no money moves in test mode.
      // The journey ends here, so the policy check still runs on everything up to this point.
      await expect(page.locator('iframe[src^="https://api.razorpay.com/"]')).toBeVisible();
      test.info().annotations.push({
        type: "stopped at Razorpay's checkout",
        description:
          "Razorpay's own checkout window is not driven by tests; with PAYMENT_GATEWAY=fake the journey pays.",
      });
      return;
    }
    await expect(page.getByRole("heading", { name: "Thank you!" })).toBeVisible();
    await expect(page.getByText(`Your donation of ₹100 to ${title} is confirmed.`)).toBeVisible();

    await page.getByRole("link", { name: "See my donations" }).click();
    const row = page.getByRole("row").filter({ hasText: title });
    await expect(row).toContainText("₹100");
    await expect(row).toContainText("Received");
  });
});
