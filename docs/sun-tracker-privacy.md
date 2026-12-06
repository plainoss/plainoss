# Sun Tracker privacy policy

Effective date: 3 December 2026

This policy covers the PlainOSS app **Sun Tracker** for Android and iOS, application ID and bundle ID `app.plainoss.suntracker`, published by **schibum**.

## Sun calculations

All sun positions, sunrise, sunset, twilight and shadow calculations run on your device. They are not sent anywhere.

## Location

Location access is optional. If you allow it, the app reads your approximate or precise location from Android, or from Core Location on iOS while the app is in use, when you tap "Use my location" (and once on first launch, if permission was already granted) to show the sun where you are. The app never requests background location access. The location is stored on your device as your current place and in your recent places. It is not sent to PlainOSS. You can instead search for an address, enter coordinates or pick a place on the map, and you can revoke location permission in Android or iOS Settings at any time.

## Address search

Address search and place names use the operating system's geocoder. On Android this is the built-in geocoder (`android.location.Geocoder`), which on most phones is provided by Google, under its own privacy practices, for example the [Google Privacy Policy](https://policies.google.com/privacy). On iOS it is Apple's geocoder (`CLGeocoder`), under the [Apple Privacy Policy](https://www.apple.com/legal/privacy/). The text you search for, or the coordinates of a place you pick or of your current location, is sent to that provider to find matching addresses and a place name. Coordinates you type in directly are used without a search, though the app still looks up a name for them.

## Maps

On Android, when Google Play services is installed, the Map tab uses the Google Maps SDK for Android, provided by Google. Google receives the map areas you view, your IP address and device and diagnostic information needed to provide the map, under the [Google Privacy Policy](https://policies.google.com/privacy) and [Google Maps Platform terms](https://cloud.google.com/maps-platform/terms). On phones without Google Play services the app shows no map and loads no map data.

On iOS, the Map tab uses Apple Maps (MapKit), provided by Apple. Apple receives the map areas you view and the information its service needs to provide the map, under the [Apple Privacy Policy](https://www.apple.com/legal/privacy/).

On both platforms Sun Tracker does not send your saved places or location history to the map provider; the pin and sun overlay are drawn on your device.

## Camera

Camera access is optional and used only for the AR view, which shows the sun's path over the live camera image. The app does not record, save or transmit camera images. Compass and motion sensors (Core Motion on iOS) are read on the device to align the overlay and are not stored.

## Saved places and preferences

The app stores your current place, up to eight recent places, your favourite places, the pole height and your length unit in private app storage on your device. You can remove recent places and favourites in the app. Clearing the app's storage or uninstalling the app removes this data. On Android, the app disables cloud backup and device transfer for its data. On iOS, this data is kept in the app's Application Support folder, which iOS includes in your iCloud or computer backups of the device.

## Accounts, advertising and analytics

Sun Tracker does not require an account. PlainOSS includes no advertising or analytics SDK and operates no server that collects data from this app. Google Play, the App Store, Android, iOS, the map providers and the geocoding providers may process data independently of PlainOSS as described above.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
