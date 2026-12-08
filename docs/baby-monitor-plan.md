# Baby Monitor: plan

> **Historical note:** Sections 1–8 below preserve the original design proposal as written before implementation. See [baby-monitor-protocol.md](baby-monitor-protocol.md), [baby-monitor-privacy.md](baby-monitor-privacy.md), and [baby-monitor-release.md](baby-monitor-release.md) for the live contract and current implementation.

Status: built, December 2026. Android and iOS share one Compose Multiplatform UI (`apps/baby-monitor-mobile/ui`); the signalling Worker runs at `https://babymonitor.plainoss.app`. Changes from the original proposal:

- **iOS ships alongside Android** instead of later, sharing `:shared` and `:ui` via `BabyMonitorKit` (LiveKit `LiveKitWebRTC`, TensorFlow Lite C YAMNet, `AVAudioEngine`, `UserDefaults` + Keychain, and background `audio` keep-alive).
- **Video on demand** (with full-screen, pinch-to-zoom/pan, 10-minute auto-stop or pin, camera flip, and remote flashlight/night-light glow) is in the release.
- The domain is `babymonitor.plainoss.app`, because a two-level subdomain isn't covered by Cloudflare's free certificate.
- The TURN relay is optional (`TURN_KEY_ID` / `TURN_KEY_API_TOKEN` Worker secrets, 24 h TTL cached 12 h per room, 1-minute failure retry backoff).
- Alerts come from an on-device sound classifier (YAMNet) that recognises crying and baby/child sounds, plus an adaptive room-level detector (`AlertDetector` + `RoomLevel`). Parents pick what alerts (`CRYING`, `BABY_SOUNDS`, or `ANY_SOUND`), each with a fixed, tested threshold ([alert bench](../apps/baby-monitor-mobile/docs/noise-bench.md)).
- WebRTC uses `io.github.webrtc-sdk:android` (M144) on Android and `LiveKitWebRTC` (M144) on iOS behind `MediaPlatform`/`Peer`, rather than `webrtc-kmp`.
- Shared engines are `NurseryEngine`, `ParentEngine`, and `AppController` (rather than `BabyUnitMachine`/`ParentUnitMachine`); parent launch opens on the role/start screen with a single Start-screen picker (`BabyPhones`) rather than waiting inside a session.
- Parent plays through the loudspeaker by default (headset/Bluetooth takes over automatically), with a monotonic-clock howl guard (`HowlGuard`) and a 20 s alarm volume ramp (`0.25 -> 1.0`).

Build, test and release steps: [baby-monitor-release.md](baby-monitor-release.md). Privacy policy: [baby-monitor-privacy.md](baby-monitor-privacy.md).

---

_Original proposal below (kept for historical context):_

Proposal as written: Interactive concept: https://claude.ai/artifact/Fu1FZNTbhDYzBTR4JFvntq (three visual directions, two-phone prototype, research, signalling diagram).

Two phones become a baby monitor. An old phone stays in the nursery and listens. The parent's phone gets alerts, live sound, talk-back and a night light. The phones pair once with a QR code or a 6-digit code, then find each other every night, on the same Wi-Fi or across networks. Free, no account, no ads, nothing recorded.

_Original target (superseded — see summary above; iOS shipped in v1.0):_ Android first (Kotlin Multiplatform, Compose Material 3); iOS target later. Signalling runs on a Cloudflare Worker with a Durable Object that uses the WebSocket Hibernation API. Audio and video go phone to phone over WebRTC.

## 1. What users want (research summary)

Sources: App Store reviews, Play review mirrors (AppGoblin, Grand Screen), Mumsnet, the Arlo and Nanit forums, Trustpilot, and 2024–2026 roundups. Reddit couldn't be fetched automatically, so check r/NewParents and r/beyondthebump by hand.

