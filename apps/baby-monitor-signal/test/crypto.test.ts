import { describe, expect, it } from "vitest";
import {
  b64uDecode,
  b64uEncode,
  claimTokenFromSecret,
  randomCode,
  timingSafeEqualStr,
  utf8,
  verifySignature,
} from "../src/crypto";
import { newDevice, sign } from "./helpers";

describe("b64u", () => {
  it("round-trips without padding", () => {
    const bytes = new Uint8Array([0xfb, 0xff, 0x00, 0x10, 0x7e]);
    const text = b64uEncode(bytes);
    expect(text).not.toMatch(/[=+/]/);
    expect(b64uDecode(text)).toEqual(bytes);
  });

  it("rejects padding, the standard alphabet, wrong lengths and non-canonical forms", () => {
    expect(b64uDecode("AAAA==")).toBeNull();
    expect(b64uDecode("ab+/")).toBeNull();
    expect(b64uDecode("AAAA", 4)).toBeNull();
    expect(b64uDecode("A")).toBeNull();
    // "AB" and "AA" both decode to [0x00]; only "AA" is canonical.
    expect(b64uDecode("AA")).toEqual(new Uint8Array([0]));
    expect(b64uDecode("AB")).toBeNull();
  });
});

describe("signatures", () => {
  it("verifies P1363 P-256 signatures over UTF-8 text", async () => {
    const d = await newDevice();
    const sig = await sign(d, "bm-test|ü");
    expect(b64uDecode(sig, 64)).not.toBeNull();
    expect(await verifySignature(d.pub, sig, "bm-test|ü")).toBe(true);
    expect(await verifySignature(d.pub, sig, "bm-test|u")).toBe(false);
  });

  it("rejects another key, malformed keys and malformed signatures", async () => {
    const a = await newDevice();
    const b = await newDevice();
    const sig = await sign(a, "m");
    expect(await verifySignature(b.pub, sig, "m")).toBe(false);
    expect(await verifySignature("AAAA", sig, "m")).toBe(false);
    // 65 bytes with the right prefix but not a point on the curve.
    const notOnCurve = b64uEncode(
      new Uint8Array([4, ...new Uint8Array(64).fill(1)]),
    );
    expect(await verifySignature(notOnCurve, sig, "m")).toBe(false);
    expect(await verifySignature(a.pub, sig.slice(0, -2), "m")).toBe(false);
  });
});

describe("claim token", () => {
  it("is b64u(SHA-256('bm-claim-v1' ‖ secret))", async () => {
    const secret = new Uint8Array(32).fill(7);
    const expected = new Uint8Array(
      await crypto.subtle.digest(
        "SHA-256",
        new Uint8Array([...utf8("bm-claim-v1"), ...secret]),
      ),
    );
    expect(await claimTokenFromSecret(secret)).toBe(b64uEncode(expected));
  });
});

describe("misc", () => {
  it("makes 6-digit codes", () => {
    for (let i = 0; i < 200; i++) expect(randomCode()).toMatch(/^\d{6}$/);
  });

  it("compares strings", () => {
    expect(timingSafeEqualStr("abc", "abc")).toBe(true);
    expect(timingSafeEqualStr("abc", "abd")).toBe(false);
    expect(timingSafeEqualStr("abc", "abcd")).toBe(false);
  });
});
