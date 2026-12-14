# Baby Monitor: signalling protocol

The contract between the app (`apps/baby-monitor-mobile`) and the Cloudflare Worker (`apps/baby-monitor-signal`). The Worker only brokers pairing and relays small messages it can't read. Audio and video go phone to phone over WebRTC.

All binary values are **base64url without padding** (`b64u`). All times are Unix milliseconds. All HTTP API bodies are JSON and must be sent as `content-type: application/json` (else `415 unsupported_media_type`), so a web page elsewhere can't post to the API without a CORS preflight, which the server never grants (it sends no CORS headers). Errors are `{ "error": "<code>", "message": "<text>" }`, using HTTP 400 (`bad_request`), 401 (`unauthorized`, or `unpaired`, see below), 403 (`forbidden`), 404 (`not_found`), 409 (`conflict`, or `superseded` for a WebSocket upgrade, see below), 410 (`expired`), 413 (`too_large`), 415 (`unsupported_media_type`), 429 (`rate_limited`, with a `retry-after` header in seconds) or 500 (`internal`). `409 room_full` uses `"error": "room_full"`. Unknown endpoints and methods return `404`. Request bodies are limited to 8 KiB.

Signed strings are signed as their UTF-8 bytes. Every signed request carries a `nonce` (16 random bytes) inside the signed string; the room remembers nonces for 10 minutes and refuses a repeat with `401 unauthorized` ("nonce already used"). Every `ts` must be within ±5 min of the server clock; otherwise the server returns `401` with an extra `"serverTime"` field so the app can tell a wrong clock from a bad key. The app then signs with the server's time from then on (its own clock plus the learned offset) and sends the request again at once (HTTP: once; WebSocket: the next attempt goes without backoff). Device names are 1–64 characters (trimmed) without control characters.

**`401 unpaired`** is the one answer for an unknown room, an unknown device and a bad signature, on every request signed by a device of the room (devices, delete, approve, codes, ws): nobody can probe which rooms or devices exist. A phone whose signatures are good reads it as "this pairing is gone". It acts on it only when it comes as the server's own JSON body (never on a bare status code from a proxy or captive portal, never on an exception's text) and only after asking a second time.

## Identities and secrets

- **Device**: each install has a random `deviceId` (16 bytes, b64u) and an **ECDSA P-256** key pair kept on the device. The public key is sent as **raw uncompressed point** (65 bytes, `0x04‖X‖Y`, b64u). Signatures are **IEEE P1363** (`r‖s`, 64 bytes, b64u), which matches WebCrypto. Android converts its DER signatures to this form.
- **Room**: `roomId` is 16 random bytes (b64u, 22 chars). The nursery ("baby") phone creates it. A room has exactly one `baby` device and 0–5 `parent` devices.
- **Pairing secret**: 32 random bytes made by the baby phone for each invite. The QR code's secret never leaves the phones. A 6-digit code is made only when the user asks for one, for a second invite with its own secret, which the server then holds behind the code (see `POST /v1/codes`). The baby phone records for each parent whether it paired by QR or by code; so does the parent.
  - `claimToken = b64u(SHA-256("bm-claim-v1" ‖ secret))`: the server stores this and the parent presents it.
  - `pairKey = HKDF-SHA256(ikm = secret, salt = roomId bytes, info = "bm-pair-v1", 32 bytes)`: known only to the two phones (and, for a code, potentially the server). It seals every relayed message (see "Sealed messages").
  - `proof = b64u(HMAC-SHA256(pairKey, "bm-join-proof-v1|<roomId>|<deviceId>|<pub>"))`: sent with a join. The baby phone checks it against its open invites' keys, which tells it which invite (QR or code) the parent used and binds the pair key to that device and public key. A waiting phone whose proof matches no invite is denied without asking the user.
