# Baby Monitor — Dual-Native Specification & Parity Contract

**App ID:** `app.plainoss.babymonitor` (Android debug `.debug`)  
**Platforms:** Pure Android Kotlin + Jetpack Compose M3 (`minSdk 26`) · Pure iOS Swift 6 + SwiftUI (`iOS 17+`, `#available(iOS 26, *)` Liquid Glass via `packages/ios-foundation`)  
**Signaling Server:** `apps/baby-monitor-signal` (`https://babymonitor.plainoss.app`, debug `http://10.0.2.2:8787` / `http://localhost:8787`)  
**Canonical Asset:** `specs/baby-monitor/assets/yamnet.tflite` (4,126,810 bytes, 521 AudioSet classes, 16 kHz mono 0.975 s / 15,600-sample input)

---

## 1. Purpose & Core Experience

Baby Monitor turns two phones into an end-to-end encrypted baby monitor with no accounts, no ads, and no stored audio or video.

- **Baby phone (Nursery):** stays in the nursery, runs on-device sound classification (`YAMNet`), adapts to steady room noise (`RoomLevel`), detects crying/baby sounds/loud noise (`AlertDetector`), streams live audio and on-demand video over WebRTC, plays talk-back audio, and offers a black OLED listening screen with a night light.
- **Parent phone:** tracks one or more paired baby phones (`Listening`, `Not listening`, `Can't reach`, `Checking…`, `Couldn't check`, `This phone is offline`), monitors one at a time, shows live "Hears" category and top classes, raises alerts (loud alarm or gentle chime) + connection-lost alarm (30 s) + low-battery warning, offers hold-to-talk with feedback howl protection (`HowlDetector` + `HowlGuard`), and keeps a 7-day local **Tonight** event log.
- Every launch begins on the **role choice** screen; nothing connects or starts automatically except Android restarting a killed foreground service via `resumeAfterSystemRestart`.

### 1.1 Navigation & Screen Contract

- **Always launch on role choice:** Relaunches never auto-restore directly into Parent or Nursery; paired rooms, paired parent names, active room selection, invites, settings, and APNs tokens remain persisted. The role choice screen shows the top brand header (`Baby Monitor`) above the Baby phone and Parent phone cards. When a role is already paired, a 1-tap **Resume Baby phone** (`resume_baby_phone`) or **Resume Parent phone** (`resume_parent_phone`) card appears at the top (when no interrupted-session notice is shown).
- **Streamlined first-run routing (Option B, `modeStack` parity):**
  - **Baby phone (unpaired):** `RoleChoice` → `NurserySetup` (microphone pre-permission explainer **only** if not yet granted; camera is **not** requested upfront — it is asked **just-in-time** when tapping **Check camera** or **Watch**) → **`NurseryPair`** (full-screen **"Scan this with your phone"** QR card; 6-digit code stays **hidden** until `"Show a code instead"` is tapped — never eagerly fetched on appear) → full-screen approval takeover (spaced 4-digit check `"47 21"`, Allow/Deny). Tapping **Allow** skips any separate `NurseryPaired` / `Ready / Start listening` interstitial, starts listening immediately, and opens `NurseryView` with a dismissible **Check camera** banner (`banner_check_camera` + `camera_check`).
  - **Parent phone (unpaired):** `RoleChoice` → **`ParentScan`** (full-screen live QR scanner default with corner overlay, retry + Open Settings on deny, `"Type the code instead"`) → `ParentCode` (6 digit boxes, auto-submit on 6th digit) → **`WaitingForApproval`** (spaced 4-digit check `"47 21"`, Cancel). Approval skips any separate `ParentPaired` interstitial and opens `ParentHome` / `ParentView` immediately with a dismissible **Rename** banner (`banner_rename_baby` + `set_rename`).
  - Unpairing the last phone routes back to `NurserySetup` (Baby) or `ParentScan` (Parent). In-session `"Add another phone"` reuses the same pairing content inside a modal sheet.
- **Terminology contract (one verb per concept):**
  - **Paired** — saved cryptographic trust between phones (e.g., `paired_title`, `paired_nursery_body`, `approve_title`: `"%1$s wants to pair"`).
  - **Connected** — live signaling/media link between phones (e.g., `nursery_no_parent`: `"No parent connected"`, `ntf_listened_by`: `"Connected to %1$s"`, `nursery_no_parent_hint`: `"Open Baby Monitor on your parent phone and tap Connect."`, `listened_by`: `"Connected to"`, `home_listen_to`: `"Connect to %1$s"`).
  - **Listening** — nursery microphone & on-device sound detection active (`nursery_listening`, `bp_not_listening`).
  - **Alerts on / Paused** — parent alert state (`mode_alerts`, `alert_snooze`, `ntf_paused_until`).
