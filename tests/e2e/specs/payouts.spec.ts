import { expect, test } from "../support/test";
import { donate, liveCampaign, register, siteClient, untilRaised } from "../support/api";
import { emailText } from "../support/mail";
import { runInfo } from "../support/run";

test.describe("Payouts", () => {
  test("a payout needs a second administrator and ends with the bank reference", async ({ browser }) => {
    const run = runInfo();
    test.skip(
      run.gateway !== "FAKE",
      "Money has to reach the campaign first, which needs the stand-in payment provider (PAYMENT_GATEWAY=fake).",
    );

    // A live campaign that has received ₹500.
    const adminApi = await siteClient(run.admins.A.state);
    const {
      client: beneficiary,
      beneficiary: account,
      campaignId,
      title,
    } = await liveCampaign(adminApi, "campaign-for-payout");
    const donor = await siteClient();
    await register(donor, "DONOR", "payout-donor");
    await donate(donor, campaignId, 50_000);
    await untilRaised(adminApi, campaignId, 50_000);
    await Promise.all([adminApi.dispose(), donor.dispose()]);

    // Administrator A prepares ₹200 and cannot approve it.
    const contextA = await browser.newContext({ storageState: run.admins.A.state });
    const adminA = await contextA.newPage();
    await adminA.goto("/admin/payouts");
    const figure = (label: string) => adminA.locator("dl > div").filter({ hasText: label }).locator("dd");
    // A choice made while the page is still hydrating is reset by React, so choose until it takes.
    await expect(async () => {
      await adminA.getByLabel("Campaign").selectOption({ label: `${title} (E2E campaign for payout)` });
      await expect(figure("Received")).toHaveText("₹500", { timeout: 3_000 });
    }).toPass({ timeout: 30_000 });
    // Whatever the provider kept as its fee, more than what is left cannot be paid out.
    const available = (await figure("Available now").textContent()) ?? "";
    await adminA.getByLabel("Amount in rupees").fill("600");
    await adminA.getByRole("button", { name: "Prepare payout" }).click();
    await expect(adminA.getByText(`Only ${available} is available`)).toBeVisible();

    await adminA.getByLabel("Amount in rupees").fill("200");
    await adminA.getByRole("button", { name: "Prepare payout" }).click();
    await expect(
      adminA.getByRole("status").filter({ hasText: "Another administrator must now approve it." }),
    ).toBeVisible();

    const waitingA = adminA
      .getByRole("region", { name: "Waiting for a second approval" })
      .locator(":scope > *")
      .filter({ hasText: title });
    await expect(waitingA.getByRole("button", { name: "Approve" })).toBeDisabled();
    await expect(waitingA.getByText("You prepared this payout")).toBeVisible();

    // Administrator B approves it.
    const contextB = await browser.newContext({ storageState: run.admins.B.state });
    const adminB = await contextB.newPage();
    await adminB.goto("/admin/payouts");
    const waitingB = adminB
      .getByRole("region", { name: "Waiting for a second approval" })
      .locator(":scope > *")
      .filter({ hasText: title });
    await waitingB.getByRole("button", { name: "Approve" }).click();
    await expect(adminB.getByRole("status").filter({ hasText: "Approved. Make the bank transfer" })).toBeVisible();

    // Administrator A records the transfer.
    const reference = `UTRE2E${Date.now()}`;
    await adminA.reload();
    const approved = adminA
      .getByRole("region", { name: "Approved: make the transfer" })
      .locator(":scope > *")
      .filter({ hasText: title });
    await approved.getByLabel("Bank transfer reference (UTR)").fill(reference);
    await approved.getByRole("button", { name: "Mark as paid" }).click();
    await expect(adminA.getByRole("status").filter({ hasText: "Recorded as paid." })).toBeVisible();
    await expect(adminA.getByRole("row").filter({ hasText: title })).toContainText(reference);

    // The beneficiary sees the payment and its reference.
    const contextBeneficiary = await browser.newContext({ storageState: await beneficiary.storageState() });
    const own = await contextBeneficiary.newPage();
    await own.goto(`/dashboard/campaigns/${campaignId}`);
    const payoutRow = own.getByRole("row").filter({ hasText: reference });
    await expect(payoutRow).toContainText("₹200");
    await expect(payoutRow).toContainText("Paid");

    // And is told by email, with the reference to look for on the bank statement.
    const email = await emailText(account.email, /^₹200 from your campaign was sent to your bank account$/);
    expect(email).toContain(`"${title}"`);
    expect(email).toContain(`Bank reference: ${reference}`);

    await beneficiary.dispose();
    await Promise.all([contextA.close(), contextB.close(), contextBeneficiary.close()]);
  });
});
