plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "com.chesscoach.armocrbench"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.chesscoach.armocrbench"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "1.0-diagnostic"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    packaging { jniLibs { keepDebugSymbols += "**/*.so" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(files("libs/opencv-4.5.3.0.aar"))
    implementation(files("libs/onnxruntime-android-1.21.1.aar"))
}
