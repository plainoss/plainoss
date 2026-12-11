import { describe, expect, it, vi } from "vitest";
import worker from "../src/worker";

describe("plainoss.app worker redirect", () => {
  it("redirects www.plainoss.app to https://plainoss.app preserving path and query", async () => {
    const fetchMock = vi.fn();
    const res = await worker.fetch(
      new Request("https://www.plainoss.app/sun-tracker?ref=share"),
      { ASSETS: { fetch: fetchMock } },
    );

    expect(res.status).toBe(301);
    expect(res.headers.get("location")).toBe(
      "https://plainoss.app/sun-tracker?ref=share",
    );
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("upgrades http://www.plainoss.app and strips non-standard ports", async () => {
    const fetchMock = vi.fn();
    const res = await worker.fetch(
      new Request("http://www.plainoss.app:8080/plain-tuner"),
      { ASSETS: { fetch: fetchMock } },
    );

    expect(res.status).toBe(301);
    expect(res.headers.get("location")).toBe(
      "https://plainoss.app/plain-tuner",
    );
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("serves static assets for plainoss.app", async () => {
    const expected = new Response("ok", { status: 200 });
    const fetchMock = vi.fn().mockResolvedValue(expected);
    const req = new Request("https://plainoss.app/ar-ruler");
    const res = await worker.fetch(req, { ASSETS: { fetch: fetchMock } });

    expect(res).toBe(expected);
    expect(fetchMock).toHaveBeenCalledWith(req);
  });
});
