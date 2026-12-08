import { expect, test } from "../support/test";
import { indiaDate, STORY, testPassword, uniqueEmail } from "../support/data";
import { runInfo } from "../support/run";
import { fixture } from "../support/settings";

test.describe("Beneficiary and review", () => {
  test("a beneficiary is checked, starts a campaign, and an administrator puts it live", async ({ page, browser }) => {
    const run = runInfo();
    const title = `E2E knee operation ${Date.now()}`;

    // Register as a beneficiary.
    const email = uniqueEmail("new-beneficiary");
    const password = testPassword();
    await page.goto("/register?role=BENEFICIARY");
    await page.getByLabel("Full name").fill("E2E New Beneficiary");
    await page.getByLabel("Email").fill(email);
    await page.getByLabel("Password", { exact: true }).fill(password);
    await page.getByLabel("Repeat the password").fill(password);
    await page.getByLabel(/I accept the terms/).check();
    await page.getByRole("button", { name: "Create account and apply" }).click();
    await expect(page).toHaveURL(/\/dashboard\?welcome=1$/);

    // Send an ID document.
    await page.getByRole("link", { name: "Identity check" }).first().click();
    await page.getByLabel("Choose your ID document").setInputFiles(fixture("id-card.png"));
    await page.getByRole("button", { name: "Send for review" }).click();
    await expect(page.getByText("Your document was sent and is waiting for review")).toBeVisible();

    // A file that is not accepted is refused before anything is sent.
    await page.goto("/dashboard/campaigns/new");
    // A file chosen before the page has finished loading is not seen by it: choose it again
    // until the page reacts. Choosing the same file twice is no change, so clear it first.
    await expect(async () => {
      const picture = page.getByLabel("Choose a picture");
      await picture.setInputFiles([]);
      await picture.setInputFiles(fixture("not-allowed.txt"));
      await expect(page.getByText("This kind of file is not accepted.")).toBeVisible({ timeout: 2_000 });
    }).toPass({ timeout: 30_000 });

    // Start a campaign with a picture and a document.
    await page.getByLabel("Title").fill(title);
    await page.getByLabel("Category").selectOption({ label: "Medical" });
    await page.getByLabel("The story").fill(STORY);
    await page.getByLabel("Amount needed (₹)").fill("75000");
    await page.getByLabel("Last day of the campaign").fill(indiaDate(45));
    await page.getByLabel("Place (optional)").fill("Pune, Maharashtra");
    await page.getByLabel("Choose a picture").setInputFiles(fixture("campaign-picture.png"));
    await page.getByLabel("What is it?").selectOption({ label: "Cost estimate" });
    await page.getByLabel("Choose the file").setInputFiles(fixture("cost-estimate.pdf"));
    await page.getByRole("button", { name: "Send for review" }).click();

    await expect(page).toHaveURL(/\/dashboard\/campaigns\/\d+\?created=1$/, { timeout: 30_000 });
    const campaignId = Number(new URL(page.url()).pathname.split("/").pop());
    await expect(page.getByText("Your campaign was sent for review.")).toBeVisible();
    await expect(page.getByRole("heading", { name: title })).toBeVisible();
    await expect(page.getByText("Waiting for review").first()).toBeVisible();

    // Not public yet.
    const visitor = await browser.newContext();
    const visitorPage = await visitor.newPage();
    await visitorPage.goto(`/campaigns/${campaignId}`);
    await expect(visitorPage.getByRole("heading", { name: "This page does not exist" })).toBeVisible();

    // An administrator reviews it: the campaign cannot go live before the identity is accepted.
    const adminContext = await browser.newContext({ storageState: run.admins.A.state });
    const admin = await adminContext.newPage();
    await admin.goto(`/admin?campaign=${campaignId}`);
    await expect(admin.getByRole("heading", { name: title })).toBeVisible();
    const approve = admin.getByRole("button", { name: "Approve and publish" });
    await expect(approve).toBeDisabled();
    await expect(admin.getByText("Check and accept the beneficiary's identity document first.")).toBeVisible();

    await admin.getByRole("link", { name: "Review identity" }).click();
    await expect(admin.getByRole("heading", { name: "E2E New Beneficiary" })).toBeVisible();
    await admin.getByRole("button", { name: "Accept identity" }).click();
    await expect(admin.getByRole("status").filter({ hasText: "Identity accepted." })).toBeVisible();

    await admin.getByRole("link", { name: title }).first().click();
    await expect(approve).toBeEnabled();
    await approve.click();
    await expect(admin.getByRole("status").filter({ hasText: "Approved. The campaign is live" })).toBeVisible();

    // Now public, and the beneficiary sees it live.
    await visitorPage.goto(`/campaigns/${campaignId}`);
    await expect(visitorPage.getByRole("heading", { name: title })).toBeVisible();
    await page.reload();
    await expect(page.getByText("Live", { exact: true }).first()).toBeVisible();

    await Promise.all([visitor.close(), adminContext.close()]);
  });
});