**The gap.** No mainstream app is free, ad-free, account-free and has good alerts. The most-loved apps (Baby Monitor 3G at 4.7 on iOS, Cloud Baby Monitor at 4.8 with 18K ratings) are one-time purchases that need no account. Subscription and ad apps (Saby with 3M+ installs, Annie, Nancy) collect "scam" reviews about trials and per-device billing. The open-source Nanna (F-Droid) has no noise alerts.

**What users praise most, in order:** staying connected (with Wi-Fi/cellular handoff); no subscription; tunable noise alerts with a duration filter; history or replay; an alarm when the connection drops; working in the background and when locked; setup simple enough for grandparents; several caregivers; a dark nursery screen, talk-back and white noise; working when travelling.

**What makes users leave, in order:** silent disconnects; paywalls and trial traps; the OS killing the app (Samsung, Xiaomi and Huawei battery managers, iOS audio sessions); battery drain; screen glow in the nursery; missed alerts and false alarms; lag; pairing that breaks overnight; ads; accounts and cloud-privacy fears.

**Micro-moments that shape the design:**

- **Setup.** Done once, in daylight, often with a grandparent. Users want to test it before the first night.
- **Nightly start.** In the dark, one hand free, the phone on a charger. Start with one tap and the screen goes black.
- **Night alert.** You are half asleep and your partner is sleeping. You need to hear the room instantly and maybe talk to your baby.
- **Morning.** You want to know how the night went.

## 2. Product principles

1. **Connection is a first-class state.** It is visible on every parent screen in one vocabulary (Listening / Monitoring / Checking… / Not monitoring / Not listening · since / Can't reach · since / This phone is offline), decided from the server's answer within about a second, green only while something arrives from the baby phone. It reconnects automatically and sounds a loud alarm after 30 s offline. The alarm is on by default and cannot be silently disabled.
2. **Pair once, two taps after, never none.** Every launch opens on the choice (baby phone or parent phone), so a phone never connects or starts by itself and is easy to switch; each keeps its long-lived pair keys, and the parent's start screen preselects the baby phone to Start. A session that ended without a Stop (the system ended the app) is said on the choice screen ("Monitoring stopped unexpectedly at 03:12 · Start again"); only Android's own restart of a session's service moments after it ended continues the session by itself. A baby phone owns one room; a parent phone keeps one pairing per baby phone it listens to, so roles can swap (a partner's phone becomes the baby phone on holiday) without pairing again.
3. **Silence until it matters.** The default mode is "Alerts only". Nothing streams until the baby unit detects noise, then live sound opens on the parent.
4. **Say what wakes you, not a threshold.** Settings › Alerts › "Alert me for" is a choice list, each option saying in a line what alerts: Crying (the default: other noises, even babbling, don't), Baby sounds (crying, whimpering, babbling, laughing, calling out) or Any sound (clearly louder than the room's usual level, which learns fans and white noise). Each has a fixed threshold tested on recorded sounds, plus a 2-of-3-seconds filter. The monitor names the mode ("Alerts: Crying") and stays calm.
5. **Dark by design.** The nursery screen is black and wakes on tap; stopping needs a long press. The parent UI uses large targets and is readable at 3 a.m.
6. **Private by construction.** There are no accounts and no recordings. Media is encrypted end to end and the server only brokers the handshake. Only the night's event times stay on the parent phone, for 7 days.
7. **Not a medical device.** No breathing or SIDS claims. Show safety tips: keep the phone and cable out of reach, at least 1 m from the cot, and test before relying on it.

## 3. Scope

**MVP (Android)**

- Mode choice (baby phone / parent phone, swappable), several baby phones per parent phone, QR pairing plus a 6-digit code, naming the baby, a test alert during setup
- Baby unit: microphone foreground service, black screen, local noise detection, battery and charging reporting
- Parent unit: live level, "Alerts only" or "Hear everything", alert screen, connection-lost alarm, nursery battery and low-battery alert
- **Video on demand**: a Watch control on the monitor and on the alert screen, with full screen, low-light boost and a camera-on notice on the baby phone. The camera auto-stops after 10 minutes unless pinned. See §5 Video.
- Push-to-talk, night-light glow
- Tonight's event list on the monitor (on device, 7 days)
- Two or more parent phones per room
- 20 languages, matching the other PlainOSS apps

