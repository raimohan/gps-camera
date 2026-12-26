# GPS Camera 1.0 verification

The supplied APK targets Android 15 and requires Android 10 or newer. Android build tools verified its APK v3 signature and zip alignment. The build used build-local.sh. The Android Studio project includes a Gradle wrapper. Source formatting was applied after the device test and the formatted source was separately compiled and signed.

The tested APK has SHA-256 digest `3e2e90ff2dd545561ea4ae94639d8164f266f638aac7d1c8bbd8202ffad46b4d`.

## What ran

Tests used an Android 11 x86_64 emulator, software CPU and graphics, emulated cameras and synthetic GPS fixes. The host has no hardware virtualization or live microphone. Camera, location and audio permissions were pre-granted for the automated checks.

| Check | Observation |
| --- | --- |
| Photo | A 640 × 480 JPEG opened upright with the expected visible date and coordinates. EXIF contained the injected latitude, longitude and altitude. |
| Controls | The camera entered Photo, Pro and Video and displayed the settings and location sheets. |
| Stamped video | A 640 × 480 H.264 MP4 contained both the on-frame stamp and the starting position. Frame inspection caught an orientation issue during development. The corrected recording matched the orientation of the direct clip. |
| Direct video | The MP4 contained a starting position and no printed stamp. |
| Routes | Android wrote GPX to Downloads. A parsed sample had 10 valid track points. |
| Pause and resume | The camera transitioned through recording, paused, resumed and stopped, and returned to the preview. |
| Performance | At a requested 30 fps, the software emulator only sustained about 0.6–1.6 fps. No physical device was tested. |
| Audio | The microphone-enabled file had an AAC stream, but it lasted about 0.98 s in a clip with 19.2 s of video. Audio continuity on a phone needs verification. |

In a separate control test using Android MediaRecorder without any camera stream, 8.4 active seconds yielded 2.39 seconds of audio without a pause and 3.90 seconds when paused and resumed. The emulator also cut audio short in this control. This does not establish how audio behaves on a real phone.

A synthetic input cannot establish satellite accuracy, voice quality, audio sync, recording thermals, stabilization or sustainable frame rates on a physical phone. The optional street tile server, place-name service, burst, time-lapse, all lens/control combinations and first-run permission prompts were not exhaustively tested. Check a short sample before using the app for important recordings.

## Inspect a phone sample

The optional local checker uses Python 3, Pillow for JPEG metadata and ffprobe for MP4 files. It reports the presence of location data without printing coordinates.

```sh
python3 tests/check_media.py --fps 30 picture.jpg recording.mp4 route.gpx
```

Only pass files you saved. Change the target to 60 for a 60 fps test. For a meaningful comparison, try the same lens, resolution and lighting with and without Direct video. Listen to the file as well as checking its track duration.
