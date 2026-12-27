import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val appId = "io.github.dagas19.glasses"

/** Written by the hub, only for the owner's own app. Without it the app says "Not linked yet". */
val pairing = Properties().apply {
    rootProject.file("pairing.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}
val pairingNames = listOf("addresses", "port", "hubKeySha256", "id", "key")
check(pairing.isEmpty || pairingNames.all { !pairing.getProperty(it).isNullOrBlank() }) {
    "pairing.properties needs $pairingNames"
}

android {
    namespace = appId
    compileSdk = libs.versions.android.compile.get().toInt()

    defaultConfig {
        applicationId = appId
        minSdk = libs.versions.android.min.get().toInt()
        targetSdk = libs.versions.android.target.get().toInt()
        versionCode = 3
        versionName = "0.3.0"
    }

    // Android opens a font only as an asset, so it comes from core that way and not a second time as a resource.
    sourceSets["main"].assets.srcDir("../core/src/main/resources")
    packaging.resources.excludes += "font/**"

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        // Only the debug app carries the key, so a release that is given to others never does.
        configureEach {
            for (name in pairingNames) {
                val field = "PAIRING_" + name.replace(Regex("[A-Z]"), "_$0").uppercase()
                val value = if (isDebuggable) pairing.getProperty(name).orEmpty().trim() else ""
                buildConfigField("String", field, "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
            }
        }
    }

    lint {
        // Target 28 is chosen: from 29 on an app may not switch Wi-Fi on.
        disable += "ExpiredTargetSdkVersion"
    }
}

kotlin {
    jvmToolchain(libs.versions.java.get().toInt())
}

dependencies {
    implementation(project(":core"))
    implementation(project(":net"))
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.junit)
}