**v1.1**

- Picture-in-picture on the parent phone; pinch-to-zoom and pan
- Partner-friendly "vibrate only" alerts
- "Who's on duty" handoff
- Wear OS alerts

**Later**

- iOS app
- LAN-only fallback (NSD/mDNS) for when the internet is down
- UnifiedPush; optional FCM flavour

**Never**

- Accounts, cloud recording, ads, subscriptions, analytics SDKs, AI sleep scores

## 4. UX flow

```
Every launch → mode screen "Which phone is this?" (the start screens' back arrow returns here;
               "Monitoring stopped unexpectedly at 03:12 · Start again" after a session that ended without Stop)
  ├─ Baby phone   → its own room: QR (a 6-digit code only on "Show a code instead") ─┐
  └─ Parent phone → camera scanner / type code → "Waiting for approval on the baby phone…"
                    Baby phone: "<name> wants to listen · Allow / Deny" ────────────────┴→ Paired ✓ (name, test alert)
Baby phone while listening: the same Allow / Deny prompt on the dark screen, plus a notification
Baby phone:  Start listening → black screen, "Listened to by <parent phones connected now>"
Parent phone: "Which baby phone?" (each paired baby phone: Listening · Not listening since 22:14 · Can't reach · Checking…)
  ├─ one listening         → preselected; Start (never automatic: "Listening" means a running session,
  │                           not a pairing screen, and a phone silent for 30 s is off)
  ├─ two or more listening → nothing picked; "Listen on <name>" says the other won't alert
  └─ none listening        → no Start: "Waiting for <name>" (asked every 5 s; Start appears once it listens)
Monitor ── strip "Monitoring · <phone> · alerts: crying" (amber "Checking connection…" after 5 s without data)
        ── "Switch ›" → another baby phone, no Stop in between
        ── noise ≥ line for 1.5 s ──→ Alert (Listen · Talk · Glow · I'm going · Pause 5 min)
        ── no sound: one state screen each (checking / off / stopped / this phone offline / lost · alarm in 30 s / can't reach)
        ── Stop ──→ under the baby phone: "Stop it too" / "Undo"
Next night: app opens on the choice → Parent phone → Start
```

Onboarding also includes a permissions and reliability check: microphone and notifications, a battery-optimisation exemption with a per-OEM guide (dontkillmyapp.com), and "Plug in the baby phone".

### Visual directions (pick one; all are prototyped)

|                | Moonlight (A)                            | Daybreak (B)                   | Horizon (C)                      |
| -------------- | ---------------------------------------- | ------------------------------ | -------------------------------- |
| Feel           | Calm, a little magical                   | Friendly Material 3 Expressive | Minimal, night-vision safe       |
| Palette        | Indigo with warm amber                   | Mist blue and coral, auto dark | True black with red-shifted text |
| Sound drawn as | Breathing rings with a dashed alert ring | Bars with a dashed alert line  | One rippling line                |
| Best for       | Brand identity                           | Grandparents and sitters       | Bedside at 3 a.m., OLED battery  |

Decided (2026-12-02): **Moonlight as the default identity, with Horizon as the automatic night mode on the parent phone** (between sunset and sunrise, or with the ambient light sensor). Daybreak's rounded components and copy tone become the daytime theme. All three share the same layout, so this is theming, not three apps.

## 5. Architecture

