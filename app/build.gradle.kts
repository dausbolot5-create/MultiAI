plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.musefid.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.multiai.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 18
        versionName = "1.0"
    }
    signingConfigs {
        getByName("debug") {
            val ks = file("musefid.jks")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "musefid123"
                keyAlias = "musefid"
                keyPassword = "musefid123"
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.webkit:webkit:1.12.1")
}
