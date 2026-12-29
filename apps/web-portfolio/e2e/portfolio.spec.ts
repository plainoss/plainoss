import { expect, test, type Page, type TestInfo } from "@playwright/test";
import { mkdirSync } from "node:fs";
import path from "node:path";

async function saveQaScreenshot(
  page: Page,
  testInfo: TestInfo,
  filename: string,
  fullPage = true,
) {
  const qaDir = process.env.QA_SCREENSHOT_DIR;
  if (qaDir) {
    mkdirSync(qaDir, { recursive: true });
    await page.screenshot({
      path: path.join(qaDir, filename),
      fullPage,
    });
  } else {
    await page.screenshot({
      path: testInfo.outputPath(filename),
      fullPage,
    });
  }
}

async function assertNoHorizontalOverflow(page: Page) {
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth > window.innerWidth,
  );
  expect(overflow).toBe(false);
}

async function assertAllImagesLoaded(page: Page) {
  const imgs = page.locator("img");
  const count = await imgs.count();
  for (let i = 0; i < count; i++) {
    const img = imgs.nth(i);
    if (await img.isVisible()) {
      await img.scrollIntoViewIfNeeded();
      await expect
        .poll(
          async () =>
            img.evaluate(
              (el: HTMLImageElement) => el.complete && el.naturalWidth > 0,
            ),
          { timeout: 5000 },
        )
        .toBe(true);
    }
  }
  await page.evaluate(() => window.scrollTo(0, 0));
}