```
apps/baby-monitor-mobile/            KMP (android + jvm for tests; iOS later)
  shared/commonMain/
    protocol/  sealed messages (kotlinx-serialization), versioned
    pairing/   QR payload, code format, HKDF pair key, signed joins, PairStore interface
    signal/    SignalChannel interface + Ktor WebSocket client, backoff, heartbeat
    session/   BabyUnitMachine, ParentUnitMachine
               (Idle→Connecting→PeerWaiting→Negotiating→Live/AlertOnly→Reconnecting)
    media/     MediaSession interface (offer/answer/ICE, toggle video, stats)
    noise/     NoiseDetector (RMS dBFS, adaptive floor, hysteresis, duration), AlertPolicy
    night/     NightLog (night events, kept 7 days)
  shared/commonTest/  synthetic-PCM detector tests, state machines, protocol round trips
  shared/androidMain/ WebRTC impl, AudioRecord source, Keystore-backed PairStore
  androidApp/
    service/   BabyMonitorService (FGS microphone[,camera]), ParentMonitorService (FGS mediaPlayback / connectedDevice)
    ui/        onboarding, pair (QR show + scan), baby, parent, alert, theme/
    notify/    channels: monitoring (low), alerts (high, alarm audio)
apps/baby-monitor-signal/            Cloudflare Worker + Durable Objects (TypeScript, Vitest)
```

### Signalling: Worker + Durable Objects with WebSocket Hibernation

- **`Room` DO**, keyed by `idFromName(roomId)` with a 128-bit random room id, SQLite-backed.
  - `ctx.acceptWebSocket(server, [role, deviceId])` with `serializeAttachment({id, role, listening, at})`: only a running session's socket (`listening=1`, signed) counts as listening; a pairing screen's doesn't.
  - Handlers: `webSocketMessage`, `webSocketClose` and `webSocketError`.
  - `setWebSocketAutoResponse("ping" → "pong")` so heartbeats (every 10 s) never wake the object; `getWebSocketAutoResponseTimestamp` tells which sockets are alive (pinged within 30 s). Silent ones are closed (4002) and announced when the room is awake anyway and by the alarm every 30 s while sockets are open. A hibernated DO accrues no duration charges, so an idle night costs almost nothing.
  - No `setTimeout` while idle, because it prevents hibernation. One alarm per room: expire parents waiting for approval, delete a room that never got a parent after a day, delete rooms unused for 90 days, and the 30 s liveness sweep while sockets are open.
  - A new socket with the same device id evicts the old one. The DO relays each sealed message only to the device it is addressed to (of the other role), caps frames at 64 KB and rate-limits each socket.
