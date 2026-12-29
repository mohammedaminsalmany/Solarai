plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.solar.wear"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.solar.wear"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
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
            // Unminified release (same policy as Solar Android 3.4.7): R8 cannot run in the
            // constrained build sandbox and keeps Tile/Complication protobuf reflection safe.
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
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
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Wear OS: Compose for Wear OS (Material + Foundation + SwipeDismissable nav), Tiles, Complications.
    implementation("androidx.wear.compose:compose-foundation:1.4.1")
    implementation("androidx.wear.compose:compose-material:1.4.1")
    implementation("androidx.wear.compose:compose-navigation:1.4.1")
    implementation("androidx.wear.tiles:tiles:1.4.0")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("androidx.wear.protolayout:protolayout-material:1.2.1")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
