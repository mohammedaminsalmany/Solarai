# Solar for Android 3.4.7 (Build 84)

Native **Kotlin + Jetpack Compose** Android app — package `app.darlex.workspace`, minSdk 26 (Android 8.0), targetSdk/compileSdk 35 (Android 15), all four ABIs (arm64-v8a, armeabi-v7a, x86, x86_64).

## Layout

```
app/src/main/java/app/darlex/workspace/    # app code (98 Kotlin files, Compose UI, engines, services, widgets)
app/src/main/res/                          # vector icons, themes, launcher mipmaps, XML rules
app/src/test/java/app/darlex/workspace/    # unit tests (JUnit)
app/build.gradle.kts                       # module config (versionCode 84, versionName 3.4.7)
build.gradle.kts · settings.gradle.kts · gradle.properties
```

## Build

Requirements: JDK 17, Android SDK Platform 35 + Build-Tools 35, Gradle 8.9 (AGP 8.7.3, Kotlin 2.0.21).

```bash
# from this directory
gradle wrapper --gradle-version 8.9   # once, creates ./gradlew (no wrapper is committed)
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew --no-daemon assembleRelease        # → app/build/outputs/apk/release/
./gradlew --no-daemon bundleRelease          # → app/build/outputs/bundle/release/ (Play .aab)
./gradlew --no-daemon testDebugUnitTest      # unit tests
```

## Release signing

**No keystore or password is stored in this repository.** `app/build.gradle.kts` reads the release signing material from environment variables:

| Variable | Meaning |
|---|---|
| `SOLAR_KEYSTORE_FILE` | path to your `.jks` / `.keystore` file |
| `SOLAR_KEYSTORE_PASSWORD` | keystore password |
| `SOLAR_KEY_ALIAS` | key alias (default `solar`) |
| `SOLAR_KEY_PASSWORD` | key password (defaults to the keystore password) |

When `SOLAR_KEYSTORE_FILE` is unset, `assembleRelease` / `bundleRelease` produce **unsigned** artifacts.

```bash
export SOLAR_KEYSTORE_FILE=/secure/path/release.jks
export SOLAR_KEYSTORE_PASSWORD=…  SOLAR_KEY_ALIAS=…  SOLAR_KEY_PASSWORD=…
./gradlew --no-daemon assembleRelease
```

## Notes

- The app uses the bundled ML Kit vision models, CameraX, OkHttp and PDFBox-Android (see `app/build.gradle.kts`).
- Legacy AI provider routes (including the `pollinations` free fallback entry in `AiClient.kt` / `Tools.kt`) are kept as-is from the shipped 3.4.7 source so the code matches the released build.
- Prebuilt binaries (`Solar-3.4.7.apk`, `Solar-3.4.7.aab`) are attached to the project's GitHub Releases.
