# Sun Tracker privacy policy

Effective date: 28 November 2026

This policy covers the PlainOSS Android app **Sun Tracker**, application ID `app.plainoss.suntracker`, published by **schibum**.

## Sun calculations

All sun positions, sunrise, sunset, twilight and shadow calculations run on your device. They are not sent anywhere.

## Location

Location access is optional. If you allow it, the app reads your approximate or precise location from Android when you tap "Use my location" (and once on first launch, if permission was already granted) to show the sun where you are. The location is stored on your device as your current place and in your recent places. It is not sent to PlainOSS. You can instead search for an address, enter coordinates or pick a place on the map, and you can revoke location permission in Android settings at any time.

## Address search

Address search and place names use Android's built-in geocoder (`android.location.Geocoder`). On most phones this service is provided by Google as part of the operating system, and the text you search for, or the coordinates of a place you pick, is sent to that provider to find matching addresses. Its own privacy practices apply, for example the [Google Privacy Policy](https://policies.google.com/privacy). Coordinates you type in directly are used without a lookup.

## Google Maps

When Google Play services is installed, the Map tab uses the Google Maps SDK for Android, provided by Google. Google receives the map areas you view, your IP address and device and diagnostic information needed to provide the map, under the [Google Privacy Policy](https://policies.google.com/privacy) and [Google Maps Platform terms](https://cloud.google.com/maps-platform/terms). Sun Tracker does not send your saved places or location history to Google; the pin and sun overlay are drawn on your device. On phones without Google Play services the app uses the open map described below instead.

## Map tiles

The map loads vector tiles from [OpenFreeMap](https://openfreemap.org). If you choose the Satellite map style, it also loads imagery tiles from [EOX](https://s2maps.eu) (Sentinel-2 cloudless). Like any website, these tile servers receive your IP address and the map areas being viewed. The app sends no identifiers, location history or account information with these requests. Each provider's practices are described on its website. Map data © OpenStreetMap contributors; satellite imagery contains modified Copernicus Sentinel data.

## Camera

Camera access is optional and used only for the AR view, which shows the sun's path over the live camera image. The app does not record, save or transmit camera images. Compass and motion sensors are read on the device to align the overlay and are not stored.

## Saved places and preferences

The app stores your current place, up to eight recent places, your favourite places, the pole height and your length unit in private app storage on your device. You can remove recent places and favourites in the app. Clearing Android app storage or uninstalling the app removes this data. The app disables Android cloud backup and device transfer for its data.

## Accounts, advertising and analytics

Sun Tracker does not require an account. PlainOSS includes no advertising or analytics SDK and operates no server that collects data from this app. Google Play, Android, Google Maps, the geocoding provider and the map tile providers may process data independently of PlainOSS as described above.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
