plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.bt3neon.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bt3neon.app"
        minSdk = 29
        targetSdk = 29 // 29: the engine and its files use the classic app folders; raise once everything is tested
        versionCode = 1
        versionName = "0.1.0"
        // 32-bit ARM only: the engine (port/tools/android32.py) is built for armeabi-v7a
        ndk { abiFilters += listOf("armeabi-v7a") }
    }

    signingConfigs {
        getByName("debug") {
            val ks = rootProject.file("debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // the engine is loaded from a file at a fixed address (src/main/cpp/loader.c): installed as files, not stripped
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libbt3.so"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
}
