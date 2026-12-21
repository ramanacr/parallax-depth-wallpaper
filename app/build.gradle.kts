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
    // Intentionally dependency-free for step 1: the wallpaper uses only the
    // Android framework (WallpaperService, GLES20, SensorManager).
}
