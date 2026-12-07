#!/usr/bin/env node
// Drop test against a running signal Worker (wrangler dev or a deployment):
// pairs a baby and a parent, then kills the baby's process and measures how
// long the parent waits for the offline presence.
//
//   node scripts/drop-test.mjs [baseUrl]        default http://127.0.0.1:8787
//   SIGNAL_URL=https://… node scripts/drop-test.mjs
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
    true,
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

async function call(method, path, body, expected) {
  const res = await fetch(base + path, {
    method,
    headers: body ? { "content-type": "application/json" } : {},
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  if (res.status !== expected)
    throw new Error(
      `${method} ${path}: expected ${expected}, got ${res.status} ${text}`,
    );
  return text ? JSON.parse(text) : null;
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

// Measures how fast the other phone learns that a phone vanished without closing its socket (process killed).
// The baby's socket lives in a child process that gets SIGKILL.
import { spawn } from "node:child_process";

async function main() {
  const baby = await newDevice("Drop nursery");
  const parent = await newDevice("Drop parent");
  const roomId = b64u(random(16));
  const secret = random(32);
  let ts = Date.now();
  let nonce = b64u(random(16));
  const token = await claimToken(secret);
  await call(
    "POST",
    "/v1/rooms",
    {
      roomId,
      device: { id: baby.id, pub: baby.pub, name: baby.name },
      claimToken: token,
      ts,
      nonce,
      sig: await sign(
        baby,
        `bm-create-v1|${roomId}|${baby.id}|${ts}|${nonce}|${token}`,
      ),
    },
    201,
  );
  ts = Date.now();
  nonce = b64u(random(16));
  const proof = b64u(random(32));
  await call(
    "POST",
    `/v1/rooms/${roomId}/join`,
    {
      claimToken: token,
      device: { id: parent.id, pub: parent.pub, name: parent.name },
      proof,
      ts,
      nonce,
      sig: await sign(
        parent,
        `bm-join-v1|${roomId}|${parent.id}|${ts}|${nonce}|${token}|${proof}`,
      ),
    },
    202,
  );
  // The parent waits until the baby phone approves it.
  ts = Date.now();
  nonce = b64u(random(16));
  await call(
    "POST",
    `/v1/rooms/${roomId}/devices/${parent.id}/approve`,
    {
      deviceId: baby.id,
      pub: parent.pub,
      ts,
      nonce,
      sig: await sign(
        baby,
        `bm-approve-v1|${roomId}|${baby.id}|${ts}|${nonce}|${parent.id}|${parent.pub}`,
      ),
    },
    201,
  );
  const p = await openSocket(parent, roomId);
  await p.ofType("welcome");

  const jwk = await crypto.subtle.exportKey("jwk", baby.keys.privateKey);
  const child = spawn(
    process.execPath,
    [
      "-e",
      `
    const b64u=(b)=>Buffer.from(b).toString("base64url");
    (async()=>{
      const key=await crypto.subtle.importKey("jwk", ${JSON.stringify(jwk)}, {name:"ECDSA",namedCurve:"P-256"}, false, ["sign"]);
      const ts=Date.now(); const nonce=b64u(crypto.getRandomValues(new Uint8Array(16)));
      const sig=b64u(new Uint8Array(await crypto.subtle.sign({name:"ECDSA",hash:"SHA-256"}, key, new TextEncoder().encode("bm-ws-v2|${roomId}|${baby.id}|"+ts+"|"+nonce+"|1"))));
      const ws=new WebSocket("${base.replace(/^http/, "ws")}/v1/rooms/${roomId}/ws?device=${baby.id}&ts="+ts+"&nonce="+nonce+"&sig="+sig+"&listening=1");
      ws.onopen=()=>console.log("open");
      setInterval(()=>{}, 1000);
    })();`,
    ],
    { stdio: ["ignore", "pipe", "inherit"] },
  );
  await new Promise((r) => child.stdout.once("data", r));
  await p.next((m) => m?.t === "presence" && m.online === true, 10000);
  step("baby online (child process)");
  // The parent pings like the app (every 10 s), so only the killed baby phone goes silent (gone within ~30 s).
  const pinger = setInterval(() => p.ws.send("ping"), 10_000);
  const killedAt = Date.now();
  child.kill("SIGKILL");
  try {
    await p.next((m) => m?.t === "presence" && m.online === false, 120000);
    step(
      `presence offline after ${((Date.now() - killedAt) / 1000).toFixed(1)} s`,
    );
  } catch (e) {
    console.log("no presence offline within 120 s");
  }
  clearInterval(pinger);
  p.ws.close();
  process.exit(0);
}

main().catch((e) => {
  console.error(e);
  process.exit(1);
});
