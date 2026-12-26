# Contributing

1. Fork this project and create a branch from main. Keep each change focused on one problem.
2. Build with JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. Run `./gradlew assembleDebug` and the [local checks](docs/verification.md#run-the-local-math-checks).
3. Test the relevant permissions, lenses, rotation and gallery flows. For a video change, try a short recording with and without sound. Check the file in another player as well.
4. In the pull request, describe the change, test device and any gaps in testing. Keep personal media, coordinates, credentials, private signing files and generated APKs out of source control.

Please keep the core camera usable offline and free of subscriptions, analytics and ads.
