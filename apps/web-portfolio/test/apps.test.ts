import { describe, expect, it } from "vitest";
import { APPS, findAppBySlug } from "../src/apps";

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
    }
  });
});
