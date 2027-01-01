plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

android {
    namespace = "com.chesscoach.ocrdiagnostic"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.chesscoach.ocrdiagnostic"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "1.0-diagnostic"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    // Retain the exact verified AAR native bytes rather than silently stripping.
    packaging { jniLibs { keepDebugSymbols += "**/*.so" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Only the verified official ORT Android AAR staged into this temporary project.
    implementation(files("libs/onnxruntime-android-1.21.1.aar"))
}
