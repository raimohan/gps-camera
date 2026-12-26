# GPS Camera

[![Android CI](https://github.com/raimohan/gps-camera/actions/workflows/android.yml/badge.svg)](https://github.com/raimohan/gps-camera/actions/workflows/android.yml)
[![Android 10+](https://img.shields.io/badge/Android-10%2B-3DDC84)](#install)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue)](LICENSE)

Take a photo, see where you took it and edit it without leaving the camera. GPS Camera is a native Android Camera2 app with optional map stamps, a gallery and manual controls. It has no ads, subscriptions, accounts or paid API keys.

**[Download GPS Camera 1.3](https://github.com/raimohan/gps-camera/releases/download/v1.3/GPS-Camera-1.3.apk)** · [Release notes](docs/RELEASE_v1.3.md) · [User guide](docs/user-guide.md) · [Privacy](PRIVACY.md)

| Camera | Saved position | Photo viewer | Editor |
| --- | --- | --- | --- |
| ![Camera with a Jaipur map stamp](docs/screenshots/preview.png) | ![Location pin and accuracy circle](docs/screenshots/map.png) | ![In-app photo viewer and filmstrip](docs/screenshots/viewer.png) | ![Editing a photo](docs/screenshots/editor.png) |

These emulator screenshots use a sample photo and a simulated location at Hawa Mahal, Jaipur. [More screens](docs/screenshots) · [Image credits](#preview-credits)

## Install

1. On Android 10 or later, open the [latest release](https://github.com/raimohan/gps-camera/releases/latest) and select the APK under **Assets**.
2. Open the downloaded APK. If prompted, allow this installation from the app you used to download it.
3. Grant camera access. Precise location enables geotagging. Microphone access is optional for video.

**Upgrading from the preview builds** — Version 1.3 uses a new signing certificate and application ID, `io.github.raimohan.gpscamera`. It installs alongside the 1.0–1.2 previews. Keep the old app to browse its captures. Android treats each installation's media separately. Use **Open photo** to edit an older photo.

## Features

- **Location** — Decimal or DMS coordinates, horizontal accuracy, a locally calculated Plus Code, date, custom text, altitude, speed and compass. The pin marks the position reported by Android. The blue circle shows the estimated uncertainty.
- **Map stamps** — Choose street tiles or the historical 2016 satellite layer. Optional place names and weather use separate controls. GPS and text stamps work offline.
- **Photo and Pro** — Tap to focus, pinch to zoom, adjust exposure, lock focus, set a timer or use burst. ISO, shutter speed and lens controls depend on the device.
- **Video** — Record with a live stamp, pause and resume, or use Direct video for native uncropped capture. Available resolutions and frame rates depend on the camera and encoder. 4K at 60 fps requires support for both together. The app can also export a GPX route.
- **Gallery** — Play clips, seek, zoom, share and check saved coordinates on a map. Hold a thumbnail for quick actions. Crop, rotate, mirror and adjust color on a copy of a photo.

## Build and test

Open the project in Android Studio or use JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. Run from the repository root.

```sh
./gradlew assembleDebug
```

Windows users can run `gradlew.bat assembleDebug`. The debug build appears at `app/build/outputs/apk/debug/app-debug.apk`. For a Linux SDK build without Gradle, set `ANDROID_HOME` and run `bash build-local.sh`. It produces `build/local/GPS-Camera.apk` with a local development certificate. Release signing material is private. For development alongside the signed app, use a different application ID.

[Verification and tests](docs/verification.md) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md) · [Changes](CHANGELOG.md)

## Privacy

Photos and videos stay on the phone unless you share them. A visible stamp, embedded metadata and a GPX track can each disclose your location. Optional map requests reveal the map area and your IP address to the tile provider. See [permission details](PRIVACY.md) and [provider terms](docs/user-guide.md#privacy-and-map-credits).

## Preview credits

The screenshots show the real controls in an Android emulator. The sample viewfinder uses a [Hawa Mahal photograph by Yishnu Pramanik](https://unsplash.com/photos/intricate-facade-of-the-hawa-mahal-palace-in-jaipur-ZIoAHmZCcSs) under the [Unsplash License](https://unsplash.com/license). The emulator location, its accuracy, the address and the label are illustrative test inputs. The Jaipur map previews use map tiles and weather responses fetched for the demonstration. The camera screen remains in portrait. The older Pro and Settings examples illustrate the text-only layout. The viewfinder photo, test coordinates and label are not bundled in the APK.

## License

The source code is distributed under the [Apache License 2.0](LICENSE). Map data, imagery, sample photography and third-party services retain their own licenses. See [NOTICE](NOTICE).
