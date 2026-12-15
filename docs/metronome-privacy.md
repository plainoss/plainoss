# Plain Metronome privacy policy

Effective date: 12 December 2026

This policy covers the PlainOSS app **Plain Metronome** for Android and iOS, application ID and bundle ID `app.plainoss.metronome`, published by **schibum**.

## Audio output and background playback

Plain Metronome synthesises its click sounds on your device and plays them through your speaker, wired headphones, or Bluetooth audio device. It does **not** request microphone access, does **not** record audio, and does **not** read phone state or call logs.

By default, Plain Metronome plays only while in the foreground and pauses cleanly when you switch apps or lock your screen. On Android, the app **never** requests the notification permission (`POST_NOTIFICATIONS`) on launch or when you tap Start. It requests notification permission only if you explicitly enable **Play in background & lock screen** in Settings, solely so Android can show a silent ongoing playback notification with Stop and ±5 BPM controls while a media-playback foreground service keeps clicks steady in the background or with the screen off. Plain Metronome never sends alerts or reminders, and stops the foreground service immediately when playback stops or when background playback is disabled. Optional haptic beat feedback uses `VIBRATE` solely for local tactile pulses. On Android and iOS, the app checks whether your current audio output route is Bluetooth solely to show the optional visual-sync offset control; it never scans for nearby devices or requests Bluetooth permissions.

## Network

On Android, Plain Metronome does not request the internet permission, so it cannot send data anywhere. On iOS, the app contains no networking code and makes no network connections of its own.

## Settings and local presets

The app stores your settings (such as tempo, time signature, beat accents, subdivision, sound voice, background playback preference, visual-sync offset, and theme) and the unlimited tempo presets you save in private app storage on your device. Clearing the app's storage or uninstalling the app removes this data. On Android, the app disables cloud backup and device transfer for its data. On iOS, this data is kept in the app's Application Support folder, which iOS includes in your iCloud or computer backups of the device.

## Accounts, advertising and analytics

Plain Metronome does not require an account. PlainOSS includes no advertising or analytics SDK and operates no server that collects data from this app. Google Play, the App Store, Android and iOS may process data independently of PlainOSS.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
