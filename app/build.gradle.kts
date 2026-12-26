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
        versionCode = 10
        versionName = "2.4.0"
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
            // GitHub builds show the sponsor link; the Play build doesn't (Play payments policy).
            buildConfigField("boolean", "SHOW_SPONSOR", "true")
        }
        release {
            buildConfigField("boolean", "SHOW_SPONSOR", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseStoreFile != null) signingConfig = signingConfigs.getByName("release")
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
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
    // On-device depth maps (MiDaS v2.1 small; the model is downloaded on first use).
    // LiteRT: the TensorFlow Lite runtime under its new name (same org.tensorflow.lite API).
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
