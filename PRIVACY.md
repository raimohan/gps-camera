# Privacy

GPS Camera has no account, ads or analytics SDK. It writes photos and videos to **DCIM/GPS Camera** on your phone. Your operating system or a separate sync app can back up this folder according to your settings.

| Permission | Purpose |
| --- | --- |
| Camera | Live view, photos and video |
| Foreground location | Optional coordinates, stamps, map, metadata and routes |
| Microphone | Optional audio recording with video |
| Internet | Map tiles and optional weather lookups |

## Location on your phone

The app stops requesting locations when you leave the camera. A stamp becomes part of the visible picture or clip. Metadata can contain the capture position even if the stamp is hidden. GPX route export creates a separate file in **Download/GPS Camera**. Turning off metadata does not remove visible text or a previously saved route.

## Network requests

- **Look up place names** is enabled by default. Android's geocoder may send the location to a service provider. Disable it to avoid address lookups.
- **Map stamp** and **Weather** start off. A map stamp or opening a map requests nearby tiles from OpenStreetMap or EOX. The provider receives the requested area and network address. The app caches tiles locally. Weather uses Open-Meteo with coordinates rounded to two decimal places.
- To use the camera offline, disable place names, maps and weather. Coordinates and Plus Codes still work when Android has a location fix.

## Import, export and deletion

Open photo uses the Android picker to access one selected image. The editor saves copies. Sharing and Directions open another app only on request. The gallery asks for confirmation before permanently deleting an app file. Manage permissions from Android Settings. See the [user guide](docs/user-guide.md#privacy-and-map-credits) for links to providers.
