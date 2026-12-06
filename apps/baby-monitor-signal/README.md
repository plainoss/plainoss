# baby-monitor-signal

Cloudflare Worker that pairs the baby monitor phones and relays their signalling. It never sees audio or video, which go phone to phone, and it can't read the relayed messages either: the phones seal each one under their pair key, and the Worker passes on only `{t, from, to, box}` to the one device it is addressed to. Three SQLite-backed Durable Objects do the work:

- **`Room`** (one per `roomId`): devices, parents waiting for the baby phone's approval, invites and request nonces. It terminates the hibernatable WebSockets and relays the sealed messages between the baby and its parents, with a per-socket rate limit.
- **`Codes`** (a single instance): 6-digit pairing codes (at most 3 per room) and the global failed-claim counter.
- **`Limiter`** (one per IPv4 /24 or IPv6 /48, named by a hash): per-client rate limits for room requests, joins and failed code claims, deleted when their 10-minute window is over.

## Endpoints

| Method   | Path                                    | Purpose                                             |
| -------- | --------------------------------------- | --------------------------------------------------- |
| `GET`    | `/v1/health`                            | Liveness, version, server time                      |
| `POST`   | `/v1/rooms`                             | Open an invite, creating the room if needed (baby)  |
| `POST`   | `/v1/codes`                             | Get a 6-digit code for an invite (baby)             |
| `POST`   | `/v1/codes/claim`                       | Turn a code into the pairing payload (parent)       |
| `POST`   | `/v1/rooms/:roomId/join`                | Ask to become a parent (waits for approval)         |
| `POST`   | `/v1/rooms/:roomId/devices/:id/approve` | Admit a waiting parent (baby)                       |
| `GET`    | `/v1/rooms/:roomId/devices`             | The room's devices, or "still waiting"              |
| `DELETE` | `/v1/rooms/:roomId/devices/:deviceId`   | Unpair or deny a device (the baby deletes the room) |
| `GET`    | `/v1/rooms/:roomId/ws`                  | Signalling WebSocket                                |

The full contract (signed strings, errors, limits, message types, close codes) is in [`docs/baby-monitor-protocol.md`](../../docs/baby-monitor-protocol.md). This Worker implements it exactly. Change the doc first.

## Local development

```sh
pnpm install
pnpm --filter baby-monitor-signal dev        # wrangler dev on http://127.0.0.1:8787
pnpm --filter baby-monitor-signal test       # Vitest inside workerd (@cloudflare/vitest-plugin)
pnpm --filter baby-monitor-signal typecheck  # checks worker-configuration.d.ts is current, then tsc
```

End-to-end smoke test against a running server (health, create → invite → code → claim → join → approve, two WebSockets relaying sealed messages both ways, ping/pong, room deletion):

```sh
node scripts/smoke.mjs                        # http://127.0.0.1:8787
node scripts/smoke.mjs https://signal.example # or any deployment
```

**Android emulator.** The emulator reaches the host's loopback at `10.0.2.2`, so point a debug build at `http://10.0.2.2:8787` (WebSocket `ws://10.0.2.2:8787/v1/rooms/…/ws`). Debug builds need cleartext HTTP allowed for `10.0.2.2` in their network security config. For a **physical phone** on the same Wi-Fi, run `pnpm dev -- --ip 0.0.0.0` and use the computer's LAN address, or `adb reverse tcp:8787 tcp:8787` and `http://127.0.0.1:8787` over USB.

After changing `wrangler.jsonc`, run `pnpm --filter baby-monitor-signal types` to regenerate `worker-configuration.d.ts`.

## Secrets

TURN is optional. Without these secrets clients get Cloudflare STUN only, which is enough on most home networks but fails behind symmetric NAT / strict mobile carriers.

| Secret               | Value                           |
| -------------------- | ------------------------------- |
| `TURN_KEY_ID`        | Cloudflare Realtime TURN key id |
| `TURN_KEY_API_TOKEN` | That key's API token            |

```sh
npx wrangler secret put TURN_KEY_ID
npx wrangler secret put TURN_KEY_API_TOKEN
```

For `wrangler dev`, put them in `.dev.vars` (git-ignored). Credentials are minted with a 24 h TTL and cached per room for 12 h, so a credential handed out is always valid for at least 12 h. If the TURN API fails, the room falls back to STUN only and retries after a minute.

## Deploy

1. `npx wrangler login` (once, with the right account).
2. Set the TURN secrets if wanted (above).
3. `pnpm --filter baby-monitor-signal deploy`. Only the custom domain `babymonitor.plainoss.app` serves the Worker (`workers_dev` and preview URLs are off).
4. `node scripts/smoke.mjs https://babymonitor.plainoss.app`.

Migrations: `v1` (`new_sqlite_classes: Room, Codes`), `v2` (`new_sqlite_classes: Limiter`). Never edit or reorder applied migrations; add new tags instead. All rate limits are in code (the `Limiter` objects); nothing needs setting up in the dashboard.

## Logging and privacy

Workers Logs keep only the Worker's own event lines (`room_created`, `parent_waiting`, `code_claimed`, `turn_failed`, …): no ids, addresses, secrets, SDPs, ICE candidates or request bodies. Invocation logs (which would record every request URL, and so room ids) and traces are off in `wrangler.jsonc`. Rate-limit counters store hashes of the client's address prefix, never the address, and are deleted after their 10-minute window. The QR pairing secret never reaches the server; in the code path it holds that code's own secret for at most 10 minutes and deletes it on claim, expiry, or when the invite is trimmed or used.

Unknown rooms, unknown devices and bad signatures all get the same `401 unpaired` answer, so requests can't probe which rooms or devices exist. Every signed request carries a nonce the room remembers for 10 minutes (no replays). The TURN credential is minted per room and shared by its phones (it only grants relaying, for 24 h).

## Cost notes

- **Hibernation.** Sockets are accepted with `ctx.acceptWebSocket`, and `ping` → `pong` (every 10 s) is answered by `setWebSocketAutoResponse` without waking the object; its timestamp (`getWebSocketAutoResponseTimestamp`) is what makes a socket count as alive. An idle room with two connected phones is therefore evicted from memory and accrues no duration charges; it wakes only for real messages (offers, status every few seconds while monitoring, alerts).
- **No idle timers.** The alarms are the Room alarm (a waiting parent's expiry, a day after creation for a room that never got a parent, else 90 days after `lastActive`, and every 30 s while sockets are open to find silent ones; it re-arms itself when it fires, so activity never writes it), the Codes expiry alarm and each Limiter's cleanup. The liveness sweep costs one short wake per 30 s per room in use.
- **Storage writes** are tiny: `lastActive` is persisted at most hourly, nonces only per connect.
- **Unknown rooms cost nothing**: requests for ids that were never created don't write, so they leave no stored objects behind.
- **TURN** is the only real variable cost ($0.05/GB relayed). See `docs/baby-monitor-plan.md`.

## Disconnect detection check

`node scripts/drop-test.mjs https://babymonitor.plainoss.app` pairs two throwaway devices, kills the nursery's socket
without a close frame (SIGKILL of a child process) and reports how long the parent waits for `presence` offline.
