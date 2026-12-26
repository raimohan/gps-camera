# GPS Camera 1.3 verification

Version 1.3 uses application ID `io.github.raimohan.gpscamera`, version code 4, minimum API 29 and target API 35. The release APK passed Android package, signature and alignment checks. The signing key is excluded from this project.

APK SHA-256 is `37aa5982b3995325eb7bd02850e593d73bcd9a45a1da024520b76b241b4e483b`.

Signing certificate SHA-256 is `d860449821eaf84e8d564479f7ec1a4316f3f7cf8d73d0c062e1f5fe912807ba`.

The local checks cover 3,000 map projection round trips, the reported 6454:00 and 3579:08 timeline inputs, missing or regressing timestamps, hour formatting, portrait playback and 81 combinations of crop and player sizes. Test a short clip with and without the microphone on a real phone before using it for important work.

## Earlier checks through version 1.2

All device tests used a software Android 11 x86_64 emulator with a 720 × 1520 screen. No physical handset was connected. The smoke tests used a separate instrumentation APK and were performed during the update from 1.0 through 1.1 to 1.2. The production APK contains no test fixtures.

| Check | Observation |
| --- | --- |
| Upgrade | The existing installation received the gallery update and then the map build using the same signing certificate. |
| Gallery window | The title container began at y = 45 px on the emulator. With synthetic system bars of 106 px above and 126 px below, the title moved to y = 106 px and the bottom padding grew to 126 px. A simulated empty list kept the title clear. |
| Gallery navigation | The camera thumbnail opened the in-app viewer. Double tap zoomed in and out. A horizontal swipe moved between photos. A long press on the thumbnail opened the grid. Embedded clip playback was exercised. |
| Photo editor | Brightness, undo, redo, filter, rotate, mirror and square crop were exercised. A 1000 × 1345 JPEG produced a 1000 × 1000 copy. The original bytes were unchanged. An independent metadata check confirmed GPS in one copy and no GPS in the second. |
| Projection | 3,000 positions at 15 zoom levels round-tripped through the Web Mercator equations. Date-line and lower-accuracy cases were checked. The 40 ten-character examples in the Open Location Code encoding set matched. |
| Stamp | Street zoom 17 and satellite zoom 14 used the same test coordinate in Jaipur. The pin was at the centre of each starting viewport. Both saved JPEGs had the input latitude and longitude, to six decimal places. The same point opened in the in-app location sheet. |
| Camera output | The emulator shutter published a 640 × 480 JPEG. A silent H.264 clip lasted 9.28 s, with 640 × 480 encoded dimensions and portrait orientation metadata. The JPEG and decoded video frame both showed an upright pin, map and text panel. The MP4 contained the starting position at four decimal places. The software emulator delivered 9 frames over this clip, about 1 fps despite requesting 30 fps. This is a functional check only. No conclusions about 4K/60, voice or phone performance can be drawn from this setup. |
| Providers | The host fetched the OpenStreetMap and EOX tiles and an Open-Meteo response for a public landmark. The emulator used these data as local test fixtures. No live device connection to those hosts was required for these checks. |

The map screenshot and gallery examples use a sample photo, supplied test location, address and accuracy. See the [photo and provider credits](../README.md). The emulator is unsuitable for measuring sustained recording speed, stabilization or microphone sync on a phone. The original camera test and audio limitations are recorded in [version 1.0 verification](verification-1.0.md). An Android 16 handset, all manufacturer cutouts, all permission combinations, live address services and hardware-specific high frame rates remain unverified.

## Run the local math checks

Use a JDK with the optional [Open Location Code test file](https://github.com/google/open-location-code/blob/main/test_data/encoding.csv). Omit the CSV argument to run the built-in checks alone.

```sh
mkdir -p build/check
javac -d build/check app/src/main/java/in/mohan/gpscamera/MapMath.java app/src/main/java/in/mohan/gpscamera/VideoMath.java tests/MapCheck.java tests/VideoCheck.java
java -cp build/check in.mohan.gpscamera.MapCheck
java -cp build/check in.mohan.gpscamera.VideoCheck
```

Use Python, Pillow and ffprobe to inspect media recorded on a phone. The checker reports the presence of GPS without printing coordinates.

```sh
python3 tests/check_media.py --fps 30 picture.jpg recording.mp4 route.gpx
```
