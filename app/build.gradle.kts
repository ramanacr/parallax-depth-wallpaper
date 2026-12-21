plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ramanacr.parallaxdepth"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ramanacr.parallaxdepth"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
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
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
}
