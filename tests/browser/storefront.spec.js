const { test, expect } = require("@playwright/test");

test("catalogue, genres, rental bag and mobile layout", async ({ page }) => {
  const errors = [];
  page.on("pageerror", (error) => errors.push(error.message));
  await page.goto("/");
  await expect(page.locator(".product-card")).toHaveCount(12);
  await page.getByRole("button", { name: "Flowers & bouquets", exact: true }).click();
  await expect(page.locator(".product-card")).toHaveCount(4);
  await page.getByRole("button", { name: "A little comfort", exact: true }).click();
  await expect(page.locator(".product-card")).toHaveCount(3);
  await page.getByRole("button", { name: "Rent The Secret Garden", exact: true }).click();
  await page.getByRole("button", { name: "Open shopping bag" }).click();
  await expect(page.locator("#cart-items")).toContainText("The Secret Garden");
  await page.locator("[data-rental-days]").selectOption("14");
  await expect(page.locator("#cart-totals")).toContainText("668");
  await expect(page.locator("#checkout-error")).toContainText("not enabled");
  await page.getByRole("button", { name: "Close shopping bag" }).click();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  expect(errors).toEqual([]);
});

test("customer can register, reserve a reading seat and cancel it", async ({ page }, testInfo) => {
  await page.goto("/");
  await expect(page.locator(".product-card")).toHaveCount(12);
  await page.getByRole("button", { name: "Sign in", exact: true }).click();
  await page.locator("#auth-toggle").click();
  await page.locator("#auth-form input[name=name]").fill("A reader");
  await page.locator("#auth-form input[name=email]").fill(`reader-${testInfo.project.name}@example.test`);
  await page.locator("#auth-form input[name=password]").fill("browser-reader-password");
  await page.locator("#auth-form button[type=submit]").click();
  await expect(page.locator("#auth-dialog")).not.toBeVisible();
  await expect(page.locator("#account-button")).toHaveText("My corner");
  const tomorrow = new Date(Date.now() + 86400000).toLocaleDateString("en-CA", { timeZone: "Asia/Kolkata" });
  await page.locator("#booking-day").fill(tomorrow);
  await expect(page.locator("#booking-hour option[value='11']")).toBeAttached();
  await page.locator("#booking-hour").selectOption("11");
  await page.locator("#booking-form button[type=submit]").click();
  await expect(page.locator("#toast")).toContainText("reserved");
  await page.locator("#account-button").click();
  await expect(page.locator("#account-content")).toContainText("11:00 IST");
  await page.getByRole("button", { name: "Cancel booking" }).click();
  await expect(page.locator("#account-content")).toContainText("Cancelled");
});

test("owner can manage catalogue without exposing the desk to guests", async ({ page }) => {
  await page.goto("/");
  await expect(page.locator(".product-card")).toHaveCount(12);
  await expect(page.locator("#admin-button")).not.toBeVisible();
  await page.locator("#account-button").click();
  await page.locator("#auth-form input[name=email]").fill("owner@example.test");
  await page.locator("#auth-form input[name=password]").fill("browser-fixture-password");
  await page.locator("#auth-form button[type=submit]").click();
  await expect(page.locator("#admin-button")).toBeVisible();
  await page.locator("#admin-button").click();
  await page.locator(".admin-table button").first().click();
  await page.locator("#product-form input[name=stock]").fill("15");
  await page.locator("#product-form button[type=submit]").click();
  await expect(page.locator("#product-dialog")).not.toBeVisible();
  await expect(page.locator(".admin-table tbody tr").first()).toContainText("15");
});
