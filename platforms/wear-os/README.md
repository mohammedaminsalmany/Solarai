# Solar for Wear OS 1.0.0

Native **Wear OS 3+** app in **Kotlin + Compose for Wear OS** (Compose Foundation/Material/Navigation, Wear Tiles, Complications).

- Package `app.solar.wear` · versionCode 1 · versionName 1.0.0
- minSdk 30 · targetSdk 35 · compileSdk 35
- Standalone app (`com.google.android.wearable.standalone = true`), Tile service + SHORT_TEXT / SMALL_IMAGE complication
- Permissions: INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO, VIBRATE

## Layout

```
app/src/main/java/app/solar/wear/    # MainActivity, SolarBrain (prompt + routes), engines (AI, weather, markets, news, voice, TTS), screens, Tile, Complication
app/src/main/res/                    # watch face previews, icons, strings, XML security config
app/src/test/java/app/solar/wear/    # unit tests (SolarWearUnitTest, optional SolarAiLiveTest)
build.gradle.kts · settings.gradle.kts · gradle.properties · app/build.gradle.kts
```

## Build

Requirements: JDK 17, Android SDK 35, Gradle 8.9 (AGP 8.7.3, Kotlin 2.0.21).

```bash
gradle wrapper --gradle-version 8.9        # once (no wrapper is committed)
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew --no-daemon assembleRelease      # → app/build/outputs/apk/release/
./gradlew --no-daemon bundleRelease        # → Play .aab
./gradlew --no-daemon testDebugUnitTest    # unit tests
```

Release signing uses the same environment variables as the other Android builds — see `platforms/android/README.md` (`SOLAR_KEYSTORE_FILE`, `SOLAR_KEYSTORE_PASSWORD`, `SOLAR_KEY_ALIAS`, `SOLAR_KEY_PASSWORD`). Without them the release output is unsigned.

Prebuilt binaries: `Solar-WearOS-1.0.0.apk` and `Solar-WearOS-1.0.0.aab` on the GitHub Releases page.
