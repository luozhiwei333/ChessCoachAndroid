plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val isCiBuild = System.getenv("CI") == "true"
val signingStorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val signingStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val signingKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val signingKeyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: signingStorePassword

if (isCiBuild) {
    require(!signingStorePath.isNullOrBlank()) { "ANDROID_KEYSTORE_PATH is required for CI builds" }
    require(!signingStorePassword.isNullOrBlank()) { "ANDROID_KEYSTORE_PASSWORD is required for CI builds" }
    require(!signingKeyAlias.isNullOrBlank()) { "ANDROID_KEY_ALIAS is required for CI builds" }
    require(!signingKeyPassword.isNullOrBlank()) { "ANDROID_KEY_PASSWORD or ANDROID_KEYSTORE_PASSWORD is required for CI builds" }
    require(file(signingStorePath).isFile) { "Configured Android signing keystore file does not exist" }
}

android {
    namespace = "com.chesscoach"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.chesscoach"
        minSdk = 26
        targetSdk = 35
        versionCode = 25
        versionName = "0.4.21"
        // Target the arm64 Android phones used for on-device game capture;
        // avoid packaging unused x86/32-bit OCR native runtimes.
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        if (isCiBuild) {
            create("persistentDebug") {
                storeFile = file(signingStorePath!!)
                storePassword = signingStorePassword!!
                keyAlias = signingKeyAlias!!
                keyPassword = signingKeyPassword!!
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (isCiBuild) {
                signingConfig = signingConfigs.getByName("persistentDebug")
            }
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
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    // Official PaddleOCR Android SDK dependencies (PP-OCRv6 ONNX).
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.21.1")
    implementation("com.quickbirdstudios:opencv:4.5.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
