import { describe, expect, it } from "vitest";
import robotsTxt from "../public/robots.txt?raw";
import sitemapXml from "../public/sitemap.xml?raw";
import llmsTxt from "../public/llms.txt?raw";
import indexHtml from "../index.html?raw";
import { APPS, findAppBySlug } from "../src/apps";

const PUBLIC_MEDIA_FILES = new Set(
  Object.keys(import.meta.glob("../public/media/**/*.webp")).map((file) =>
    file.replace("../public", ""),
  ),
);

describe("PlainOSS portfolio catalog", () => {
  it("lists all five PlainOSS apps with unique slugs and store/source URLs", () => {
    expect(APPS).toHaveLength(5);
    const slugs = new Set(APPS.map((app) => app.slug));
    expect(slugs.size).toBe(APPS.length);

    for (const app of APPS) {
      expect(app.playStoreUrl).toMatch(
        /^https:\/\/play\.google\.com\/store\/apps\/details\?id=app\.plainoss\./,
      );
      expect(app.githubUrl).toMatch(
        /^https:\/\/github\.com\/plainoss\/plainoss\/tree\/main\/apps\//,
      );
      expect(app.screenshots.length).toBeGreaterThanOrEqual(4);
      expect(findAppBySlug(app.slug)).toEqual(app);

      // Verify platform/store link consistency
      if (app.appStoreUrl) {
        expect(app.platforms).toContain("iOS");
      } else {
        expect(app.platforms).toContain("iOS soon");
      }

      // Verify icon and every screenshot file exist under public/
      expect(PUBLIC_MEDIA_FILES.has(app.icon)).toBe(true);
      for (const shot of app.screenshots) {
        expect(PUBLIC_MEDIA_FILES.has(shot.src)).toBe(true);
        expect(shot.alt.trim().length).toBeGreaterThan(0);
        expect(shot.caption.trim().length).toBeGreaterThan(0);
      }
    }
  });

  it("uses accurate Dual-Native descriptions with no stale shared-Kotlin copy", () => {
    const serialized = JSON.stringify(APPS);
    expect(serialized).not.toMatch(/Shared Kotlin/i);
    expect(serialized).not.toMatch(/Pure Kotlin/i);
    expect(serialized).not.toMatch(/\bKMP\b/);

    expect(llmsTxt).not.toMatch(/Shared Kotlin/i);
    expect(llmsTxt).not.toMatch(/Pure Kotlin/i);
    expect(llmsTxt).toContain("Dual-native");
    expect(indexHtml).not.toMatch(/Shared Kotlin/i);
  });

  it("allows all crawlers and lists every app in sitemap.xml and llms.txt", () => {
    expect(robotsTxt).toContain("User-agent: *");
    expect(robotsTxt).toContain("Allow: /");
    expect(robotsTxt).not.toContain("Disallow:");
    expect(robotsTxt).toContain("Sitemap: https://plainoss.app/sitemap.xml");

    expect(sitemapXml).toContain("<loc>https://plainoss.app/</loc>");

    for (const app of APPS) {
      expect(sitemapXml).toContain(
        `<loc>https://plainoss.app/${app.slug}</loc>`,
      );
      expect(llmsTxt).toContain(`https://plainoss.app/${app.slug}`);
      expect(llmsTxt).toContain(app.playStoreUrl);
      expect(llmsTxt).toContain(app.githubUrl);
      expect(llmsTxt).toContain(app.privacyUrl);
      if (app.webAppUrl) {
        expect(llmsTxt).toContain(app.webAppUrl);
      }
    }
  });
});
