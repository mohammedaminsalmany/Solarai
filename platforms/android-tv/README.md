# Solar for Android TV & Google TV 1.0.0

Native **Android TV / Google TV** app in **Kotlin + Jetpack Compose for TV** (`androidx.tv`: TvLazyRow, TvLazyColumn, TvLazyVerticalGrid, TV Material).

- Package `app.solar.tv` · versionCode 1 · versionName 1.0.0
- minSdk 26 (Android TV 8.0+) · targetSdk 35 · compileSdk 35
- Landscape, D-pad-first 10-foot UI (focus ring, overscan margins, 8-tab rail), 320×180 TV banner
- `android.software.leanback` required, touchscreen not required
- Permissions: INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO
- Lightweight: Kotlin/Compose for TV + OkHttp + Coroutines only (APK ≈ 6.3 MB)

## Layout

```
app/src/main/java/app/solar/tv/      # MainActivity, SolarBrain, AI cascade / weather / markets / news / search engines, TV screens
app/src/main/res/                    # TV banner, icons, strings, XML security config
app/src/test/java/app/solar/tv/      # unit tests (SolarTvUnitTest, optional SolarAiLiveTest)
build.gradle.kts · settings.gradle.kts · gradle.properties · app/build.gradle.kts
```

## Build

Requirements: JDK 17, Android SDK 35, Gradle 8.9 (AGP 8.7.3, Kotlin 2.0.21).

```bash
gradle wrapper --gradle-version 8.9
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew --no-daemon assembleRelease
./gradlew --no-daemon bundleRelease
./gradlew --no-daemon testDebugUnitTest
```

Release signing uses the same environment variables as the other Android builds — see `platforms/android/README.md`. Without them the release output is unsigned.

Prebuilt binaries: `Solar-TV-1.0.0.apk` and `Solar-TV-1.0.0.aab` on the GitHub Releases page.