- **Deferred notification permission (Parent):** Neither platform prompts for notification permission immediately on tapping `Parent phone` when unpaired. Permission is requested only once a paired room exists and the user enters `ParentHome` / `ParentView` with `!notificationPrompted`.
- **Explicit Start gate & post-stop offer (Parent):** Choosing `Parent phone` does not silently open a signaling WebSocket. When a paired room exists, Parent presents an explicit **Connect** / **Start** action before monitoring connects. Stopping monitoring shows a timed `StopOffer` banner allowing the user to stop the baby phone remotely.
- **Full-screen `AlertOverlay` & Snooze vs Acknowledge:** Active alerts take over `ParentView` with an opaque red-gradient overlay, live `"for %s"` timer, `Watch`/`Talk`/`Light` tiles, **I'm going** (`acknowledgeAlert`, silences alert and logs `alertEnd`), **Pause alerts 5 min** (`snoozeAlerts(minutes: 5)`, suppresses alerts for 5 min with cancellable timer), and **Stop monitoring**.
- **Nursery controls & state cards:** Both Nursery and Parent open a modal **`LightSheet`** (Off / Soft / Bright / hold-to-activate Flashlight + brightness slider) rather than a bare boolean toggle. `CameraCheckView` provides a live preview (flip, torch, 2-min auto-close, simulator fallback) with just-in-time camera permission from `NurseryHome`, `NurseryView`, and the post-pair banner. Stopping listening on Nursery uses a clear **`Stop listening`** button (`stop_listening`, `>= 48pt`/`48dp` stop-tinted capsule) that opens a confirmation dialog (`stop_confirm_title`: `"Stop monitoring?"`, `stop_confirm_text`: `"The parent phones will no longer hear the nursery."`, `stop_confirm_no`: `"Keep listening"`, destructive `stop_confirm_yes`: `"Stop"`) on both platforms instead of a hidden hold-to-stop gesture. On iOS, when not listening, a matching amber primary **`Start listening`** capsule button is shown at the bottom. `ParentView` surfaces `ParentStateCard` states (`unpaired`, `ready`, `offline`, `checking`, `notListening`, `unreachable`).
- **Role-aware Settings & multi-baby switching:** Parent `babyPhonesSection` rows open `BabyPhoneSheet` to switch between paired rooms. `SettingsView` is reachable from both Parent and Nursery headers and shows role-specific sections (Parent: `Alert me for`, `Alerts` incl. alert style/test, `Video` auto-off, `Display` night colours + show hears, `Baby phones` with rename/unpair; Baby: `Parent phones` with unpair/unpair all; Both: `About` privacy/safety).
- **`night_colours` theme vs nursery glow light vs OLED dim:** `night_colours` / `set_night_mode` controls the Parent monitor night color theme (`Moonlight` vs true-black red-shifted `Horizon`, `auto` / `on` / `off` + Moon override button). `light_title` / `act_glow` controls the Nursery glow light (`nightLightOn`, level, torch). OLED screen dimming on Nursery uses the canonical `dim_screen` key (`"Dim screen"`).
- **APNs delegate timing & tap routing:** `UNUserNotificationCenter.current().delegate` is installed during app launch (`didFinishLaunchingWithOptions`), not lazily on permission request. Tapping a time-sensitive alert notification routes to Parent view and starts monitoring if a paired room is present.

---

## 2. Pairing, Cryptography & Sealed Messaging

Golden vectors: `specs/baby-monitor/vectors/crypto_pairing.json`

### 2.1 Primitives

- **Encoding:** base64url without padding (`b64u`).
- **Device identity key:** ECDSA P-256 (`secp256r1`). Public key is 65-byte uncompressed point (`0x04 || x || y`) encoded as `b64u`. Signatures are 64-byte IEEE P1363 `r || s` encoded as `b64u`.
  - Android: Android Keystore (DER converted to P1363).
  - iOS: Secure Enclave (Keychain software P-256 key on simulator; `rawRepresentation` is already P1363).
- **Symmetric cipher (`ChaCha20`):** RFC 8439, 32-byte key, 12-byte nonce (`epoch[8] || counter[4]`), default initial block counter `1`.
- **MAC / KDF:** HMAC-SHA256, HKDF-SHA256, SHA-256.

