plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.dagas19.glasses.probe"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.dagas19.glasses.probe"
        minSdk = 31
        targetSdk = 28
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        // Pages read the clock; in tests it may stand still.
        unitTests.isReturnDefaultValues = true
    }
    lint {
        // Target 28 is chosen: from 29 on an app may not switch Wi-Fi on.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
