# GPS Camera user guide

## Quick start

1. Allow Camera. For coordinates, grant precise location while using the app. The camera can also be used without location. The first switch to Video requests microphone access. Declining leaves silent recording available.
2. Tap the GPS indicator above the preview. Its estimate, such as ±5 m, is the horizontal uncertainty reported by Android. A number of decimal places does not guarantee positional accuracy. Tap **Require a GPS fix** to prevent capture without a current position. A position older than 30 seconds is discarded.
3. Use **Visible stamp** and **GPS in file details** independently. The former prints text into the image. The latter lets compatible galleries open a map. **Use location** switches coordinates off for both. Turn off the visible stamp too if you also want to remove the date or a custom label.
4. Tap the camera thumbnail to preview the most recent photo or video in GPS Camera. Hold the thumbnail to browse the full gallery. Hold the camera flip icon to see available cameras.

## Map stamp

1. Tap the GPS or ± accuracy button on the camera and turn on **Map stamp**. The first switch to the map also enables the visible stamp. Street and weather lookups are separate choices. You can leave both off.
2. Use **Map style & zoom** to choose Town, Neighbourhood, Street, Close up or Satellite 2016. Street is the default at zoom level 17. The satellite mosaic is historical. Use the street map for nearby roads. The phone fixes its position using Android location services independently of the background imagery.
3. The tip of the red pin marks the reported position. The blue circle is scaled to the reported horizontal uncertainty in metres. The map zooms out automatically for a less precise fix. The preview shows **Map…** while it loads and **No map** if it cannot be shown. Turn on **Require map** if a missing map should prevent a stamped photo or the start of a stamped video. Wait for the map to appear, then tap the shutter. Direct video records without a stamp.
4. In **Customize stamp**, set an optional title or note and choose address, six-decimal coordinates or DMS, accuracy, full Plus Code, date, altitude, speed, rear-facing magnetic compass and surrounding magnetic field. The device must supply a reading. The compass is hidden when the camera is nearly vertical to the ground. Altitude is Android's reported GPS altitude. Speed is movement of the device. The wind symbol refers to the weather service.
5. **Weather** adds rounded temperature, relative humidity and wind speed if recent local model data is available. Outdated or unavailable data is omitted. A live address can take a few seconds to appear, and depends on the phone's geocoder.
6. Tap the current coordinates or choose **Details → View map** on a geotagged photo or video. Change the map layer, zoom or copy the coordinates or full Plus Code. A saved clip's position comes from the start of the recording. Live stamps may move during recording.

## Gallery and editing

The gallery reads media this installation created through Android's MediaStore. Select **Open photo** to edit a photo from another camera or from a previous installation.

* **Browse** with the grid icon at the top right. Select All, Photos, Videos or Edits. Tap any item to view it here. Press and hold a thumbnail or an open photo for actions. Delete always asks for confirmation. The camera and live GPS updates pause while the gallery is open.
* **View** a photo with a tap to hide or show the controls. Pinch or double tap to zoom. Drag a zoomed image to pan. At normal size, swipe sideways to change photos. The strip at the bottom jumps directly to a nearby image or video. Clips have playback and seeking controls.
* **Edit** a photo with brightness, contrast, saturation, warmth, filters, rotation, mirror and crop. Drag the crop frame or a corner, or choose a ratio. Use Undo, Redo or Reset. Press and hold the comparison icon to see the original. Back asks before discarding changes.
* **Location** controls the embedded GPS tags on the edited copy. A printed stamp or map is part of the image. Crop it out if you want to hide it too. **Details** displays the coordinates available to the app. **View map** displays the saved position inside GPS Camera. Only **Directions** opens another maps app.
* **Save copy** writes a new JPEG under **DCIM/GPS Camera** and opens it here. The source is preserved. The editor decodes the source again for export and may reduce the resolution to fit available memory. A message reports this when it happens.
* **Open photo** explicitly opens Android's photo picker for an image outside the app. Edits to a selected image are saved locally as a separate JPEG. Embedded GPS is off by default for imported images. Android may hide GPS tags on imported files. **Share** uses the system share sheet. **Delete** asks for confirmation and permanently removes the selected app file.

## Controls

