#!/usr/bin/env node
// End-to-end smoke test against a running signal Worker (wrangler dev or a
// deployment). Walks the whole pairing flow the way the app does and relays a
// message in both directions over two WebSockets.
//
//   node scripts/smoke.mjs [baseUrl]        default http://127.0.0.1:8787
//   SIGNAL_URL=https://… node scripts/smoke.mjs
//
// Needs Node 22+ (global WebSocket and WebCrypto). Exits non-zero on failure.

const base = (
  process.argv[2] ??
  process.env.SIGNAL_URL ??
  "http://127.0.0.1:8787"
).replace(/\/$/, "");
const enc = new TextEncoder();

const b64u = (bytes) => Buffer.from(bytes).toString("base64url");
const random = (n) => crypto.getRandomValues(new Uint8Array(n));

async function newDevice(name) {
  const keys = await crypto.subtle.generateKey(
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign", "verify"],
  );
  const pub = new Uint8Array(
    await crypto.subtle.exportKey("raw", keys.publicKey),
  );
  return { id: b64u(random(16)), pub: b64u(pub), name, keys };
}

// WebCrypto produces IEEE P1363 (r‖s) signatures, as the protocol requires.
async function sign(device, message) {
  const sig = await crypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" },
    device.keys.privateKey,
    enc.encode(message),
  );
  return b64u(new Uint8Array(sig));
}

async function claimToken(secretBytes) {
  const data = new Uint8Array([...enc.encode("bm-claim-v1"), ...secretBytes]);
  return b64u(new Uint8Array(await crypto.subtle.digest("SHA-256", data)));
}

