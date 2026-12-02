plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.fischmacro"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.fischmacro"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += "arm64-v8a" }   // only the Pixel's CPU: keeps the text-recognition model small
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { it.maxHeapSize = "1g" }
    }
}

dependencies {
    // On-device text recognition (bundled model, works offline): reads the rod name in the hotbar.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Laptop-only simulation tests (app/src/test): run the real SHAKE detector on screenshots.
    testImplementation("junit:junit:4.13.2")
}