### 2.2 Invite & Key Derivation

- `roomId`: 16 random bytes (`b64u`).
- `secret`: 32 random bytes (`b64u`).
- QR payload: `bm1:<roomId>.<secret>`. Link form: `https://babymonitor.plainoss.app/p#bm1:<roomId>.<secret>`.
- `claimToken = b64u(SHA-256("bm-claim-v1" || secret))`
- `pairKey = HKDF-SHA256(ikm = secret, salt = b64u_decode(roomId), info = "bm-pair-v1", length = 32)`
- `joinProof = b64u(HMAC-SHA256(pairKey, "bm-join-proof-v1|<roomId>|<deviceId>|<pub>"))`
- `checkNumber = String(format: "%04u", uint32_be(SHA-256("bm-check-v1|<proof>")[0..3]) % 10_000)`
- 6-digit code normalization: digits only, truncated to 6; formatted as `XXX XXX`.

### 2.3 Canonical Signed Request Strings

Each HTTP/WebSocket request signed by the device key carries `ts` (Unix ms) and a 16-byte `nonce` (`b64u`):

- `create`: `bm-create-v1|<roomId>|<deviceId>|<ts>|<nonce>|<claimToken>`
- `code`: `bm-code-v1|<roomId>|<deviceId>|<ts>|<nonce>|<secret>`
- `join`: `bm-join-v1|<roomId>|<deviceId>|<ts>|<nonce>|<claimToken>|<proof>`
- `approve`: `bm-approve-v1|<roomId>|<deviceId>|<ts>|<nonce>|<targetId>|<targetPub>`
- `delete`: `bm-delete-v1|<roomId>|<signerId>|<ts>|<nonce>|<targetId>`
- `devices`: `bm-devices-v1|<roomId>|<deviceId>|<ts>|<nonce>`
- `ws`: `bm-ws-v2|<roomId>|<deviceId>|<ts>|<nonce>|<0|1>` (`1` when actively listening/monitoring)
- `push` (APNs token sync): `bm-push-v1|<roomId>|<deviceId>|<ts>|<nonce>|<tokenHashOrEmpty>` where `tokenHashOrEmpty` is `b64u(SHA-256(utf8(token.toLowerCase())))` for register or empty string for delete.

### 2.4 Sealed Relay Box (`Box`)

- Directional keys: `HKDF-SHA256(ikm = pairKey, salt = empty, info = "bm-msg-v1|<b2p|p2b>", length = 64)`: `enc = k[0..31]`, `mac = k[32..63]`.
- Wire layout (before `b64u`): `version(1 = 0x01) || rx(16) || epoch(8) || counter(4, BE) || ciphertext || tag(16)`.
- `rx` is the receiver's current connection nonce (16 zero bytes in `hello`).
- `tag = HMAC-SHA256(mac, "bm-box-v1" || uint8(len(t)) || utf8(t) || header || ciphertext)[0..15]`.
- Verification uses constant-time comparison before decrypting.

---

## 3. Signaling Protocol & APNs Interop

Golden vectors: `specs/baby-monitor/vectors/protocol_messages.json`

### 3.1 HTTP Endpoints (`apps/baby-monitor-signal`)

- `POST /v1/rooms` — create room / open invite (`CreateRoomRequest`).
- `POST /v1/codes` — register 6-digit code for an open invite.
- `POST /v1/codes/claim` — resolve 6-digit code to invite metadata.
- `POST /v1/rooms/:roomId/join` — parent join request with `joinProof`.
- `POST /v1/rooms/:roomId/devices/:targetId/approve` — nursery approves waiting parent.
- `DELETE /v1/rooms/:roomId/devices/:targetId` — revoke pairing.
- `GET /v1/health` — server health and current `serverTime`.
- `GET /v1/rooms/:roomId/devices` — list devices, presence, and pending status (signed probe used by parent baby-phone list and approval polling).
- `POST /v1/rooms/:roomId/push-token` — register APNs push token for an approved parent device (`{ deviceId, token, sandbox, ts, nonce, sig }`).
- `DELETE /v1/rooms/:roomId/push-token` — unregister APNs push token (`{ deviceId, ts, nonce, sig }`).
- `GET /v1/rooms/:roomId/ws` — authenticated WebSocket upgrade.

### 3.2 Relayed Message Types

All relayed messages carry `box` sealed under the pair key; server inspects only `t`, `to`, `from`.

