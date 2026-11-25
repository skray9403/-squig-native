# Squig Native

A native Android frequency-response lab built with Kotlin and Jetpack Compose. It is designed around the core workflows of IEM measurement analysis: compare response curves, build editable targets, and create EQ drafts.

## Current implementation

- Native Compose interface. No WebView, browser wrapper, Electron or React Native.
- Logarithmic 20 Hz–20 kHz frequency graph with curve toggles, 500 Hz normalisation and log-frequency smoothing.
- Import REW-style / Squiglink-style two-column text or CSV files through Android's document picker.
- Import Squiglink share links from the Android share sheet or by opening a Squiglink URL in the app. The importer tries the CrinGraph-style `data/` and `data_hp/` text-file locations and conventional L/R filenames.
- Editable target designer: bass shelf, ear-gain amount and centre, treble tilt and air shelf.
- Local curve library stored on-device.
- Draft ten-centre parametric EQ and 127-band GraphicEQ text exports.
- GitHub Actions builds a debug APK and runs unit tests on pushes and pull requests.

## Important data and accuracy notes

The included startup curves are explicitly synthetic demonstrations, not real IEM measurements. The target designer generates a mathematical target curve from the visible controls; it does not claim to reproduce the exact IEF Neutral 2023, Harman or any other published target. Import the actual target text file when exact published data is required.

Squiglink share import is compatible with the common CrinGraph file layout when an instance exposes its frequency-response files as text under `data/` or `data_hp/`. An instance with a private API, non-standard path, or access restrictions may not be importable by this first implementation. The importer does not bypass authentication or site access controls.

No upstream measurement database or branded assets are bundled. The graphing and curve-processing code in this repository is an independent native implementation. CrinGraph / Squiglink Lab were consulted for file naming and share-link compatibility concepts:
- https://github.com/mlochbaum/CrinGraph
- https://github.com/squiglink/lab

## Build

Open this directory as a Gradle project in Android Studio, or use a local Gradle 9.6 installation with JDK 21:

```bash
gradle testDebugUnitTest assembleDebug
```

The CI workflow installs Gradle 9.6.0 and Android SDK 36, then uploads `app-debug.apk` as the `squig-native-debug-apk` workflow artifact.

## License

Original source code in this repository is licensed under 0BSD. Third-party Android dependencies retain their own licences. No third-party measurement database is included.
