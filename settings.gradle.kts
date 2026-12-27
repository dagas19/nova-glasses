import java.util.Properties

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "glasses-app"
include(":core", ":net", ":hub")

/** The same three places where the Android plugin looks. */
fun androidKitFound(): Boolean {
    val local = Properties()
    file("local.properties").takeIf { it.isFile }?.inputStream()?.use(local::load)
    return listOfNotNull(local.getProperty("sdk.dir"), System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"))
        .any { it.isNotBlank() && File(it).isDirectory }
}

if (androidKitFound()) {
    include(":glasses")
} else {
    println("No Android kit found: building without the glasses app.")
}