- **`Codes` DO**: a 6-digit code maps to `{roomId, secret}` of its own invite. It has a 10-minute TTL, is single-use, at most 3 per room, and goes with its invite. **`Limiter` DOs** (per /24 or /48) rate-limit room requests, joins and failed claims per address or /64, in code (no dashboard setup).
- **Pairing** (details in the protocol doc)
  1. The baby phone opens an invite for a fresh secret and shows it as a QR code `bm1:<roomId>.<secret>`; the secret never leaves the phones. A 6-digit code, for an invite with its own secret, is made only when asked for (the server then knows that secret).
  2. The parent scans it or redeems the code and joins with its ECDSA P-256 public key and a proof of the pair key. It now waits.
  3. The baby phone checks the proof (which invite, QR or code) and asks "<name> wants to listen · Allow / Deny", with a four-digit check number the waiting phone shows too. Only Allow (signed by the baby's key) admits the phone; a denied or expired one is deleted.
- **Nightly rejoin**: `GET /v1/rooms/<id>/ws?device&ts&nonce&sig`, with at most ±5 min clock skew and a nonce cache in SQLite. Every signed HTTP request carries a nonce too; unknown rooms, devices and signatures all answer the same `401 unpaired`.
- **Untrusted server**: every relayed message (offer/answer with the DTLS fingerprints, status, alerts, commands, bye) is sealed end to end under the pair key (ChaCha20 + HMAC-SHA256, bound to a nonce the receiver picks whenever the channel opens, with counters), so a compromised Worker can't read, forge or replay them, or man-in-the-middle the media.
- **TURN**: the Worker mints short-lived Cloudflare Realtime TURN credentials (`POST rtc.live.cloudflare.com/v1/turn/keys/<id>/credentials/generate-ice-servers`, TTL 12 h) and returns them in `welcome`. Relayed traffic costs $0.05/GB. An audio night is about 144 MB (≈ $0.007); a video night is about 2.25 GB (≈ \$0.11), so video stays on demand.
- **Alternative rejected**: relaying Opus through the DO keeps it awake all night (≈ 4,600 GB-s per pair-night). It also adds head-of-line blocking and isn't end-to-end encrypted.

### Media

- **WebRTC.** Use `com.cloudflare.realtimekit:webrtc-kmp` 0.126.3, the maintained fork of shepeliev/webrtc-kmp with iOS artifacts, behind the `MediaSession` seam. If the fork stalls, swap in LiveKit's `io.github.webrtc-sdk:android-prefixed`.
- **Size.** It adds about 5–6 MB to the arm64 download. Ship arm64-v8a and armeabi-v7a only, with R8.
- **Video on demand** (MVP). The camera runs only while a parent watches.
  - **Pre-negotiated video track.** The first offer always includes a video transceiver with no frames, besides audio. "Watch" sends `mode{video}`; the baby unit opens the camera and calls `sender.replaceTrack(cameraTrack)`. Stopping swaps the track back to `null` and closes the camera. There is no SDP renegotiation, so video appears in about a second. If the parent opens Watch while in "Alerts only", the call starts with both tracks at once.
  - **Capture.** Camera2 or CameraX bound to the foreground service's lifecycle (`LifecycleService`), not the activity, so it works with the nursery screen off. The baby unit adds the `camera` FGS type only while video runs: call `startForeground` again with `microphone|camera`. That requires the `camera` type to be declared in the manifest and while-in-use camera permission granted during onboarding.
  - **Encoding.** VP8, with hardware H.264 where supported. Start at 640×480 at 15 fps and about 400–600 kbps, and let WebRTC adapt (`degradationPreference = MAINTAIN_FRAMERATE` off, since resolution should drop first). Cap at 1280×720. Sleeping babies don't need 30 fps.
  - **Low light.** Phones have no IR. Use:
    - longest exposure and highest ISO (Camera2 `CONTROL_AE_TARGET_FPS_RANGE` down to 7–10 fps when dark), with Night mode extensions if the device has them;
    - a parent-side "Low-light boost" (shader or ColorMatrix: gain plus mono and denoise) that costs nothing on the baby unit;
    - "Glow" (the dim warm screen on the baby phone) doubling as a soft light source. Never the torch.
  - **Parent view.** Video replaces the level hero. It has a full-screen mode, keeps live audio and the alert status overlaid, and opens straight from the alert screen. In v1.1: PiP and pinch-zoom.
  - **Limits and privacy.** Auto-stop after 10 minutes unless pinned (pinning is reset each night). A visible "Camera on · parent is watching" chip on the baby phone. Show the baby phone's battery impact (video on battery is roughly 15–25%/h on mid-range phones; prompt to plug in). Video over cellular: show the data use (≈ 225 MB/h at 500 kbps) and allow a "Wi-Fi only video" toggle.
  - **Cost.** Video relayed through TURN is the expensive case (≈ \$0.11 per 10 relayed hours). On demand plus auto-stop keeps typical use to minutes per night. The Worker can cap TURN credential TTL and flag heavy relay use per room.
- **Alerts-only mode streams nothing.** The baby unit's `NoiseDetector` sends `alert` over the WebSocket, then the parent starts the WebRTC session. Capture uses `AudioRecord` at 16 kHz mono with the `VOICE_RECOGNITION`/`UNPROCESSED` source, and no AGC so thresholds stay meaningful.

### Android platform constraints (target SDK 37)

- **Foreground services must start from a visible activity.** Mic and camera FGS cannot start from the background, so "Start monitoring" is a tap. There is no auto-start on boot. On Android 17 the same applies to background audio playback on the parent.
- **Baby unit**: FGS type `microphone` (plus `camera` for video), a partial wake lock and a low-latency Wi-Fi lock.
- **Parent unit**: `mediaPlayback` while listening. In alerts-only mode, use `connectedDevice` or `specialUse`, with a Play declaration and a video. Avoid `dataSync`, which has a 6 h/day cap.
- **Alerts** use an `IMPORTANCE_HIGH` channel and play their sound from the FGS with `USAGE_ALARM`, which passes most DND setups. Don't rely on full-screen intents.
- **Push**: the MVP doesn't need push, because the parent's FGS keeps the socket. The DO knows when the parent socket is gone, which is the hook for UnifiedPush or FCM later.

### iOS (later)

- **Parent**: background mode `audio` with `.playback`, plus APNs from the Worker in alerts-only mode. Apply for the Critical Alerts entitlement early and fall back to `.timeSensitive`.
- **Baby unit**: the microphone keeps working in the background if recording started in the foreground. The camera does not work in the background, so video needs the app in the foreground with the screen dimmed.
- No CallKit or PushKit.

## 6. Milestones

1. **Core (shared, JVM-tested)**: protocol, pairing crypto, `NoiseDetector` with synthetic-PCM reference cases, session state machines, `NightLog`.
2. **Signal Worker** (`apps/baby-monitor-signal`): Room and CodeIndex DOs, Vitest with `@cloudflare/vitest-pool-workers`, TURN minting, deploy to `babymonitor.plainoss.app`.
3. **Android skeleton**: roles, QR show and scan (CameraX + ZXing, not ML Kit, to avoid Play Services), code entry, pairing end to end.
4. **Audio path**: baby FGS, WebRTC audio, alerts-only mode, alert screen, connection-lost alarm.
5. **Video on demand**: pre-negotiated video transceiver, CameraX in the FGS, Watch / full screen / low-light boost, auto-stop, camera-on notice, battery and data hints.
6. **Polish**: themes (Moonlight + Horizon night mode), talk-back, glow, onboarding reliability checks, 20 languages.
7. **Device matrix**: Pixel, Samsung and Xiaomi overnight soak tests (8 h, screen off, Wi-Fi↔cellular switch, router reboot, 30 min of video on battery). Then the Play FGS declaration and release.
8. **v1.1**: PiP and zoom, vibrate-only alerts, duty handoff, Wear OS. Then iOS.

## 7. Risks

| Risk                                               | Mitigation                                                                                      |
| -------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| OEM battery managers kill the parent app overnight | Onboarding checklist, connection-lost alarm by default, soak tests per OEM                      |
| Play FGS policy review for alerts-only mode        | Choose the FGS type early; prepare the declaration and video                                    |
| webrtc-kmp maintenance                             | `MediaSession` interface seam; LiveKit build as fallback                                        |
| APK size grows by about 5–6 MB                     | ABI splits, R8                                                                                  |
| Camera heat and battery drain on the baby phone    | Video on demand only, 10-min auto-stop, 15 fps, plug-in prompt                                  |
| Camera with the screen off varies by OEM           | Bind the camera to the service lifecycle; test per OEM; fall back to a dimmed-screen video mode |
| iOS background limits and Critical Alerts approval | Time-sensitive fallback; video only in foreground                                               |
| Liability                                          | "Not a medical device" in onboarding and the store listing; safety tips                         |

## 8. Open decisions

- The app name (working title "Baby Monitor"; id `app.plainoss.babymonitor`).
- Parent FGS type for alerts-only mode (`connectedDevice` or `specialUse`).
- Whether v1 ships an optional FCM flavour for killed-app alerts.