- `hello` (`baby`, `parent`)
- `offer` (`parent` → `baby`)
- `answer` (`baby` → `parent`)
- `ice` (`baby`, `parent`)
- `hangup` (`baby`, `parent`)
- `status` (`baby` → `parent`)
- `alert` (`baby` → `parent`) — **never rate-limited**
- `alert_end` (`baby` → `parent`) — **never rate-limited**
- `cmd` (`parent` → `baby`)
- `settings` (`parent` → `baby`)
- `bye` (`baby`, `parent`) — **never rate-limited**

Android `Messages.kt` wire enum strings (all lowercase):

- `Role`: `"baby"`, `"parent"`
- `SessionState`: `"quiet"`, `"stirring"`, `"alert"`
- `AlertMode`: `"crying"`, `"baby"`, `"sound"` (`protocol_messages.json` currently lists `"any"` instead of `"sound"`)
- `Heard`: `"quiet"`, `"crying"`, `"baby"`, `"talking"`, `"music"`, `"breathing"`, `"coughing"`, `"noise"`
- `NurseryProblem`: `"microphone"`, `"detection"`

> **Vector delta note (`protocol_messages.json`):** `samples.statusPayload` uses `heard`/`nightLight`/`alertMode`/`ts` while Android `Status` uses `hears`/`glowLevel`/`torch`/`since`. `samples.alertPayload` uses `id`/`kind`/`ts` while Android `Alert` requires `startedAt` (`mode`, `test`, `level`, `startedAt`). `samples.pushTokenRequest` is iOS APNs-only.

### 3.3 APNs Push Fallback (iOS Parent)

