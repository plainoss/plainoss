# Baby Monitor privacy policy

Effective date: 4 December 2026

This policy covers the PlainOSS app **Baby Monitor** for Android (application ID `app.plainoss.babymonitor`) and iOS (bundle ID `app.plainoss.babymonitor`), published by **schibum**.

Baby Monitor turns two phones into a baby monitor. One phone stays in the nursery and listens; the other stays with you.

## Sound and video

The nursery phone uses the microphone while a monitoring session runs, and the camera only while a paired parent phone is watching video.

- **Cry detection** runs on the nursery phone, with an on-device sound classifier (YAMNet). Audio is analysed in memory and immediately discarded.
- **Live sound and video** go directly between your two phones over an end-to-end encrypted WebRTC connection (DTLS-SRTP). The phones set it up with messages sealed under a key only the paired phones hold, so the connection service can't listen in.
- **Talk-back:** the parent phone uses its microphone only while you hold the Talk button.
- **Nothing is recorded.** Neither phone records or saves audio or video, and nothing is uploaded to a server.

When your phones can't reach each other directly, the encrypted stream may pass through a relay ("TURN") server run by Cloudflare. The relay forwards encrypted packets it can't decrypt and doesn't store them.

## Pairing and the connection service

To find each other, the phones use a small service run by PlainOSS on Cloudflare Workers at `babymonitor.plainoss.app`. It stores only what is needed to connect your paired phones:

- **Room:** a random room identifier.
- **Each paired phone:** a random device identifier, a public key, a device name (for example "Pixel 8"), when it was last connected, and whether its last session was stopped on purpose (so your other phones can say "Not listening · since 22:14", or "Can't reach" when it went away without being stopped).
- **Push notification token (iOS, optional):** when notifications are enabled on a paired parent phone, its Apple Push Notification service (APNs) device token, sandbox flag, and armed state so the connection service can wake a backgrounded phone if crying starts or the nursery goes offline. Removed when you stop monitoring, unpair, sign out of notifications, Apple returns 410/400, or the room is deleted.
- **Activity:** when the room was last active.
- **During pairing:** a pairing token for 10 minutes. A phone that asks to join waits, with its identifier, public key and name, for up to 10 minutes until you allow or deny it on the nursery phone; a denied or expired request is deleted. The QR code's secret never reaches the service. Only if you ask for a 6-digit code does the service hold that code and its own pairing secret, for at most 10 minutes, deleted when the code is used or expires. Pairing by QR code is therefore the more private way: with a code, the service could in principle read your phones' messages, though it never stores them.
- **Rate limiting:** to stop people guessing pairing codes or flooding the service, it keeps hashed counters per network address (never the address itself) for at most 10 minutes.

While a session runs, the service passes small messages between your phones: connection setup data, "quiet / stirring / crying", sound level, battery level, while your monitor screen is open what kind of sound the nursery phone hears and how much it sounds like crying (and, while you look at the details, the three sounds its sound classifier hears most), and your commands such as turning video or the night light on. Each message is encrypted by the sending phone with a key only your paired phones hold, so the service sees only its type (such as "status") and which phone it is for. It does not store these messages.

Rooms that haven't been used for 90 days are deleted automatically, and a room where no parent phone was ever allowed in is deleted after a day. Unpairing in the app deletes the phone from the room. Unpairing the nursery phone deletes the whole room.

## Delete your data

Baby Monitor has no accounts, so you delete your data in the app:

- **Everything:** on the nursery phone, open Settings and tap Unpair this phone. This deletes the whole room from the service: the room identifier and every paired phone's identifier, public key and name.
- **One parent phone:** on that phone, open Settings and tap Unpair this phone. This deletes that phone from the room.
- **Data on your phones:** uninstall the app, or clear its storage in the phone's settings.

Rooms nobody uses are deleted automatically after 90 days. Nothing else about you is kept.

Cloudflare processes network data such as IP addresses to provide the service under the [Cloudflare Privacy Policy](https://www.cloudflare.com/privacypolicy/). PlainOSS doesn't keep request logs: the service writes only short event names (such as "room created"), without room or device identifiers, addresses or the content of requests or messages.

## Data on your phones

Each phone keeps in its private app storage:

- the pairing details and a signing key, protected by the Android Keystore or the iOS Keychain;
- your settings;
- on the parent phone, a night log for the "Tonight" list on the monitor screen. It holds only what happened and when, such as "crying at 02:47 for 3 minutes" or "connection lost at 03:10", and no audio, video or sound levels. The log is kept for 7 days.

Android cloud backup and device transfer are disabled for this data. On iOS, pairing details and the signing key stay in the Keychain (`ThisDeviceOnly`) and are excluded from iCloud backup and device transfer, while settings and the night log live in `UserDefaults`, which iOS includes in device backups. Uninstalling the app removes its local data.

## Notifications

The parent phone shows notifications for alerts, a lost connection and a low battery on the nursery phone. The nursery phone shows one when another phone asks to listen.

When a paired parent phone on iOS monitors in the background in **Alerts** mode, the connection service uses Apple Push Notification service (APNs) to deliver an alert or connection-lost wake-up (via a Durable Object liveness alarm when the nursery stops responding). APNs payloads carry no personal data, audio, video, or baby name — only localization keys and an alert sound. Stored push tokens are deleted immediately when monitoring stops, a device unpairs, the token becomes invalid (APNs HTTP 410/400), or the room expires after 90 days.

## Accounts, advertising and analytics

Baby Monitor doesn't require an account. It contains no advertising or analytics SDK and doesn't sell or share data. Google Play, the App Store, Android and iOS may process data independently of PlainOSS.

## Children

Baby Monitor is used by parents and caregivers. It doesn't collect personal information from children. Sound and video from the nursery go only to the parent's paired phones and are never stored.

## Safety

Baby Monitor isn't a medical device. It doesn't monitor breathing or prevent SIDS, and it doesn't replace safe sleep practice or adult supervision.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
