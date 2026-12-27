import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing comes from keystore.properties (local, git-ignored) or, in CI,
// from environment variables filled from repository secrets. Without either,
// the release build is simply left unsigned.
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signing(key: String, env: String): String? =
    keystoreProps.getProperty(key) ?: System.getenv(env)?.takeIf { it.isNotBlank() }
val releaseStoreFile = signing("storeFile", "SIGNING_STORE_FILE")

android {
    namespace = "com.ramanacr.parallaxdepth"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ramanacr.parallaxdepth"
        minSdk = 26
        // Google Play requires API 36 for new apps and updates from 31 Aug 2026.
        targetSdk = 36
        versionCode = 13
        versionName = "2.6.1"
    }

    signingConfigs {
        // A fixed key for test (debug) builds, so each new build installs over the last one
        // and keeps your scenes. It is only for testing and is not secret; Play builds use
        // the upload key below.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = signing("storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = signing("keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = signing("keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseStoreFile != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    // Where the app is published. The code that differs is in src/play and src/fdroid.
    flavorDimensions += "store"
    productFlavors {
        create("play") {
            dimension = "store"
            isDefault = true
            // The Play release leaves out the sponsor link (Play payments policy).
            buildConfigField("boolean", "SHOW_SPONSOR", "DEBUG")
        }
        // Only free software: no ML Kit or Google Play services. See docs/FDROID.md.
        create("fdroid") {
            dimension = "store"
            buildConfigField("boolean", "SHOW_SPONSOR", "true")
            // Leaves out 32-bit x86 (almost no phones), which would add 6.6 MB.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        }
    }

    // F-Droid rejects APKs with this block: it is encrypted so that only Google can read it.
    dependenciesInfo {
        includeInApk = false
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
        // Framework classes used in plain JVM tests return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }

    // Layer images are already compressed PNGs.
    androidResources {
        noCompress += "png"
    }
}

dependencies {
    // On-device subject cut-out for the user's own photos (model delivered by Google Play services).
    // Play build only: it isn't free software. The F-Droid build runs a bundled model on LiteRT.
    "playImplementation"("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    // On-device depth maps (Depth Anything V2 Small; the model is downloaded on first use).
    // LiteRT: the TensorFlow Lite runtime under its new name (same org.tensorflow.lite API).
    // Stay on 1.x: litert 2.x pulls in Google Play's ai-delivery library, which F-Droid rejects.
    implementation("com.google.ai.edge.litert:litert:1.4.2")

    // UI: Jetpack Compose (Material 3).
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Unit tests on the JVM. org.json's Android stub doesn't work there, so use the real one.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
