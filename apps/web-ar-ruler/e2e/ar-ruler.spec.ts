import { expect, test, type Page, type TestInfo } from "@playwright/test";
import { mkdirSync } from "node:fs";
import path from "node:path";

async function saveQaScreenshot(
  page: Page,
  testInfo: TestInfo,
  filename: string,
) {
  const qaDir = process.env.QA_SCREENSHOT_DIR;
  if (qaDir) {
    mkdirSync(qaDir, { recursive: true });
    await page.screenshot({
      path: path.join(qaDir, filename),
      fullPage: false,
    });
  } else {
    await page.screenshot({
      path: testInfo.outputPath(filename),
      fullPage: false,
    });
  }
}

async function assertNoHorizontalOverflow(page: Page) {
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth > window.innerWidth,
  );
  expect(overflow).toBe(false);
}

test.describe("Web AR Ruler E2E", () => {
  test("launches interactive 3D sandbox when WebXR is unavailable and supports all 4 modes + 6 units", async ({
    page,
  }) => {
    await page.goto("/");

    const canvas = page.locator("#sandbox-canvas");
    await expect(canvas).toBeVisible();
    await expect(page.locator(".sandbox-status-chip")).toHaveText("3D Sandbox");
    await expect(page.getByTestId("metrics-value")).toHaveText("0");
    await expect(page.getByTestId("metrics-unit")).toHaveText("m");

    const box = await canvas.boundingBox();
    expect(box).not.toBeNull();
    const cx = box!.x + box!.width / 2;
    const cy = box!.y + box!.height / 2;

    // 1. Distance Mode: place 2 points on the 3D grid
    await page.mouse.click(cx - 80, cy);
    await expect(page.locator(".points-counter")).toHaveText("1 point placed");
    await page.mouse.click(cx + 80, cy);
    await expect(page.locator(".points-counter")).toHaveText("2 points placed");

    const distValMeters = Number(
      await page.getByTestId("metrics-value").innerText(),
    );
    expect(distValMeters).toBeGreaterThan(0);

    // Switch through all 6 distance units
    for (const u of ["cm", "mm", "in", "ft", "yd", "m"] as const) {
      await page.getByRole("button", { name: u, exact: true }).click();
      await expect(page.getByTestId("metrics-unit")).toHaveText(u);
    }

    // 2. Path Mode: place 3 points
    await page.getByRole("button", { name: "Path" }).click();
    await expect(page.locator(".metrics-mode-pill")).toHaveText(
      "Continuous Path",
    );
    await page.mouse.click(cx - 90, cy - 40);
    await page.mouse.click(cx, cy - 40);
    await page.mouse.click(cx + 60, cy + 50);
    await expect(page.locator(".points-counter")).toHaveText("3 points placed");

    // 3. Polygon / Area Mode via preset + unit check
    await page.getByLabel("Load Geometry Preset").selectOption("room");
    await expect(page.locator(".metrics-mode-pill")).toHaveText("Surface Area");
    await expect(page.getByTestId("metrics-value")).toHaveText("12");
    await expect(page.getByTestId("metrics-unit")).toHaveText("m²");

    // Save to History
    await page.getByRole("button", { name: "Save", exact: true }).click();
    await expect(page.locator(".badge-count")).toHaveText("1");

    // 4. Angle Mode via preset + deg/rad toggle
    await page.getByLabel("Load Geometry Preset").selectOption("sloped");
    await expect(page.locator(".metrics-mode-pill")).toHaveText(
      "Angle at Vertex P2",
    );
    await expect(page.getByTestId("metrics-value")).toHaveText("45");
    await expect(page.getByTestId("metrics-unit")).toHaveText("°");

    await page.getByRole("button", { name: "rad", exact: true }).click();
    await expect(page.getByTestId("metrics-unit")).toHaveText("rad");
  });

  test("supports keyboard shortcuts, undo, clear, history drawer persistence, and help modal", async ({
    page,
  }) => {
    await page.goto("/");

    // Load preset & save to history
    await page.getByLabel("Load Geometry Preset").selectOption("desk");
    await expect(page.getByTestId("metrics-value")).toHaveText("1.6");
    await page.getByRole("button", { name: "Save", exact: true }).click();

    // Undo via Z shortcut
    await page.keyboard.press("z");
    await expect(page.locator(".points-counter")).toHaveText("1 point placed");

    // Clear via C shortcut
    await page.keyboard.press("c");
    await expect(page.locator(".points-counter")).toHaveText("0 points placed");

    // Place via keyboard on focused canvas and clear via Delete & Escape
    await page.locator("#sandbox-canvas").focus();
    await page.keyboard.press("Space");
    await expect(page.locator(".points-counter")).toHaveText("1 point placed");
    await page.keyboard.press("Delete");
    await expect(page.locator(".points-counter")).toHaveText("0 points placed");

    // Reload and verify history persisted
    await page.reload();
    await expect(page.locator(".badge-count")).toHaveText("1");

    // Open History Drawer, verify record, delete it -> empty state
    await page.getByRole("button", { name: /Measurement History/ }).click();
    const historyDialog = page.locator("dialog.drawer-dialog");
    await expect(historyDialog).toBeVisible();
    await expect(historyDialog).toContainText("1.6 m");
    await historyDialog.getByRole("button", { name: "Delete" }).click();
    await expect(historyDialog).toContainText("No saved measurements yet.");
    await page.keyboard.press("Escape");
    await expect(historyDialog).not.toBeVisible();

    // Open Help Modal via ? shortcut and dismiss via Escape
    await page.keyboard.press("?");
    const helpDialog = page.locator("dialog.modal-dialog");
    await expect(helpDialog).toBeVisible();
    await expect(helpDialog).toContainText("AR Ruler Instructions & Shortcuts");
    await page.keyboard.press("Escape");
    await expect(helpDialog).not.toBeVisible();
  });

  test("toggles dark/light/system theme and captures desktop & mobile QA screenshots", async ({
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
        }, theme);
        await page.reload();
        await assertNoHorizontalOverflow(page);

        // Load room polygon so canvas & metrics look rich and measurable
        await page.getByLabel("Load Geometry Preset").selectOption("room");
        await expect(page.getByTestId("metrics-value")).toHaveText("12");
        await saveQaScreenshot(
          page,
          testInfo,
          `ar-ruler-sandbox-${vp.name}-${theme}.png`,
        );

        if (vp.name === "desktop" && theme === "dark") {
          await page.getByRole("button", { name: "Save", exact: true }).click();
          await page
            .getByRole("button", { name: /Measurement History/ })
            .click();
          await expect(page.locator("dialog.drawer-dialog")).toBeVisible();
          await saveQaScreenshot(
            page,
            testInfo,
            `ar-ruler-history-${vp.name}-${theme}.png`,
          );
          await page.keyboard.press("Escape");

          await page
            .getByRole("button", { name: "Help and Shortcuts" })
            .click();
          await expect(page.locator("dialog.modal-dialog")).toBeVisible();
          await saveQaScreenshot(
            page,
            testInfo,
            `ar-ruler-help-${vp.name}-${theme}.png`,
          );
          await page.keyboard.press("Escape");
        }
      }
    }
  });

  test("does not place spurious points on pointercancel", async ({ page }) => {
    await page.goto("/");

    const canvas = page.locator("#sandbox-canvas");
    await expect(canvas).toBeVisible();
    const box = await canvas.boundingBox();
    expect(box).not.toBeNull();
    const cx = box!.x + box!.width / 2;
    const cy = box!.y + box!.height / 2;

    await canvas.evaluate(
      (el, coords) => {
        el.dispatchEvent(
          new PointerEvent("pointerdown", {
            bubbles: true,
            button: 0,
            pointerId: 1,
            clientX: coords.cx,
            clientY: coords.cy,
          }),
        );
        el.dispatchEvent(
          new PointerEvent("pointercancel", {
            bubbles: true,
            button: 0,
            pointerId: 1,
            clientX: coords.cx,
            clientY: coords.cy,
          }),
        );
      },
      { cx, cy },
    );

    await expect(page.locator(".points-counter")).toHaveText("0 points placed");

    // Normal click still places a point cleanly afterwards
    await page.mouse.click(cx, cy);
    await expect(page.locator(".points-counter")).toHaveText("1 point placed");
  });

  test("rebinds and renders sandbox canvas cleanly after exiting WebXR AR", async ({
    page,
  }) => {
    await page.addInitScript(() => {
      class MockXRWebGLLayer {
        framebuffer = null;
        getViewport() {
          return { x: 0, y: 0, width: 320, height: 240 };
        }
      }
      Object.defineProperty(window, "XRWebGLLayer", {
        configurable: true,
        value: MockXRWebGLLayer,
      });

      for (const proto of [
        window.WebGL2RenderingContext?.prototype,
        window.WebGLRenderingContext?.prototype,
      ]) {
        if (proto) {
          Object.defineProperty(proto, "makeXRCompatible", {
            configurable: true,
            value: async () => undefined,
          });
        }
      }

      const xr = {
        isSessionSupported: async (mode: string) => mode === "immersive-ar",
        requestSession: async () => {
          const listeners = new Map<string, Array<(e?: unknown) => void>>();
          const session = {
            renderState: { baseLayer: null as unknown },
            updateRenderState: async (state: { baseLayer?: unknown }) => {
              session.renderState.baseLayer = state.baseLayer ?? null;
            },
            requestReferenceSpace: async () => ({}),
            requestHitTestSource: async () => ({}),
            addEventListener: (type: string, cb: (e?: unknown) => void) => {
              const list = listeners.get(type) ?? [];
              list.push(cb);
              listeners.set(type, list);
            },
            requestAnimationFrame: () => 1,
            end: async () => {
              for (const cb of listeners.get("end") ?? []) {
                cb();
              }
            },
          };
          return session;
        },
      };
      Object.defineProperty(navigator, "xr", {
        configurable: true,
        value: xr,
      });
    });

    await page.goto("/");
    const startArButton = page.getByRole("button", { name: "Start AR" });
    await expect(startArButton).toBeVisible();
    await expect(page.locator("#sandbox-canvas")).toBeVisible();

    // Enter AR -> sandbox canvas unmounts
    await startArButton.click();
    const exitArButton = page.getByRole("button", { name: "Exit AR Mode" });
    await expect(exitArButton).toBeVisible();
    await expect(page.locator("#sandbox-canvas")).toHaveCount(0);

    // Exit AR -> newly mounted sandbox canvas must be sized, rendered, and interactive
    await exitArButton.click();
    const remountedCanvas = page.locator("#sandbox-canvas");
    await expect(remountedCanvas).toBeVisible();

    const canvasState = await remountedCanvas.evaluate((el) => {
      const c = el as HTMLCanvasElement;
      const ctx = c.getContext("2d");
      if (!ctx || c.width === 0 || c.height === 0) {
        return { width: c.width, height: c.height, hasPaintedPixels: false };
      }
      const data = ctx.getImageData(0, 0, c.width, c.height).data;
      let hasPaintedPixels = false;
      for (let i = 3; i < data.length; i += 4) {
        if (data[i]! > 0) {
          hasPaintedPixels = true;
          break;
        }
      }
      return { width: c.width, height: c.height, hasPaintedPixels };
    });

    expect(canvasState.width).toBeGreaterThan(0);
    expect(canvasState.height).toBeGreaterThan(0);
    expect(canvasState.hasPaintedPixels).toBe(true);

    const box = await remountedCanvas.boundingBox();
    expect(box).not.toBeNull();
    await page.mouse.click(box!.x + box!.width / 2, box!.y + box!.height / 2);
    await expect(page.locator(".points-counter")).toHaveText("1 point placed");
  });
});
