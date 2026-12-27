// All plugins are named here, so that every module gets them from the same class loader.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.application) apply false
}

val testdata = layout.projectDirectory.dir("testdata")

subprojects {
    tasks.withType<Test>().configureEach {
        inputs.dir(testdata).withPathSensitivity(PathSensitivity.RELATIVE)
        systemProperty("testdata", testdata.asFile.path)
    }
}
