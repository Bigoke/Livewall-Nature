plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Houtenhuiz Development Studio release signing.
// The key is never stored in this public repository: CI writes it from repository secrets.
val studioKeystore = System.getenv("HOUTENHUIZ_KEYSTORE") ?: "../signing/houtenhuiz-release.jks"
val studioStorePass = System.getenv("HOUTENHUIZ_STORE_PASSWORD") ?: ""
val studioKeyAlias = System.getenv("HOUTENHUIZ_KEY_ALIAS") ?: "houtenhuiz"
val studioKeyPass = System.getenv("HOUTENHUIZ_KEY_PASSWORD") ?: studioStorePass
val hasStudioKey = file(studioKeystore).exists() && studioStorePass.isNotEmpty()

android {
    namespace = "za.co.houtenhuiz.taxilive"
    compileSdk = 35

    defaultConfig {
        applicationId = "za.co.houtenhuiz.taxilive"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.3.0"
        resValue("string", "developer_name", "Houtenhuiz Development Studio")
    }

    signingConfigs {
        if (hasStudioKey) create("studio") {
            storeFile = file(studioKeystore)
            storePassword = studioStorePass
            keyAlias = studioKeyAlias
            keyPassword = studioKeyPass
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasStudioKey) signingConfigs.getByName("studio") else signingConfigs.getByName("debug")
        }
        debug {
            if (hasStudioKey) signingConfig = signingConfigs.getByName("studio")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}