test.describe("PlainOSS Portfolio E2E", () => {
  test("renders overview with all 5 apps, accurate Dual-Native copy, and valid media", async ({
    page,
  }) => {
    await page.goto("/");
    await expect(page).toHaveTitle(/PlainOSS/);
    await expect(page.locator("article.app-card")).toHaveCount(5);

    const bodyText = await page.locator("body").innerText();
    expect(bodyText).not.toMatch(/Shared Kotlin/i);
    expect(bodyText).not.toMatch(/Pure Kotlin/i);

    await assertAllImagesLoaded(page);
    await assertNoHorizontalOverflow(page);

    for (const name of [
      "AR Ruler",
      "Sun Tracker",
      "Speedometer",
      "Plain Tuner",
      "Baby Monitor",
    ]) {
      await expect(
        page.locator("h2.card-title", { hasText: name }),
      ).toBeVisible();
    }
  });

  test("navigates across all app routes, supports popstate back/forward, and handles 404", async ({
    page,
  }) => {
    await page.goto("/");

    // Navigate to /ar-ruler via card link
    await page.locator('a[data-route="/ar-ruler"]').first().click();
    await expect(page).toHaveURL(/\/ar-ruler$/);
    await expect(page.locator("h1", { hasText: "AR Ruler" })).toBeVisible();
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute(
      "content",
      "index, follow",
    );
    await expect(page.locator('link[rel="canonical"]')).toHaveAttribute(
      "href",
      "https://plainoss.app/ar-ruler",
    );
    await expect(page.locator("body")).toContainText(
      "Dual-native Kotlin and Swift 6",
    );
    await assertAllImagesLoaded(page);

    // Navigate to /plain-tuner via "More PlainOSS apps"
    await page.locator('a[data-route="/plain-tuner"]').click();
    await expect(page).toHaveURL(/\/plain-tuner$/);
    await expect(page.locator("h1", { hasText: "Plain Tuner" })).toBeVisible();
    await expect(page.locator("body")).toContainText(
      "Dual-native Kotlin and Swift 6",
    );

    // Browser Back & Forward (popstate)
    await page.goBack();
    await expect(page).toHaveURL(/\/ar-ruler$/);
    await expect(page.locator("h1", { hasText: "AR Ruler" })).toBeVisible();

    await page.goBack();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.locator("h1", { hasText: "PlainOSS" })).toBeVisible();

    await page.goForward();
    await expect(page).toHaveURL(/\/ar-ruler$/);
    await expect(page.locator("h1", { hasText: "AR Ruler" })).toBeVisible();

    // Direct 404 route sets noindex and removes canonical
    await page.goto("/non-existent-page");
    await expect(
      page.locator("h1", { hasText: "Page not found" }),
    ).toBeVisible();
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute(
      "content",
      "noindex, follow",
    );
    await expect(page.locator('link[rel="canonical"]')).toHaveCount(0);

    // Return home via 404 CTA
    await page.locator('a[data-route="/"]').last().click();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.locator('meta[name="robots"]')).toHaveAttribute(
      "content",
      "index, follow",
    );
  });

  test("lightbox supports click, keyboard arrows, Escape, and focus restoration", async ({
    page,
  }) => {
    await page.goto("/sun-tracker");
    const firstShot = page.locator("[data-shot-index='0']");
    await firstShot.focus();
    await firstShot.click();

    const dialog = page.locator("dialog#lightbox");
    await expect(dialog).toBeVisible();
    await expect(page.locator("#lightbox-count")).toHaveText("1 / 5");

    // Keyboard ArrowRight & ArrowLeft
    await page.keyboard.press("ArrowRight");
    await expect(page.locator("#lightbox-count")).toHaveText("2 / 5");
    await page.keyboard.press("ArrowLeft");
    await expect(page.locator("#lightbox-count")).toHaveText("1 / 5");

    // Mouse Next / Prev buttons
    await page.locator("#lightbox-next").click();
    await expect(page.locator("#lightbox-count")).toHaveText("2 / 5");
    await page.locator("#lightbox-prev").click();
    await expect(page.locator("#lightbox-count")).toHaveText("1 / 5");

    // Escape closes dialog and restores focus to trigger
    await page.keyboard.press("Escape");
    await expect(dialog).not.toBeVisible();
    await expect(firstShot).toBeFocused();
  });

  test("theme toggle cycles system -> dark -> light and updates theme-color meta", async ({
    page,
  }) => {
    await page.goto("/");
    const toggle = page.locator("#theme-toggle");
    const themeColor = page.locator('meta[name="theme-color"]');

    await expect(toggle).toHaveText("Theme: system");

    await toggle.click();
    await expect(toggle).toHaveText("Theme: dark");
    await expect(page.locator("html")).toHaveAttribute("data-theme", "dark");
    await expect(themeColor).toHaveAttribute("content", "#0c0e10");

    await toggle.click();
    await expect(toggle).toHaveText("Theme: light");
    await expect(page.locator("html")).toHaveAttribute("data-theme", "light");
    await expect(themeColor).toHaveAttribute("content", "#f6f6f3");

    await toggle.click();
    await expect(toggle).toHaveText("Theme: system");
  });

  test("captures desktop and mobile visual QA screenshots in dark and light themes", async ({
    page,
  }, testInfo) => {
    const viewports = [
      { name: "desktop", width: 1440, height: 900 },
      { name: "mobile", width: 390, height: 844 },
    ];

    for (const vp of viewports) {
      await page.setViewportSize({ width: vp.width, height: vp.height });

      for (const theme of ["dark", "light"] as const) {
        await page.emulateMedia({ colorScheme: theme });
        await page.goto("/");
        await page.evaluate((t) => {
          localStorage.setItem("plainoss-theme", t);
          document.documentElement.setAttribute("data-theme", t);
        }, theme);
        await page.reload();
        await assertNoHorizontalOverflow(page);
        await assertAllImagesLoaded(page);
        await saveQaScreenshot(
          page,
          testInfo,
          `portfolio-home-${vp.name}-${theme}.png`,
          true,
        );

        await page.goto("/ar-ruler");
        await assertNoHorizontalOverflow(page);
        await assertAllImagesLoaded(page);
        await saveQaScreenshot(
          page,
          testInfo,
          `portfolio-detail-${vp.name}-${theme}.png`,
          true,
        );

        if (vp.name === "desktop" && theme === "dark") {
          await page.locator("[data-shot-index='0']").click();
          await expect(page.locator("dialog#lightbox")).toBeVisible();
          await saveQaScreenshot(
            page,
            testInfo,
            `portfolio-lightbox-${vp.name}-${theme}.png`,
            false,
          );
          await page.keyboard.press("Escape");
        }
      }
    }
  });
});
