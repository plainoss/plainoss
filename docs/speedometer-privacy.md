# Speedometer privacy policy

Effective date: 3 December 2026

This policy covers the PlainOSS app **Speedometer** for Android and iOS, application ID and bundle ID `app.plainoss.speedometer`, published by **schibum**.

## No network access

On Android, Speedometer does not request the internet permission. On iOS, it contains no networking code and makes no network connections of its own. It cannot send your location, trips or any other data over the network, and PlainOSS operates no server that receives data from this app.

## Location

Location access is required to measure speed. The app asks for it when you first open the live screen and works best with precise location; with approximate location it explains how to change this. It reads location from the phone's GPS only while the app is on screen, while it is shown in picture-in-picture, or while Float or a trip is running. In the last two cases Android shows a "Float is running" or trip notification for as long as location is used, and you can stop it from that notification. On iOS, it reads location from Core Location only while the app is open and in the foreground; iOS has no Float, picture-in-picture or trip notification, and a trip records only while the app is open. The app never requests background location access.

Speed, distance, altitude and heading are calculated on your device. Raw location points are not stored; a saved trip keeps only its summary and speed-over-time series, as described below. You can revoke location permission in Android or iOS Settings at any time.

## Display over other apps (Android)

The "Display over other apps" permission is optional and used only for Float, the small speedometer shown on top of other apps. Float shows your speed, limit and trip distance; it does not read or record the content of other apps. If you do not grant this permission, the app can show your speed in picture-in-picture instead.

## Notifications (Android)

Notification permission (Android 13 and later) is used for the notification Android requires while Float or a trip runs in the foreground. It shows your speed, speed alert and trip distance, with Stop and Open buttons. The app sends no other notifications except a short note when it stops a long-paused trip to save battery.

## Speed alert

The speed alert can vibrate (a haptic on iOS) and play a short chime when you go over the limit you set. Both are produced on the device; nothing is recorded.

## Trips, odometer and settings

When "Save trip history" is on (the default), each saved trip is stored as a file in private app storage on your device: start time, distance, duration, average and maximum speed, and a speed-over-time series for the chart. Up to 50 trips are kept. You can delete individual trips or turn history off in Settings. While a trip is running, or its summary is still open, the same kind of data (never locations) is also kept in a temporary file in private app storage, so the trip is not lost if the system closes the app; the file is removed when the trip is saved, discarded or closed. The odometer total, speed limit, units, gauge style, Float position and other preferences are also stored in private app storage. Clearing the app's storage or uninstalling the app removes all of this data. On Android, the app disables cloud backup and device transfer for its data. On iOS, it keeps this data in its Application Support folder and excludes it from iCloud and computer backups. Trips are not included in backups on either platform.

## Accounts, advertising and analytics

Speedometer does not require an account. It includes no advertising, analytics or crash-reporting SDK and does not use Google Play services. No data is collected by PlainOSS or shared with third parties. Google Play, the App Store, Android and iOS may process data independently of PlainOSS, for example to install and update the app.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
