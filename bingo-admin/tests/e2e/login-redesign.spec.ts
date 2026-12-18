import { mkdir } from "node:fs/promises";
import { expect, test } from "@playwright/test";

function relativeLuminance(color: string) {
  const channels = color.match(/\d+/g)?.slice(0, 3).map(Number) ?? [];
  const [red, green, blue] = channels.map((channel) => {
    const value = channel / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
}

function contrastRatio(foreground: string, background: string) {
  const luminances = [relativeLuminance(foreground), relativeLuminance(background)].sort((a, b) => b - a);
  return (luminances[0] + 0.05) / (luminances[1] + 0.05);
}

test("login layout stays responsive and keyboard accessible", async ({ page }, testInfo) => {
  const pageErrors: string[] = [];
  page.on("pageerror", (error) => pageErrors.push(error.message));

  await page.goto("/login");
  const brandPanel = page.getByTestId("login-brand-panel");
  const formPanel = page.getByTestId("login-form-panel");

  for (const viewport of [
    { name: "desktop", width: 1440, height: 900, split: true },
    { name: "tablet", width: 768, height: 1024, split: false },
    { name: "mobile", width: 390, height: 844, split: false },
  ]) {
    await page.setViewportSize({ width: viewport.width, height: viewport.height });
    await expect(formPanel).toBeVisible();
    await expect(page.locator("button.MuiButton-contained")).toHaveCount(1);
    const signInColors = await page.getByRole("button", { name: "Sign in" }).evaluate((element) => {
      const style = window.getComputedStyle(element);
      return { foreground: style.color, background: style.backgroundColor };
    });
    expect(contrastRatio(signInColors.foreground, signInColors.background)).toBeGreaterThanOrEqual(4.5);
    const utilityColor = await page.getByRole("button", { name: "Show password" }).evaluate(
      (element) => window.getComputedStyle(element).color,
    );
    expect(utilityColor).toBe("rgb(23, 36, 59)");
    if (viewport.split) {
      await expect(brandPanel).toBeVisible();
      const bounds = await brandPanel.boundingBox();
      expect((bounds?.width ?? 0) / viewport.width).toBeGreaterThan(0.4);
      expect((bounds?.width ?? 0) / viewport.width).toBeLessThan(0.44);
    } else {
      await expect(brandPanel).toBeHidden();
      await expect(
        page.getByTestId("login-form-panel").getByRole("heading", { name: "Sunset Bingo", exact: true }),
      ).toBeVisible();
    }

    const documentWidth = await page.evaluate(() => document.documentElement.scrollWidth);
    expect(documentWidth).toBeLessThanOrEqual(viewport.width);

    if (viewport.name !== "tablet") {
      const screenshotPath = testInfo.outputPath(`login-${viewport.name}.png`);
      await mkdir(testInfo.outputDir, { recursive: true });
      await page.screenshot({ path: screenshotPath, fullPage: true });
    }
  }

  await page.keyboard.press("Tab");
  const email = page.getByLabel("Email address");
  await expect(email).toBeFocused();
  expect(await email.evaluate((element) => element.matches(":focus-visible"))).toBe(true);
  expect(await email.getAttribute("autocomplete")).toBe("username");

  await page.keyboard.press("Tab");
  const password = page.locator('input[name="password"]');
  await expect(password).toBeFocused();
  expect(await password.getAttribute("autocomplete")).toBe("current-password");

  await page.keyboard.press("Tab");
  const showPassword = page.getByRole("button", { name: "Show password" });
  await expect(showPassword).toBeFocused();
  const focusRing = await showPassword.evaluate((element) => {
    const style = window.getComputedStyle(element);
    return { color: style.outlineColor, style: style.outlineStyle, width: style.outlineWidth };
  });
  expect(focusRing).toEqual({ color: "rgb(148, 56, 15)", style: "solid", width: "3px" });
  await showPassword.click();
  await expect(password).toHaveAttribute("type", "text");
  await expect(page.getByRole("button", { name: "Hide password" })).toBeVisible();

  await page.getByRole("button", { name: "Sign in" }).click();
  expect(await email.evaluate((element) => (element as HTMLInputElement).validity.valueMissing)).toBe(true);
  expect(pageErrors).toEqual([]);
});
