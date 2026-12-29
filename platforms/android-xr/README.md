# Solar for Android XR 1.0.0

Native **Android XR** spatial app in **Kotlin + Jetpack Compose + Jetpack XR Compose 1.0.0-alpha10** (Subspace, SpatialPanel, Orbiter, LocalSpatialConfiguration).

- Package `app.solar.xr` · versionCode 1 · versionName 1.0.0
- minSdk 30 · targetSdk 35 · compileSdk 35
- ABIs: arm64-v8a (headsets) + x86_64 (Android XR Emulator)
- Permissions: INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO (plus `QUERY_ALL_PACKAGES`, merged from the transitive `androidx.xr.arcore` manifest — see note below)

> **Note for a Play submission:** the APK's manifest carries `QUERY_ALL_PACKAGES`, merged in from `androidx.xr.arcore:arcore-projected:1.0.0-alpha10`, not declared in this project's own manifest. It needs a Play declaration if kept, or can be stripped with `tools:node="remove"` if the XR runtime does not require it.

## Layout

```
app/src/main/java/app/solar/xr/      # SolarApp, MainActivity (spatial panels), SolarBrain, AI / weather / markets / news engines, spatial UI
app/src/main/res/                    # icons, strings, XML security config
app/src/test/java/app/solar/xr/      # unit tests (SolarXrUnitTest, optional SolarAiLiveTest)
build.gradle.kts · settings.gradle.kts · gradle.properties · app/build.gradle.kts
```

## Build

Requirements: JDK 17, Android SDK 35 with the Android XR SDK packages, Gradle 8.9 (AGP 8.7.3, Kotlin 2.0.21).

```bash
gradle wrapper --gradle-version 8.9
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew --no-daemon assembleRelease
./gradlew --no-daemon bundleRelease
./gradlew --no-daemon testDebugUnitTest
```

Release signing uses the same environment variables as the other Android builds — see `platforms/android/README.md`. Without them the release output is unsigned.

Prebuilt binaries: `Solar-XR-1.0.0.apk` and `Solar-XR-1.0.0.aab` on the GitHub Releases page.