async function call(method, path, body, expected, headers = {}) {
  const res = await fetch(base + path, {
    method,
    headers: body
      ? { "content-type": "application/json", ...headers }
      : headers,
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  if (res.status !== expected)
    throw new Error(
      `${method} ${path}: expected ${expected}, got ${res.status} ${text}`,
    );
  return text ? JSON.parse(text) : null;
}

const nonce = () => b64u(random(16));

// A sealed relay payload as the phones send it; the server never looks inside.
const box = (label) => b64u(enc.encode(`sealed ${label}`));

/** Signed headers for GET devices and DELETE device. */
async function signedHeaders(device, message, ts, n) {
  return {
    "x-bm-device": device.id,
    "x-bm-ts": String(ts),
    "x-bm-nonce": n,
    "x-bm-sig": await sign(device, message),
  };
}

async function listDevices(device, roomId, expected) {
  const ts = Date.now();
  const n = nonce();
  return call(
    "GET",
    `/v1/rooms/${roomId}/devices`,
    null,
    expected,
    await signedHeaders(
      device,
      `bm-devices-v1|${roomId}|${device.id}|${ts}|${n}`,
      ts,
      n,
    ),
  );
}

/** Creates the room, or opens (restarts) an invite in it: the same request. */
async function openRoom(baby, roomId, token) {
  const ts = Date.now();
  const n = nonce();
  return call(
    "POST",
    "/v1/rooms",
    {
      roomId,
      device: { id: baby.id, pub: baby.pub, name: baby.name },
      claimToken: token,
      ts,
      nonce: n,
      sig: await sign(
        baby,
        `bm-create-v1|${roomId}|${baby.id}|${ts}|${n}|${token}`,
      ),
    },
    201,
  );
}

function step(label) {
  console.log(`ok  ${label}`);
}

async function openSocket(device, roomId, listening = true) {
  const ts = Date.now();
  const nonce = b64u(random(16));
  const l = listening ? "1" : "0";
  const sig = await sign(
    device,
    `bm-ws-v2|${roomId}|${device.id}|${ts}|${nonce}|${l}`,
  );
  const q = new URLSearchParams({
    device: device.id,
    ts: String(ts),
    nonce,
    sig,
    listening: l,
  });
  const ws = new WebSocket(
    `${base.replace(/^http/, "ws")}/v1/rooms/${roomId}/ws?${q}`,
  );
  const inbox = [];
  const waiters = [];
  ws.addEventListener("message", (e) => {
    const msg = e.data === "pong" ? "pong" : JSON.parse(e.data);
    inbox.push(msg);
    waiters.splice(0).forEach((w) => w());
  });
  await new Promise((resolve, reject) => {
    ws.addEventListener("open", resolve, { once: true });
    ws.addEventListener(
      "error",
      () => reject(new Error(`WebSocket for ${device.name} failed`)),
      { once: true },
    );
  });
  async function next(pred, timeoutMs = 5000) {
    const deadline = Date.now() + timeoutMs;
    for (;;) {
      const i = inbox.findIndex(pred);
      if (i >= 0) return inbox.splice(i, 1)[0];
      const left = deadline - Date.now();
      if (left <= 0)
        throw new Error(
          `${device.name}: timed out; inbox ${JSON.stringify(inbox)}`,
        );
      await new Promise((r) => {
        const t = setTimeout(r, left);
        waiters.push(() => (clearTimeout(t), r()));
      });
    }
  }
  return { ws, next, ofType: (t) => next((m) => m?.t === t) };
}

async function main() {
  console.log(`signal server: ${base}`);
  const health = await call("GET", "/v1/health", null, 200);
  if (health.ok !== true) throw new Error("health not ok");
  step(`health (version ${health.version})`);

  const baby = await newDevice("Smoke nursery");
  const parent = await newDevice("Smoke parent");
  const roomId = b64u(random(16));

  const created = await openRoom(baby, roomId, await claimToken(random(32)));
  if (created.roomId !== roomId || typeof created.expiresAt !== "number")
    throw new Error("create returned an unexpected body");
  step("create room");

  const sb = await openSocket(baby, roomId);
  const wb = await sb.ofType("welcome");
  if (!Array.isArray(wb.pending) || wb.pending.length !== 0)
    throw new Error("baby welcome should list no pending parents");
  step(
    `baby socket (ice servers: ${wb.iceServers.map((s) => [].concat(s.urls)[0]).join(", ")})`,
  );

  // A fresh pairing secret for the parent, offered as an invite (POST /v1/rooms again).
  const secretBytes = random(32);
  const secret = b64u(secretBytes);
  const token = await claimToken(secretBytes);
  await openRoom(baby, roomId, token);
  step("invite");

  let ts = Date.now();
  let n = nonce();
  const { code } = await call(
    "POST",
    "/v1/codes",
    {
      roomId,
      deviceId: baby.id,
      secret,
      ts,
      nonce: n,
      sig: await sign(
        baby,
        `bm-code-v1|${roomId}|${baby.id}|${ts}|${n}|${secret}`,
      ),
    },
    201,
  );
  step(`code ${code}`);

  const claimed = await call("POST", "/v1/codes/claim", { code }, 200);
  if (claimed.roomId !== roomId || claimed.secret !== secret)
    throw new Error("claim returned the wrong pairing");
  await call("POST", "/v1/codes/claim", { code }, 404);
  step("claim (and second claim refused)");

  ts = Date.now();
  n = nonce();
  const claimedToken = await claimToken(
    Buffer.from(claimed.secret, "base64url"),
  );
  // The app sends HMAC(pairKey, …) here; the server only stores and forwards it.
  const proof = b64u(random(32));
  const joined = await call(
    "POST",
    `/v1/rooms/${roomId}/join`,
    {
      claimToken: claimedToken,
      device: { id: parent.id, pub: parent.pub, name: parent.name },
      proof,
      ts,
      nonce: n,
      sig: await sign(
        parent,
        `bm-join-v1|${roomId}|${parent.id}|${ts}|${n}|${claimedToken}|${proof}`,
      ),
    },
    202,
  );
  if (joined.pending !== true) throw new Error("join should be pending");
  const waiting = await sb.next(
    (m) => m?.t === "pending" && m.devices.some((d) => d.id === parent.id),
  );
  if (
    waiting.devices[0].proof !== proof ||
    waiting.devices[0].pub !== parent.pub
  )
    throw new Error("pending entry lacks the parent's key or proof");
  const stillWaiting = await listDevices(parent, roomId, 202);
  if (stillWaiting.pending !== true)
    throw new Error("waiting parent should see pending");
  step("join (pending; baby told, parent waits)");

  ts = Date.now();
  n = nonce();
  const approved = await call(
    "POST",
    `/v1/rooms/${roomId}/devices/${parent.id}/approve`,
    {
      deviceId: baby.id,
      pub: parent.pub,
      ts,
      nonce: n,
      sig: await sign(
        baby,
        `bm-approve-v1|${roomId}|${baby.id}|${ts}|${n}|${parent.id}|${parent.pub}`,
      ),
    },
    201,
  );
  if (approved.devices.length !== 2)
    throw new Error("approve returned unexpected devices");
  await sb.next((m) => m?.t === "pending" && m.devices.length === 0);
  const listed = await listDevices(parent, roomId, 200);
  if (listed.devices.length !== 2)
    throw new Error("devices returned unexpected devices");
  step("approve (pending cleared, parent sees devices)");

  const sp = await openSocket(parent, roomId);
  await sp.ofType("welcome");
  const presence = await sb.ofType("presence");
  if (
    presence.id !== parent.id ||
    presence.online !== true ||
    presence.listening !== true
  )
    throw new Error("bad presence");
  step("parent socket + presence");

  // A relayed message without a sealed box is dropped; the next one arrives.
  sp.ws.send(JSON.stringify({ t: "offer", to: baby.id, sdp: "v=0 plain" }));
  sp.ws.send(JSON.stringify({ t: "offer", to: baby.id, box: box("offer") }));
  const offer = await sb.ofType("offer");
  if (offer.from !== parent.id || offer.box !== box("offer") || "sdp" in offer)
    throw new Error(`bad offer relay ${JSON.stringify(offer)}`);
  sb.ws.send(
    JSON.stringify({
      t: "answer",
      to: parent.id,
      box: box("answer"),
      extra: "dropped",
    }),
  );
  const answer = await sp.ofType("answer");
  if (
    answer.from !== baby.id ||
    answer.box !== box("answer") ||
    "extra" in answer
  )
    throw new Error(`bad answer relay ${JSON.stringify(answer)}`);
  sb.ws.send(
    JSON.stringify({ t: "status", to: parent.id, box: box("status") }),
  );
  const status = await sp.ofType("status");
  if (status.from !== baby.id) throw new Error("bad status relay");
  sp.ws.send(JSON.stringify({ t: "hello", to: baby.id, box: box("hello") }));
  const hello = await sb.ofType("hello");
  if (hello.from !== parent.id) throw new Error("bad hello relay");
  step("relay offer/answer/status/hello (unsealed message dropped)");

  sb.ws.send("ping");
  await sb.next((m) => m === "pong");
  step("ping/pong");

  sp.ws.send(JSON.stringify({ t: "leave" }));
  sp.ws.close(1000, "done");
  const offline = await sb.ofType("presence");
  if (offline.online !== false) throw new Error("expected offline presence");
  const leaked = await sb.next((m) => m?.t === "leave", 0).catch(() => null);
  if (leaked) throw new Error("leave should not be relayed");
  step("leave + presence offline");

  ts = Date.now();
  n = nonce();
  const del = await fetch(`${base}/v1/rooms/${roomId}/devices/${baby.id}`, {
    method: "DELETE",
    headers: await signedHeaders(
      baby,
      `bm-delete-v1|${roomId}|${baby.id}|${ts}|${n}|${baby.id}`,
      ts,
      n,
    ),
  });
  if (del.status !== 204) throw new Error(`delete room: ${del.status}`);
  const closeCode = await new Promise((resolve) => {
    if (sb.ws.readyState === WebSocket.CLOSED) resolve(null);
    sb.ws.addEventListener("close", (e) => resolve(e.code), { once: true });
  });
  if (closeCode !== 4003)
    throw new Error(`expected close 4003, got ${closeCode}`);
  const gone = await listDevices(baby, roomId, 401);
  if (gone.error !== "unpaired") throw new Error("expected unpaired");
  step("delete room (baby socket closed with 4003, then 401 unpaired)");

  console.log("smoke test passed");
}

main().catch((e) => {
  console.error(`FAIL ${e.message}`);
  process.exit(1);
});
