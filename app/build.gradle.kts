plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.infiniteloopinc.specidex"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.infiniteloopinc.specidex"
        minSdk = 26
        targetSdk = 35
        // CI passes the run number so every build can install over the previous one.
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = "0.1.${System.getenv("VERSION_CODE") ?: "0"}"
        // The phone test runs on a virtual phone with a PC processor and sets ABIS=x86_64.
        ndk { abiFilters += (System.getenv("ABIS") ?: "arm64-v8a,armeabi-v7a").split(",") }
    }

    signingConfigs {
        // A fixed development key, so updates install over older builds.
        // Replace with a private key (kept out of the repo) before publishing on Google Play.
        create("dev") {
            storeFile = rootProject.file("keystore/specidex-dev.jks")
            storePassword = "specidex"
            keyAlias = "specidex"
            keyPassword = "specidex"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("dev")
        }
        debug {
            signingConfig = signingConfigs.getByName("dev")
        }
    }

    androidResources {
        noCompress += listOf("tflite", "onnx", "bin")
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
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
}