- **Approval**: a parent that joins only waits. The baby phone shows "<name> wants to listen · Allow / Deny"; nothing reaches the parent (it can't even open a socket) until the user allows it. Pending pair keys on the baby phone expire with their invite (plus the 10-minute approval wait).
- **Check number**: while it waits, the joining phone shows four digits, and the baby phone's request shows the same four ("Allow only if that phone shows 47 21"): the first four bytes of `SHA-256("bm-check-v1|<proof>")` as a big-endian number, modulo 10 000, zero padded. A phone that got in line some other way (it guessed a 6-digit code first) shows up with a number the user's own phone doesn't show; the user's own phone then shows an error, not a number. It is made from the proof, so with a code a malicious server could match it too (it could derive the pair key anyway).

QR pairing is the stronger path: the server never has the key. With a code the server briefly holds the secret, so a malicious server could derive the pair key; the approval step still means nobody gets in unseen.

## QR payload

`bm1:<roomId>.<secret>` with `roomId` and `secret` both in b64u. The QR may be shown as a URL for scanners: `https://babymonitor.plainoss.app/p#bm1:<roomId>.<secret>`. The app accepts both forms.

## HTTP API

### `POST /v1/rooms`: open an invite, creating the room if needed (baby phone)

```json
{
  "roomId": "…",
  "device": { "id": "…", "pub": "…", "name": "Nursery" },
  "claimToken": "…",
  "ts": 1764660000000,
  "nonce": "…",
  "sig": "…"
}
```

`sig` signs `bm-create-v1|<roomId>|<deviceId>|<ts>|<nonce>|<claimToken>` with the device key.

- `201 { "roomId", "expiresAt" }`. The invite is valid for 10 minutes; posting an open `claimToken` again restarts its 10 minutes (the baby phone does that while its pairing screen shows the QR code or code).
- A room that doesn't exist is created with this device as its baby. In an existing room only its baby device (same id and `pub`) may open invites: anything else is `409 conflict`.
- A room holds at most 3 open invites; the oldest is dropped, and its code (if any) with it.
- Rate limited per client (below).

### `POST /v1/codes`: get a 6-digit code for an open invite (baby phone)

Body: `{ "roomId", "deviceId", "secret", "ts", "nonce", "sig" }`, where `sig` signs `bm-code-v1|<roomId>|<deviceId>|<ts>|<nonce>|<secret>`.

Only when the user asks for a code, for an invite of its own (never the QR code's). The server checks that `SHA-256("bm-claim-v1"‖secret)` matches an open invite of that room. It stores `code → { roomId, secret, expiresAt }` for 10 minutes (the invite's expiry) and returns `201 { "code": "482913", "expiresAt" }`.

Rules:

- Codes are 6 digits, uniformly random and unique among live codes. A room has at most 3 live codes (`409`).
- Asking again for the same open invite returns the same code (with the invite's current `expiresAt`).
- No open invite for that secret returns `404`, an expired one `410`. A parent device gets `403`; anything not signed by a device of the room `401 unpaired`.
- **In this path the server briefly knows the secret.** It deletes it on claim, on expiry, and when the invite is dropped or used.

### `POST /v1/codes/claim`: turn a code into the QR payload (parent phone)

Body: `{ "code": "482913" }`. Returns `200 { "roomId", "secret" }`.

Rules:

- A code can be claimed only once; after that it returns `404`. Unknown and expired codes also return `404`.
- A claimed code only gets a phone as far as the baby phone's approval prompt: guessing one doesn't let anyone listen.
- Per client, at most 10 failed claims per address (IPv4) or /64 (IPv6), and 30 per /24 (IPv4) or /48 (IPv6), per 10 minutes. Over that every claim from that client returns `429`, even with a valid code (it is the one guessing). A claim is counted before it is tried and taken back if it succeeds, so claims sent at once can't outrun the limit.
- Over 1000 failed claims per 10 minutes globally, wrong codes answer `429` instead of `404`, but a valid code always works: a flood elsewhere can't block a real pairing. So guessing from very many networks at once is slowed only by the per-client limits; a guessed code still only reaches the baby phone's approval prompt, with a check number the user's own phone doesn't show.
- Only failed claims count; a malformed code is `400` and does not count.

### `POST /v1/rooms/:roomId/join`: ask to become a parent

Body: `{ "claimToken", "device": { "id", "pub", "name" }, "proof", "ts", "nonce", "sig" }`, where `sig` signs `bm-join-v1|<roomId>|<deviceId>|<ts>|<nonce>|<claimToken>|<proof>`.

Returns `202 { "pending": true, "expiresAt" }`: the device now waits up to 10 minutes for the baby phone's approval. It learns nothing about the room.

Rules:

- The invite must match `claimToken` (else `404`, also for an unknown room) and not be expired (else `410`). It is consumed, and its code (if any) deleted.
- A parent already in the room may join again only with its own key and a live invite (it lost its pairing while the room kept it): it leaves the room (its sockets close with `4003`, the room gets `devices`) and waits for approval like any new phone, so the baby phone learns the pair key of the invite it used. Anything else from a device in the room is `409 conflict`: a key is never replaced. An approved device's `pairedAt` is the time of that approval, so the baby phone's pairing screen sees a returning phone as paired.
- The same join again (same device, key and `claimToken`, e.g. after a lost answer) gets the same answer; another key for a waiting device id is `409`.
- Parents plus waiting devices are at most 5 (`409 room_full`), and at most 3 devices wait at once (`409`).
- The baby's own device id cannot join as a parent (`409 conflict`).
- The baby phone's sockets receive `{"t":"pending", …}`.
- Rate limited per client (below).

### `POST /v1/rooms/:roomId/devices/:deviceId/approve`: admit a waiting parent (baby phone)

Body: `{ "deviceId", "pub", "ts", "nonce", "sig" }`, where `deviceId` is the baby's, `pub` the waiting device's key, and `sig` signs `bm-approve-v1|<roomId>|<babyId>|<ts>|<nonce>|<targetId>|<targetPub>`.

- `201 { "devices" }`: the device is now a parent. Online sockets receive `devices`, the baby's `pending`.
- No such waiting device (or its time ran out) `404`; another key waits under that id `409`; the room is full `409 room_full`; a parent signing `403`.

Denying is `DELETE /v1/rooms/:roomId/devices/:deviceId` by the baby. A waiting device that isn't allowed within 10 minutes is deleted (the room's alarm), and so is one that is denied; afterwards it reads `401 unpaired`.

### `GET /v1/rooms/:roomId/devices`: look without connecting

Auth headers: `x-bm-device`, `x-bm-ts`, `x-bm-nonce`, `x-bm-sig`. The signature covers `bm-devices-v1|<roomId>|<deviceId>|<ts>|<nonce>`.

- Returns `200 { "devices": [{"id","role","name","pairedAt","online","listening","lastSeen","stopped"}], "serverTime" }`: the same list as `welcome`. A baby phone is "listening" for the parent's start screen only with `listening: true`.
- For a device still waiting for approval: `202 { "pending": true, "expiresAt" }`. The joining phone asks every 2 s until it gets `200` (allowed) or `401 unpaired` twice (denied or expired). Leaving its waiting screen withdraws (`DELETE` of itself).
- Opens no socket: it can't replace the caller's own socket in the room and produces no `presence`. A parent phone uses it for its list of baby phones while it may be monitoring one of them.
- Unknown room or device, bad signature: `401 unpaired`; clock skew or a reused nonce `401 unauthorized`.

### `DELETE /v1/rooms/:roomId/devices/:deviceId`: unpair

Auth headers: `x-bm-device`, `x-bm-ts`, `x-bm-nonce`, `x-bm-sig`. The signature covers `bm-delete-v1|<roomId>|<signingDeviceId>|<ts>|<nonce>|<deviceId>`.

- A device may remove itself. The baby device may remove any parent, and deny any waiting device. A waiting device may withdraw itself.
- Removing the baby device deletes the whole room (`ctx.storage.deleteAll()`) and its codes.
- Open sockets of removed devices are closed with code `4003` ("unpaired").
- Returns `204`. Unknown target device `404`; a parent removing someone else `403`; unknown room, signing device or bad signature `401 unpaired`.

### Rate limits

Per client (an IPv4 address or IPv6 /64) and per network (IPv4 /24 or IPv6 /48), in fixed 10-minute windows, with `429` and `retry-after` beyond them:

| What                             | Per client | Per network |
| -------------------------------- | ---------- | ----------- |
| `POST /v1/rooms` (every request) | 30         | 100         |
| `POST …/join` (every attempt)    | 10         | 30          |
| Failed code claims               | 10         | 30          |

The counters live in `Limiter` Durable Objects keyed by a hash of the network, store only hashes, and are deleted when their window ends. Relayed WebSocket messages are limited per socket (a bucket of 400, refilled at 40 per second, far above what a session sends). `leave`, `alert`, `alert_end` and `bye` never count. A socket that sends beyond its budget is closed with `4004` ("rate limited", and the others hear it went) rather than having its messages dropped in silence; the phone reconnects like after any loss.

### `GET /v1/rooms/:roomId/ws`: WebSocket (both roles)

Query: `device`, `ts`, `nonce` (16 random bytes, b64u), `listening` (`1` or `0`) and `sig`, where `sig` signs `bm-ws-v2|<roomId>|<deviceId>|<ts>|<nonce>|<listening>`.

`listening=1` is the socket of a running session: the baby phone listening, a parent monitoring. Every other socket says `0`: the baby phone's pairing screen (it waits there for parents asking to join) and a parent's short "Stop it too" connection. A device with a `0` socket is `online` but not `listening`, so a pairing screen never looks like a baby phone that listens.

Rules:

- `ts` must be within ±5 min, and the nonce must not have been used in the last 10 min.
- Only approved devices connect; a waiting one gets `401 unpaired` like a stranger.
- A device has one socket per room: a newer one closes the older ones with code `4001` ("replaced"). Upgrades can arrive out of order (a phone closed one during its handshake, or gave up waiting for it and connected again, and the old upgrade still reaches the server), so the socket keeps the `ts` it was signed with, and an upgrade signed before the device's live socket is refused with `409 superseded`: it never takes over. Nor may a socket outside a session (`listening=0`: the pairing screen, a one-off stop) replace a live session socket of the same device that didn't say `leave`; it is refused the same way. The phone treats `superseded` like any refused attempt and retries with backoff; it never reads it as unpaired. A replaced socket says nothing more: no `presence`, no goodbye, and what it still sends is dropped. The others hear only what changed (for example a pairing socket replaced by the session's: `listening` became true), and, when the replaced socket was a session that said `leave`, that a new session started (`presence` with `listening: true`), so a parent that got the old session's goodbye knows the baby phone is back.
- **Liveness.** A socket counts (as `online`, and `listening`) only while it pinged within the last 45 s (or connected within it): the server reads `getWebSocketAutoResponseTimestamp`, so the pings never wake it. A phone that died or lost its network stops pinging long before TCP notices. The room sweeps silent sockets on demand—whenever it is awake anyway (a connect, a look, a relayed message at most every 5 s, or an explicit `{"t":"check"}` sent by a parent whose baby status is overdue)—plus at most one one-shot liveness alarm armed when a parent connects to an existing baby socket (so older clients that don't send `check` still discover a dead baby on startup without keeping a periodic alarm all night). A silent socket is closed with `4002` ("stale"), its device is off since its last ping, and the others get `presence`. If a socket that went silent past 45 s later closes over TCP, its `lastSeen` is clamped to its last ping time.
- Skew `401 unauthorized` (with `serverTime`); unknown room, unknown device or bad signature `401 unpaired`; then a request without `Upgrade: websocket` `400`; then a reused nonce `401`. A plain `GET` therefore tells a client whose WebSocket library hides the refused handshake whether it was unpaired, without using up the nonce. Missing or malformed parameters return `400`.
- `4003` from the server and `401 unpaired` are acted on only when the next attempt is refused too.

### `GET /v1/health`

Returns `200 { "ok": true, "version": "…", "serverTime": … }`.

### `GET /`, `GET /p`, `GET /privacy`

HTML pages (`text/html; charset=utf-8`):

- `GET /` and `GET /p`: landing page shown when a phone's camera app opens a QR pairing URL (`https://babymonitor.plainoss.app/p#bm1:…`). The pairing secret stays in the URL fragment, so browsers never send it to the server.
- `GET /privacy`: the privacy policy page, generated from `docs/baby-monitor-privacy.md`.

## WebSocket messages

Text frames hold JSON objects with a type field `t`. Frames over 64 KiB close the socket with code `1009`.

**Heartbeat.** The client sends the exact text `ping` every 15 s, on a timer, whatever else arrives (the server counts only pings as signs of life). The Durable Object auto-responds `pong` without waking (`setWebSocketAutoResponse`) and keeps the time, which is how it knows the socket is alive (see Liveness: 45 s, three pings). The client treats 25 s without hearing anything (10 s after an unanswered ping) as a lost connection; when the phone's network changes it pings at once and gives the socket up if nothing comes back within 5 s, then connects again without waiting. Otherwise it reconnects with backoff: 0.5 s, 1, 2, 4, 8, then 15 s max, with ±20 % jitter; an attempt not welcomed within 20 s is given up. A close with `4002` or `4004` is reconnected like any other loss. A close with `4001` (replaced) is too, never the end of a session: it waits at least about 2 s, longer each time in a row, so two copies of one device can't take turns forever. All these intervals use a monotonic clock, never the wall clock (which the user or the network may move); only signatures and what is shown or logged use the wall clock.

**Server → client:**

- `{"t":"welcome","you":"<deviceId>","role":"baby|parent","devices":[{"id","role","name","pairedAt","online","listening","lastSeen","stopped"}],"pending":[…],"iceServers":[RTCIceServer…],"serverTime":…}`: sent right after connect. `pairedAt`: when the device joined the room, or last paired again (server clock); `online`: the device has a live socket; `listening`: that socket is a running session's (`listening=1`). A device that isn't listening also carries `lastSeen` (ms, server clock: when its last session ended, or when it was added) and `stopped` (true when it sent `leave` on that session's socket before it ended: stopped on purpose; false when it just went away; its next session clears it at once). A pairing socket changes neither. `pending` (baby only) is as in `pending` below.
- `{"t":"pending","devices":[{"id","name","pub","proof","expiresAt"}]}`: to the baby phone only, whenever the list of devices waiting for its approval changes (a join, an approval, a denial, an expiry).
- `{"t":"presence","id":"<deviceId>","online":true|false,"listening":true|false}`: when another device's `online` or `listening` changes (it connects, closes, is found silent, or its session's socket replaces its pairing socket or the other way round), and when a session that said `leave` is replaced by a new one. A replaced socket (`4001`) or a removed device (`4003`) produces nothing else.
- `{"t":"devices","devices":[{"id","role","name","pairedAt","online","listening","lastSeen","stopped"}]}`: after a join or unpair (same fields as in `welcome`).

**Client → server only:**

- `{"t":"leave"}`: the device is stopping its session on purpose (sent right before closing). The server remembers it for `stopped` and relays nothing.
- `{"t":"check"}`: asks the room to sweep stale sockets on demand (sent by a parent only when the baby phone's `status` is overdue); governed by the relay token bucket and never relayed.

**Relayed messages (client → server → client).** Each is sealed (see "Sealed messages"): on the wire it is `{"t":"<type>","to":"<deviceId>","box":"<b64u>"}`, and everything the table lists travels inside `box`. The server forwards exactly `{"t","from","to","box"}`, with `from` set by itself; a relayed type without a string `box` is dropped, as is any other field. Every message is addressed (each parent has its own key, so there is no broadcast): the baby addresses one parent, a parent the baby. A message without `to`, for an unknown or offline device, for a device of the sender's own role or for the sender itself is dropped without an answer. Allowed `t` values (a `t` sent by the wrong role is dropped):

| `t`         | Direction    | Fields                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| ----------- | ------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `hello`     | both         | `rx` (the sender's receive nonce for this channel), optional `ack` (the receiver's, when known): opens the sealed channel, see below                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `offer`     | parent→baby  | `sdp`, `session` (random id per call)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| `answer`    | baby→parent  | `sdp`, `session`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |
| `ice`       | both         | `session`, `candidate`, `sdpMid`, `sdpMLineIndex`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |
| `hangup`    | both         | `session`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                              |
| `status`    | baby→parents | `level` (0–1), `state` (`quiet` / `stirring` / `alert`), `battery` (0–100), `charging`, `camera`, `talk`, optional `since` (ms), the night light `glowLevel` (0–1, 0 = off), `torch` and `torchLeftS` (seconds until the flashlight turns itself off), `front` (filming with the front camera), `canFlip`, `hasTorch`, optional `problem` (`microphone` / `detection`: the baby can't detect sounds, so no alerts will come; absent = fine; an unknown value reads as absent), optional `hears` (`quiet` / `crying` / `baby` / `talking` / `music` / `breathing` / `coughing` / `noise`; an unknown value reads as absent): only while a parent shows it; optional `top` (up to 3 `{"i": class index, "s": score 0–1 in steps of 0.05}`, best first): only while a parent shows the details; see below |
| `alert`     | baby→parents | `mode` (what it alerted for: `crying` / `baby` / `sound`), optional `test` (true: a test alert), `level`, `startedAt`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  |
| `alert_end` | baby→parents | `startedAt`, `endedAt`, `mode`, optional `test` (true: the end of a test alert), optional `held` (true: an alert the baby phone held back, see "Parent sound in the nursery", that ended before it went out: logged, no alarm), optional `missed` (true: the sound started and ended while this parent couldn't be reached; sent once its channel opens again: logged as such, with a notice and a chime, no alarm)                                                                                                                                                                                                                                                                                                                                                                                    |
| `cmd`       | parent→baby  | `name` (`video` / `glow` / `camera` / `talk` / `alarm` / `hears` / `screen` / `stop_session`), `on` (bool). `glow`: the night light, with `level` (0–1) and `torch`; `camera`: film with the `front` camera or not; `alarm`: the parent's alarm is ringing (`on`, repeated every 15 s while it rings) or stopped; `hears`: the parent's monitor screen shows what the baby hears (`on`) or stopped, optional `detail` (bool): also the top sounds behind it; `screen`: the parent's monitor screen is open in the foreground (`on`) or not; see below                                                                                                                                                                                                                                                  |
| `settings`  | parent→baby  | `alertMode` (`crying` / `baby` / `sound`): what the baby alerts for, see below; it stores it for its next session; an unknown value reads as `crying`, so no setting turns detection off                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |
| `bye`       | both         | (none): the session ended on purpose; no "connection lost" alarm                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                       |

The server drops any other `t` (including names such as `__proto__`) and any message from an unauthenticated socket. A phone ignores every relayed type that arrives unsealed or doesn't open.

**Sealed messages.** Every relayed message is encrypted and authenticated end to end under the pair key, so the server can neither read nor forge nor replay one:

- Keys per direction: `HKDF-SHA256(pairKey, salt = empty, info = "bm-msg-v1|b2p" or "bm-msg-v1|p2b", 64 bytes)` gives a 32-byte ChaCha20 key and a 32-byte HMAC key, baby→parent and parent→baby apart.
- `box = b64u(1 ‖ rx (16) ‖ epoch (8) ‖ counter (4, big-endian) ‖ ciphertext ‖ tag (16))`. The plaintext is the message's JSON (with its own `t`); the ciphertext is ChaCha20 (RFC 8439, block counter 1) under the nonce `epoch ‖ counter`; `tag` is the first 16 bytes of `HMAC-SHA256(macKey, "bm-box-v1" ‖ len(t) ‖ t ‖ header ‖ ciphertext)`, so the outer `t` can't be changed either.
- Freshness: a phone opens a channel to a paired peer when it connects (`welcome` lists the peer) and when the peer comes (`presence`): a parent only to a baby phone that is `listening` (its pairing screen talks to nobody), the baby phone to any `online` parent (one stopping it connects without a session). Each time, it picks a new random 16-byte receive nonce `rx` for that peer and sends it in a `hello` (whose own box has `rx` all zeros). Every other message is bound to the receiver's current `rx` for the sender, so messages recorded before the channel opened are worthless in it, whatever the server says about who is online.
- The `hello`s are a handshake: a phone believes a `hello` only if its `ack` is the phone's own current `rx` (so it was made for this channel, not recorded), and then takes its `rx` as the peer's. It answers any other `hello`, and one whose `rx` it hasn't acknowledged yet, with its own `hello` carrying `ack`. That is three messages (four when both start at once); a recorded `hello` gets an answer and changes nothing.
- Order: the sender's `epoch` is random per session and its `counter` grows with every message it seals (for any peer, across reconnects), so no nonce repeats under a key. The receiver accepts a counter only above the last one in that epoch and never returns to an epoch it left; a message that arrives late or twice is dropped.
- A box bound to the receiver's current `rx` that doesn't authenticate is reported: a parent phone shows "The baby phone's identity couldn't be verified" and never connects a call from it.
- A phone sends a peer nothing but `hello` until the peer's `hello` arrived; then it (re)sends its state (the parent its `settings` and screen/hears commands, the baby its `status` and a running alert).

**Alert detection.** The baby classifies its microphone with YAMNet (on the phone, twice a second: 0.975 s windows overlapping by half) and measures its loudness. What counts depends on `alertMode`:

- `crying` (the default): a window whose AudioSet "Baby cry, infant cry" and "Crying, sobbing" scores add up to 0.2 is a hit. An alert starts once two hits end at least 1.5 s apart within the last 2.5 s: a cry that goes on, while one stray sound (a creak, a laugh, scoring in two overlapping windows) doesn't.
- `baby`: crying as above, or the best of the baby's and a child's other sounds (Babbling, Baby laughter, Giggle, Whimper, Wail/moan, Child speech, Children shouting, Child singing, Children playing) at 0.15 in 2 of 3 windows a second apart.
- `sound`: no model. Each second's loud part (its 90th-percentile 20 ms frame) at least 15 dB above the room's usual level, in 2 of 3 seconds. The usual level is the 20th percentile of each second's floor (its 10th-percentile frame) over the last 3 minutes, never below −60 dBFS. A fan or white noise becomes the usual level within minutes; a cry, with breaths between, doesn't. Nothing counts for the first 5 s.

Its `alert_end` follows once no window has been a hit for 8 s. `state` is `alert` during an alert, `stirring` for 3 s after a hit (for `sound`, a second half as loud), else `quiet`; `level` is plain loudness for meters. If the model fails to load, or 10 s of audio go in without a result, the baby reports `problem: detection` until results come again; a microphone that can't be opened, or that delivers nothing for 10 s (its recorder died and keeps retrying), is `problem: microphone` until sound comes again.

**Alerts during a gap.** The baby keeps, per parent that monitors it (it talked to the baby this session and didn't say `bye`), what that parent couldn't be sent: an `alert` goes out when its channel opens again if the sound still goes on, and the `alert_end` of one it never got an alert for goes out with `missed` (at most 20 kept per parent). So a cry that starts and ends while either phone's connection is down still reaches the parent's night log and a notice.

**What a parent believes.** `welcome`, `presence` and `devices` are the server's word and can't be checked. A parent uses them to decide fast (below), but "Monitoring" needs the baby phone itself: a `status` it sealed (sent as soon as the channel opens) from its current session. A call's sound alone isn't enough, and a call that stays up doesn't replace statuses: the app on the baby phone may have stopped working while WebRTC goes on. A `status` also means the baby phone runs, whatever `bye` came before it (one that crossed a reconnect). Until then a baby phone the server calls listening is "Checking", with no chime and nothing counted as monitored; afterwards only what the baby phone keeps sending keeps "Monitoring", so a server that keeps announcing a baby phone that says nothing never turns green, and once monitored ends in the "connection lost" alarm like any other silence (counted from the last thing heard, whenever the server notices).

**Deciding fast where a parent stands.** A parent that starts monitoring knows within about a second what is going on, from the server's answer instead of a fixed wait: no `welcome` yet means checking (and after 10 s, or at once when the phone itself reports no network, "this phone is offline"); a `welcome` listing the baby `listening` means monitoring as soon as its first sealed `status` arrives (a round trip later); one listing it not listening (or `stopped`) means "not listening since `lastSeen`"; a baby phone whose session ended without `leave` within the last hour (after this parent paired, since `lastSeen` is otherwise when it joined) and that isn't online, or one the server called listening that then went offline without a `bye`, is "can't reach it since …" (it lost power or network, or the app ended: check it, rather than start it). No alarm in any of these, since nothing was being monitored. Once it has monitored, a `bye` from the baby means stopped on purpose (no alarm); being unpaired mid-session (`4003` / `401 unpaired`, or missing from `devices`) stops monitoring and sounds the "connection lost" alarm immediately with a notice saying why (monitoring never ends silently; if unpaired before monitoring started, there is no alarm); and any other loss is a drop: the "connection lost" alarm follows 30 s later unless the baby is back. Silence from the baby phone counts from when its next `status` was due (its last one plus 15 s, or 2 s with the monitor screen open), so a real loss alarms 30–45 s after the baby phone was last heard, while this phone's own brief network change (found within 5–20 s and reconnected at once) recovers before the alarm. A parent session that the system ended and restarted (Android) continues with the alarm armed if it had monitored; one that can't continue posts "Monitoring stopped" with a sound.

**Which parents listen.** A parent phone that monitors sends `settings` as soon as it is connected and whenever the baby comes online; the baby counts as listening only the parents that listen (`listening`, or proven by a sealed message) and have sent it something since connecting. A parent looks at a baby phone's state with `GET /v1/rooms/:roomId/devices`, which connects nothing, so looking never counts as listening (a phone paired with several baby phones has one room per baby phone, and connects only to the one it monitors).

**The monitor screen (`cmd screen`).** A parent whose monitor screen is open and in the foreground sends `cmd screen on` (`off` when it closes or the app goes to the background, `on` again after reconnecting or when the baby comes back online). While at least one parent has it open, a quiet baby sends a `status` at least every 2 s instead of every 15 s (aligned with the 15 s `ping` tick when no screen is open), and noisy/crying 500 ms level updates only stream while a parent's screen is open. The parent shows "Monitoring" only while something arrives: 5 s without a `status` turns it into "Checking connection…", and 10 s counts as a drop (without the screen open: 40 s).

**Stopping (`cmd stop_session`).** Stop on a parent ends only that phone's session: it says `bye` and closes its socket at once, and the baby keeps listening for the other parents. For 8 s the parent offers "Stop it too": it then connects again just long enough to send `cmd stop_session` (only if its `welcome` lists the baby `listening`; the offer itself only shows while the baby phone's sealed channel was open) and waits for the baby's `bye` or `presence` offline (at most 6 s; otherwise it says the baby phone isn't reachable), then says `bye` and closes. Nothing else runs on that connection: no call, alerts or alarm.

**Parent sound in the nursery.** The baby's classifier hears the room raw, so a parent's own sound playing there must not raise alerts: while a parent talks (`cmd talk`, counted only while that parent's call is connected, as only then does its voice play) or its alarm rings (`cmd alarm`), the baby holds a new alert and sends it only if the sound is still going 1.5 s after that sound stopped. A ringing alarm counts for 45 s after its last `alarm` `on`, so a lost `off` can't hold alerts for longer; a parent that leaves releases its hold at once. However the parents behave, a held alert goes out after 60 s at most, and one that ended while held is still reported (`alert_end` with `held`) for the night log. Alerts already running are not affected.

**What the baby hears (`cmd hears`, `status.hears`).** A parent whose monitor screen is open and in the foreground (and whose "Show what the nursery hears" setting is on, the default) sends `cmd hears on`; it sends `off` when the screen closes or the app goes to the background, and `on` again after reconnecting or when the baby comes back online. While at least one parent has asked, every `status` carries `hears`, and the baby sends an extra `status` when it changes, at most one a second: an unchanging room costs nothing extra. A parent that leaves (`bye`, offline) no longer counts. `hears` maps YAMNet's 521 AudioSet classes to a few categories (`noise/SoundCategories.kt` lists them): `crying` whenever the cry score reaches 0.2, else the best-scoring of `baby` (babbling, baby laughter, whimper), `talking`, `music` (singing and music), `breathing` (breathing, snoring), `coughing` (cough, sneeze, hiccup) and `noise` (everything else) from a score of 0.2, else `quiet` (silence and steady background such as a fan or white noise count as quiet). A sound stays reported for 3 s after its last window, so pauses don't flicker. These ride on `status` through the signalling server because in "alerts only" no WebRTC call (and so no data channel) is up while the parent looks at the screen; the 1 s throttle and the opt-in keep that traffic small.

**The details (`cmd hears` with `detail`, `status.top`).** Tapping the "Hears" line opens a sheet with what the classifier hears most; while it is open the parent sends `cmd hears on` with `detail: true`, and when it closes `cmd hears on` without it (the screen still shows the line). While at least one parent asks for the details, statuses also carry `top`: the latest window's best three YAMNet classes as `{"i": index, "s": score}`, best first, scores rounded to 0.05 and those that round to 0 left out, under the same rule as `hears` (sent on change, at most one a second). Indices, not names, go over the wire: both phones carry YAMNet's 521 class names (`noise/YamnetLabels.kt`, generated from the model's metadata by `tools/gen-yamnet-labels.py`), and the parent shows them in English as the model names them. `top` reaches every parent whose channel is open; one that didn't ask ignores it.

**Howling.** A parent phone in or near the nursery can feed the stream back into the baby's microphone. The parent guards against that on its own (it lowers its own playback for a while when the received sound howls), which needs nothing in the protocol.

## Media authentication

The `offer` and `answer` (with their SDPs and DTLS fingerprints) travel sealed under the pair key, so only the paired phones can make or accept a call: a compromised signalling server can't insert itself into the media. A call is refused if its answer doesn't open. This holds fully for phones paired by QR code; for a code the server once held the secret (see "Identities and secrets").

The TURN credentials in `welcome` are minted per room and shared by its phones; they only allow relaying (encrypted media) for 24 h.

## Durable Objects

**`Room`** (SQLite-backed, `idFromName(roomId)`), with tables:

- `meta(k, v)`: roomId, created, lastActive, paired (once a parent was approved), ice (cached TURN servers)
- `devices(id PK, role, pub, name, addedAt, lastSeen)`: `lastSeen` is when the device's last session ended (its last ping, for one found silent)
- `pending(id PK, pub, name, claimToken, proof, expiresAt)`: devices waiting for the baby phone's approval
- `goodbyes(id PK)`: devices whose last session ended with their own `leave` (cleared when their next session connects)
- `invites(claimToken PK, expiresAt, createdAt)`
- `nonces(nonce PK, exp)`: of every signed request and socket, for 10 minutes

Behaviour:

- Uses `ctx.acceptWebSocket(ws, [role, deviceId])`, `serializeAttachment({ id, role, listening, at, ts })` (`ts`: as the phone signed the upgrade) (plus `bye: true` once the device sent `leave` on that socket, and `closing` once the server closes it on purpose) and `setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping","pong"))`; liveness from `getWebSocketAutoResponseTimestamp`.
- One alarm: at the first waiting device's expiry (deleted, and the baby told), a day after creation for a room that never had an approved parent (deleted), and 90 days after `lastActive` (deleted), plus at most a single one-shot startup check when a parent connects to an existing baby socket. No periodic liveness alarm is re-armed for open sockets; it re-arms itself when it fires, and activity updates `lastActive` at most daily.
- No timers while idle (no sockets).

**`Codes`**: a single DO (`idFromName("codes")`) holding the code table and the global failure counter, with an alarm for expiry. Rooms call it to revoke codes of dropped or used invites. Load is tiny.

**`Limiter`**: one per network (`idFromName(hash of the /24 or /48)`), holding the per-client rate-limit counters; deleted by its alarm when the window ends.

**`iceServers`**:

- Always `{"urls":["stun:stun.cloudflare.com:3478"]}`.
- If secrets `TURN_KEY_ID` and `TURN_KEY_API_TOKEN` are set, the server also calls `POST https://rtc.live.cloudflare.com/v1/turn/keys/<id>/credentials/generate-ice-servers` with `{"ttl":86400}` and adds the returned servers that carry credentials (the STUN entry is already there).
- The Room caches the result for 12 h. If the call fails, it falls back to STUN only and retries after 1 minute (rather than on every connect).
