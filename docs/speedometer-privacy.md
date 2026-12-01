# Speedometer privacy policy

Effective date: 1 December 2026

This policy covers the PlainOSS Android app **Speedometer**, application ID `app.plainoss.speedometer`, published by **schibum**.

## No network access

Speedometer does not request Android's internet permission. It cannot send your location, trips or any other data over the network, and PlainOSS operates no server that receives data from this app.

## Location

Location access is required to measure speed. The app asks for it when you first open the live screen and works best with precise location; with approximate location it explains how to change this. It reads location from the phone's GPS only while the app is on screen, while it is shown in picture-in-picture, or while Float or a trip is running. In the last two cases Android shows a "Float is running" or trip notification for as long as location is used, and you can stop it from that notification. The app never requests background location access.

Speed, distance, altitude and heading are calculated on your device. Raw location points are not stored; a saved trip keeps only its summary and speed-over-time series, as described below. You can revoke location permission in Android settings at any time.

## Display over other apps

The "Display over other apps" permission is optional and used only for Float, the small speedometer shown on top of other apps. Float shows your speed, limit and trip distance; it does not read or record the content of other apps. If you do not grant this permission, the app can show your speed in picture-in-picture instead.

## Notifications

Notification permission (Android 13 and later) is used for the notification Android requires while Float or a trip runs in the foreground. It shows your speed, speed alert and trip distance, with Stop and Open buttons. The app sends no other notifications except a short note when it stops a long-paused trip to save battery.

## Speed alert

The speed alert can vibrate and play a short chime when you go over the limit you set. Both are produced on the device; nothing is recorded.

## Trips, odometer and settings

When "Save trip history" is on (the default), each saved trip is stored as a file in private app storage on your device: start time, distance, duration, average and maximum speed, and a speed-over-time series for the chart. Up to 50 trips are kept. You can delete individual trips or turn history off in Settings. While a trip is running, or its summary is still open, the same kind of data (never locations) is also kept in a temporary file in private app storage, so the trip is not lost if Android closes the app; the file is removed when the trip is saved, discarded or closed. The odometer total, speed limit, units, gauge style, Float position and other preferences are also stored in private app storage. Clearing Android app storage or uninstalling the app removes all of this data. The app disables Android cloud backup and device transfer for its data, so trips are not included in backups.

## Accounts, advertising and analytics

Speedometer does not require an account. It includes no advertising, analytics or crash-reporting SDK and does not use Google Play services. No data is collected by PlainOSS or shared with third parties. Google Play and Android may process data independently of PlainOSS, for example to install and update the app.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