- Worker secrets (optional; disabled cleanly when unset): `APNS_KEY_ID`, `APNS_TEAM_ID`, `APNS_PRIVATE_KEY` (PKCS#8 EC P-256 PEM), `APNS_BUNDLE_ID`, `APNS_USE_SANDBOX`.
- When a `baby` relays an `alert` message to an approved `parent` device that has a registered APNs token **and** no live WebSocket (or `send` fails), the Worker dispatches an ES256-authenticated HTTP POST to `https://api.sandbox.push.apple.com/3/device/<token>` (if `sandbox`) or `https://api.push.apple.com/3/device/<token>`.
- Payload contains no nursery audio, video, or room secrets:
  `{ "aps": { "alert": { "title": "Baby Monitor", "body": "Sound detected in the nursery." }, "sound": "default", "interruption-level": "time-sensitive", "thread-id": "baby-monitor-alert" }, "type": "alert" }`
- Headers: `apns-push-type: alert`, `apns-priority: 10`, `apns-topic: <APNS_BUNDLE_ID>`.
- On APNs `410` or `400` with `reason == "BadDeviceToken"` / `"Unregistered"`, the Worker deletes the stored token.

---

## 4. Noise Detection, Room Level & Howl Guard

Golden vectors: `specs/baby-monitor/vectors/alert_detector.json`, `specs/baby-monitor/vectors/howl_detector.json`, `specs/baby-monitor/vectors/sound_categories.json`

### 4.1 YAMNet Classification & Sound Categories

- Input: 16 kHz mono PCM, 15,600-sample (0.975 s) window, 8,000-sample (0.5 s) hop.
- Output: 521 AudioSet independent sigmoid scores (`SoundCategories.CLASSES = 521`).
- `cry = max(score[19], score[20])` (`Crying, sobbing` / `Baby cry, infant cry`).
- `baby = max(score[i] for i in [4, 14, 15, 21, 22, 1, 10, 29, 66])`.
- Category precedence (`PRESENT = 0.2`): `"crying"` (`CRYING`) first if `cry >= 0.2`, else highest of `"baby"` (`BABY`), `"talking"` (`TALKING`), `"music"` (`MUSIC`), `"breathing"` (`BREATHING`), `"coughing"` (`COUGHING`), `"noise"` (`NOISE`) (excluding `BACKGROUND`) reaching `0.2`, else `"quiet"` (`QUIET`).
- Displayed top classes: rounded to steps of `0.05`, dropping `0.0`, keeping top `HeardSound.TOP`.
- `HeardTracker`: holds non-quiet category for `3,000 ms`; top list is never held.

### 4.2 RoomLevel

- 50 frames/s (20 ms each). Per second: `loud = sorted[45]` (90th percentile), `floor = sorted[5]` (10th percentile).
- `usualDb = max(sortedFloors[(floorCount - 1) * 0.2], -60.0)` over last `180` seconds.
- First `5` seconds are warm-up (no deltas emitted). Each subsequent second emits `loud - previousUsualDb` into a 16-entry ring.

### 4.3 AlertDetector

- `WINDOW_MS = 500`, `CRY_THRESHOLD = 0.2`, `CRY_SPREAD_MS = 1500`, `CRY_WITHIN_MS = 2500`, `BABY_THRESHOLD = 0.15`, `LOUDER_DB = 15.0`, `NEED = 2`, `OF = 3`, `QUIET_TO_END_MS = 8000`, `STIR_MS = 3000`.
- `"crying"` (`CRYING`): two cry hits within `2,500 ms` separated by at least `1,500 ms`.
- `"baby"` (`BABY_SOUNDS`): `"crying"` rule OR `>= 2` baby hits among windows at `now`, `now - 1000`, `now - 2000` (each within `< 250 ms`).
- `"sound"` (`ANY_SOUND`): `>= 2` of the last `3` emitted seconds `>= 15.0 dB` above usual level.
- End alert when no hit for `>= 8,000 ms`; clears recent buffers.

### 4.4 HowlDetector & HowlGuard

- `HowlDetector`: 16 kHz mono, 1024-pt Hann FFT, 160-sample hop (10 ms), 200 Hz–7 kHz, tracks top 5 peaks.
  - `PNPR_DB = 15`, `HARMONIC_DB = 12`, `MAX_MISSES = 8`, `SETTLE_MS = 70`, `MIN_HELD_MS = 800`, `RISE_WINDOW_MS = 2000`, `RISE_DB = 6`, `RISE_PNPR_DB = 22`, `STEADY_MS = 1000`, `STEADY_PNPR_DB = 30`, `REPEAT_MS = 1000`.
- `HowlGuard`: `FIRST_CUT_DB = 12`, `STEP_DB = 6`, `MAX_CUT_DB = 30`, `CAPPED_GAIN = 1.0`, `GRACE_MS = 2000`, `HOLD_MS = 30000`, `RAMP_MS = 10000`, `RECUR_MS = 120000`.

---

## 5. Localization

- Canonical source: `apps/baby-monitor-mobile/i18n/*.json` (21 locales matching Android + iOS).
- Compiled deterministically by `python3 tools/i18n/generate_strings.py --app baby-monitor`.
- Outputs:
  - Android `androidApp/src/main/res/values*/strings.xml`
  - iOS `iosApp/BabyMonitor/Localizable.xcstrings` and `InfoPlist.xcstrings`
  - Never edit generated files by hand.

---

## 6. Intentional Platform Asymmetries

| Concern              | Android                                                            | iOS                                                                                                                          |
| -------------------- | ------------------------------------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------- |
| Background execution | Foreground Service (`MonitorService`) + `resumeAfterSystemRestart` | `audio` background mode + silent keep-alive + APNs `time-sensitive` push fallback                                            |
| Device signing key   | Android Keystore (DER → P1363)                                     | Secure Enclave (software P-256 on simulator)                                                                                 |
| WebRTC               | `io.github.webrtc-sdk:android` (M144)                              | `LiveKitWebRTC` XCFramework (144.7559.15)                                                                                    |
| YAMNet runtime       | LiteRT (`litert`)                                                  | `TensorFlowLiteC.xcframework` 2.17.0 (same `yamnet.tflite`)                                                                  |
| QR scanning          | CameraX + ZXing                                                    | AVFoundation `AVCaptureMetadataOutput`                                                                                       |
| Camera in background | Supported by foreground service where OS permits                   | Disallowed by iOS; camera runs only while foreground & watched                                                               |
| Navigation chrome    | Jetpack Compose Material 3                                         | SwiftUI + `#available(iOS 26, *)` Liquid Glass via `packages/ios-foundation`; native `.sheet`, `Form`, and `NavigationStack` |
| Code entry           | Custom keypad UI                                                   | Native `.numberPad` keyboard + Submit button                                                                                 |
| Reliability settings | Battery-optimization and full-screen-intent rows                   | Omitted (not applicable on iOS); iOS Settings exposes `low_battery_title` and `lost_title` alert toggles directly            |

### 6.1 Known iOS Backlog

- **None currently tracked.** `Box`/`PeerLink` (3-step `hello`/`rx`/`ack` handshake), `NurseryMic`/`YAMNet`/`AlertDetector`, `WebRtcMedia`/`RtcPeer` (live audio, on-demand video, and talk-back), and the canonical `dim_screen` / `stop_listening` / `stop_confirm_*` i18n keys are now wired in `AppModel` and `NurseryView`.
