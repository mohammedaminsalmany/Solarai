plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.darlex.workspace"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.darlex.workspace"
        minSdk = 26
        targetSdk = 35
        versionCode = 84
        versionName = "3.4.7"
        // v3.4.7 — universal installation file: bundle native libraries (ML Kit, CameraX,
        // graphics path) for all four Android ABIs so Solar installs and runs on 64-bit and
        // 32-bit phones, tablets, Chromebooks and emulators. The .aab lets Google Play serve
        // only each device's own ABI.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        }
    }

    // Release signing is read from environment variables — no keystore or password lives in this repo.
    //   SOLAR_KEYSTORE_FILE      path to your .jks / .keystore
    //   SOLAR_KEYSTORE_PASSWORD  keystore password
    //   SOLAR_KEY_ALIAS          key alias (default: solar)
    //   SOLAR_KEY_PASSWORD       key password (defaults to the keystore password)
    // When SOLAR_KEYSTORE_FILE is not set, `assembleRelease` produces an unsigned APK/AAB.
    signingConfigs {
        create("release") {
            val storePath = System.getenv("SOLAR_KEYSTORE_FILE")
            if (!storePath.isNullOrBlank()) {
                storeFile = file(storePath)
                storePassword = System.getenv("SOLAR_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SOLAR_KEY_ALIAS") ?: "solar"
                keyPassword = System.getenv("SOLAR_KEY_PASSWORD") ?: System.getenv("SOLAR_KEYSTORE_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (System.getenv("SOLAR_KEYSTORE_FILE").isNullOrBlank()) null else signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // v3.4.0 — compress the large ML Kit native libraries inside the APK (extracted at
        // install time) instead of storing them raw — roughly halves the download size.
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE"
            excludes += "/META-INF/LICENSE.txt"
            excludes += "/META-INF/NOTICE"
            excludes += "/META-INF/NOTICE.txt"
            excludes += "/META-INF/INDEX.LIST"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // v2.5.5 — tiny pure-Android SVG renderer (~150 KB, zero WebView) for the in-app generated
    // image preview and the 1024 px JPG export over a white background.
    implementation("com.caverock:androidsvg-aar:1.4")
    // v2.7.2 — CameraX powers Solar's custom in-app camera screen (ui/InAppCameraScreen.kt):
    // PreviewView viewfinder, ImageCapture JPEG capture, lifecycle binding. No OS camera intent.
    // v2.7.3 — configured explicitly (DarlexApp : CameraXConfig.Provider + CameraEngineConfig)
    // so camera startup never depends on manifest meta-data reflection; release stays unminified.
    // v2.8.0 — device connection (call, SMS, call log, contacts, calendar, alarm/timer, battery,
    // open app, flashlight) + the new animated device phone header icon.
    // v2.9.1 — Full-screen Settings + all Settings sub-pages, standalone Data management hidden
    // behind advancedUnlocked (80s Export Settings hold kept in Data controls & Storage & data),
    // and five new real local systems: Devices, Shopping, Wallet, Archived chats, Storage & data.
    // v2.9.0 — Settings sections + 11 real systems: Connectors, Permissions (runtime status +
    // action approval), Messaging channels (SMS/phone/email draft), Notifications (local reply
    // alerts, POST_NOTIFICATIONS requested only on toggle), Browser (auto search, page reader,
    // max pages, JS rendering, reader cache), Voice subpage, App lock (salted SHA-256 PIN hash,
    // timeout, device screen lock, keypad overlay), Data controls, Report an issue, Help &
    // support and Legal info. 80-second Export Settings hold and hidden advanced cards unchanged.
    // v2.8.1 — English-only UI + ASCII Western digits (Locale.US + LTR lock, settings.lang = "en"
    // while advanced settings stay locked), Voice settings card hidden behind advancedUnlocked,
    // and the new animated listening header icon (cupped hands + sound waves) while in-app
    // voice-to-text is listening.
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    // v3.4.0 — bundled on-device vision suite (VisionEngine.kt, all models inside the APK):
    // OCR text recognition, image labeling, object detection, barcode/QR scanning and
    // privacy-safe face detection. All run offline in parallel with per-detector timeouts.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:object-detection:17.0.2")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:face-detection:16.1.7")
    // v3.4.0 — real PDF text extraction (compressed object streams, CID fonts, page counts) for
    // FileIntelligenceAndroid.kt. BouncyCastle is excluded (only needed for public-key PDF
    // decryption, +9 MB of dex); encrypted PDFs are reported honestly as password-protected.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0") {
        exclude(group = "org.bouncycastle")
    }
    // v3.4.0 — EXIF orientation + camera tag reading for high-resolution image preprocessing.
    implementation("androidx.exifinterface:exifinterface:1.3.2")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
