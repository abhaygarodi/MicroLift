import { expect, test } from "@playwright/test";
import { register, siteClient } from "../support/api";
import { testPassword } from "../support/data";
import { linkFromEmail } from "../support/mail";

test.describe("Password", () => {
  test("a forgotten password is replaced through the emailed link", async ({ page }) => {
    const client = await siteClient();
    const account = await register(client, "DONOR", "forgetful-donor");
    await client.dispose();

    await page.goto("/forgot-password");
    await page.getByLabel("Email").fill(account.email);
    await page.getByRole("button", { name: "Email me a link" }).click();
    await expect(page.getByText(`If an account uses ${account.email}, a link to choose a new password`)).toBeVisible();

    const newPassword = testPassword();
    await page.goto(await linkFromEmail(account.email, "/reset-password"));
    await page.getByLabel("New password", { exact: true }).fill(newPassword);
    await page.getByLabel("Repeat the new password").fill(newPassword);
    await page.getByRole("button", { name: "Save the new password" }).click();
    await expect(page.getByText("Your new password is set.")).toBeVisible();

    await page.goto("/login");
    await page.getByLabel("Email").fill(account.email);
    await page.getByLabel("Password").fill(account.password);
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page.getByText("The email or password is not right.")).toBeVisible();

    await page.getByLabel("Password").fill(newPassword);
    await page.getByRole("button", { name: "Sign in" }).click();
    await expect(page).toHaveURL(/\/dashboard$/);
    await expect(page.getByRole("heading", { name: /Namaste/ })).toBeVisible();
  });
});
