plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val appVersionName = (project.findProperty("appVersionName") as String?)?.trim().takeUnless { it.isNullOrEmpty() } ?: "1.0.0"
val appVersionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 100

android {
    namespace = "com.oryvex.oryvexpulse"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.oryvex.oryvexpulse"
        // Android 7.0 Nougat (API 24) through Android 15 (API 35)
        minSdk = 24
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        create("release") {
            val ks = file("oryvex-release.jks")
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("ORYVEX_KS_PASS") ?: "oryvex-android-release"
                keyAlias = System.getenv("ORYVEX_KS_ALIAS") ?: "oryvex"
                keyPassword = System.getenv("ORYVEX_KS_KEY_PASS") ?: "oryvex-android-release"
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (file("oryvex-release.jks").exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