| Action | Result |
| --- | --- |
| Tap the preview | Focus and meter on a subject when supported |
| Hold a point | Lock focus and exposure on supported lenses |
| Swipe up or down | Adjust exposure compensation while using auto exposure |
| Pinch or hold a zoom value | Zoom smoothly or open a fine adjustment slider |
| Swipe sideways or tap a mode | Change between Video, Photo and Pro |
| Double tap | Flip between front and rear cameras |
| Hold shutter in Photo or Pro | Take a burst, paced by camera and storage speed |
| Tap the timer | Set 3, 5 or 10 seconds for photos |
| Tap the ratio | Choose a crop. Native preserves the capture aspect |
| Tap Video quality at the top | Choose a resolution, target FPS or time-lapse speed |
| Tap the pause control while recording | Pause or resume a clip |
| Volume keys | Capture or start and stop a clip, unless disabled in settings |

In Pro, selecting ISO or shutter speed switches both to manual exposure. Check both values before shooting. Auto resets the pair. The preview limits exposure to 1/10 second for responsiveness. Saved long exposures use the requested shutter time within camera limits. Rest the phone on a stable surface. A hardware control only works when a camera exposes it.

## Recording and storage

Pictures and MP4 clips go to **DCIM/GPS Camera**. Rotate the phone before capture for landscape. Menus stay in portrait and orientation is saved in the file. The preview and burned-in stamp follow the phone. The MP4 frame keeps the orientation in which you started recording. Keep the app in front. Leaving it finalizes an active recording. Short or interrupted clips may be discarded by Android.

* **Direct video** avoids the stamp and crop and routes frames to the recorder. Start here for the least processing overhead on a phone that struggles with a high frame rate. The start position may still be embedded.
* In normal mode a GPU layer can print time and location as the recording progresses. The stamp updates roughly once per second. Time-lapse is silent. Ratios other than native crop the frame and reduce recorded dimensions.
* **Keep original photo** also saves the full, unstamped camera JPEG when editing a photo. It follows the metadata switch. Very large stamped images can be reduced on low-memory devices. If you need maximum sensor resolution, choose the largest size and native ratio and turn off the visible stamp.
* **Save route with video** writes GPX samples to **Download/GPS Camera** when GPS is available. Pause skips track samples. The GPX is a separate file and can be deleted separately. This export is independent of the metadata switch.
* Modes are selected from public camera sizes, frame durations, exposure ranges and encoders. Actual throughput depends on light, temperature, storage and the combined camera configuration. When a device rejects a combination, try Direct video or 1080p at 30 fps. No software interpolation is used.

## Privacy and map credits

The app does not upload photos or videos. GPS is used in the foreground. Coordinates and the camera can work offline. Android's optional address service may send a position for a place-name lookup. Disable **Look up place names** to avoid that lookup. Names and postal addresses may be approximate or unavailable.

The photo and video files stay on your device. Turning on the map stamp or explicitly viewing a map requests nearby map tiles over HTTPS. The server can see the map area and IP address. Tiles are cached locally for eight days, subject to storage availability. Switching Map stamp off clears the tile cache. No offline region downloads are used. Coordinates, the full Plus Code and sensor readings work without paid services. Uncached maps, optional weather and some place-name services need internet access. No subscription, billing key or paid API endpoint is included.

A map requires a recent fix within 250 m and inside the Web Mercator coverage area. With **Require map** off, a missing map leaves the available text stamp. A location older than 30 seconds is discarded. Android's location accuracy estimate depends on the phone and environment. Approximate location permission may prevent a map. The rendered pin refers to the GPS reading even when a name or nearby street is approximate. Check the address before sharing. A visible stamp, an embedded location and a separately saved GPX track can each disclose your position.

* Street map © OpenStreetMap contributors, ODbL. See [attribution](https://www.openstreetmap.org/copyright), [privacy](https://osmfoundation.org/wiki/Privacy_Policy) and [tile usage](https://operations.osmfoundation.org/policies/tiles/).
* Satellite stamp uses [Sentinel-2 cloudless by EOX IT Services GmbH](https://cloudless.eox.at/) (Contains modified Copernicus Sentinel data 2016). It uses the 2016 mosaic under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), cropped with a marker and other overlays. [EOX terms](https://cloudless.eox.at/pricing).
* Optional weather by [Open-Meteo](https://open-meteo.com/) under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The app rounds coordinates to two decimal places before sending them. It stores estimates in memory and normally refreshes after 15 minutes. Weather is shown rounded. The [free endpoint](https://open-meteo.com/en/pricing) is for noncommercial usage with limits.
* [Open Location Code specification](https://github.com/google/open-location-code/blob/main/Documentation/Specification/specification.md). The app computes the full code locally.

The public services have no guaranteed uptime. Their terms apply separately from the software license. Review provider terms and capacity before distributing at scale or commercially.
