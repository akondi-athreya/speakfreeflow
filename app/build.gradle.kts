plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.freeflow.voiceime"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.freeflow.voiceime"
        minSdk = 24
        targetSdk = 34
        versionCode = 15
        versionName = "2.2.1"
        buildConfigField("String", "BUILD_STAMP", "\"2.2.1 (2026-12-18)\"")
        ndk {
            // Only 64-bit ARM: every phone sold in India since 2018.
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    androidResources {
        // Keep the model mmap-able instead of compressed.
        noCompress += listOf("ort")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
}

dependencies {
    // On-device speech recognition. Apache-2.0, ships prebuilt native libraries.
    implementation(files("libs/sherpa-onnx.aar"))
    // bzip2 + tar, for unpacking model archives on the device.
    implementation("org.apache.commons:commons-compress:1.26.2")
    // Material Design 3 for Views, plus AppCompat for the theme.
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
