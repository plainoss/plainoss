# Plain Sound Meter privacy policy

Effective date: 9 December 2026

This policy covers the PlainOSS app **Plain Sound Meter** for Android and iOS, application ID and bundle ID `app.plainoss.soundmeter`, published by **schibum**.

## Microphone

The app asks for microphone access solely to measure sound pressure levels (decibels). While the sound meter screen is open and the app is in the foreground, it reads the microphone signal in volatile memory, applies IEC 61672-1 frequency and time weighting filters on your device, and discards each audio buffer immediately. Audio is never recorded, saved to disk, or transmitted anywhere. Listening stops immediately when you leave the meter screen or put the app in the background. You can revoke microphone access in Android or iOS Settings at any time.

## Network

On Android, Plain Sound Meter does not request the internet permission (`android.permission.INTERNET`), so it cannot send data anywhere. On iOS, the app contains no networking code and makes no network connections of its own.

## Settings, calibration and CSV exports

The app stores your preferences (frequency weighting, time weighting, manual calibration offset, theme and keep-screen-on setting) in private app storage on your device. Clearing the app's storage or uninstalling the app removes this data. On Android, the app disables cloud backup and device transfer (`allowBackup="false"`). On iOS, preferences are kept in the app's Application Support folder, which iOS may include in your encrypted device backups.

If you explicitly tap **Share** and choose **Export CSV log**, the app exports a temporary plain-text table of 1-second numeric decibel summaries (instantaneous and energy-averaged `Leq` levels, local timestamps, active weighting, calibration offset and clip flags — zero raw audio) via the system share sheet so you can save or send it wherever you choose.

## Accounts, advertising and analytics

Plain Sound Meter does not require an account. PlainOSS includes no advertising or analytics SDK and operates no server that collects data from this app. Google Play, the App Store, Android and iOS may process data independently of PlainOSS.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
