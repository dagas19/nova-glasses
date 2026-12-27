plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    jvmToolchain(libs.versions.java.get().toInt())
}

application {
    mainClass = "io.github.dagas19.glasses.hub.MainKt"
    applicationDefaultJvmArgs = listOf("-Dorg.slf4j.simpleLogger.defaultLogLevel=warn")
}

dependencies {
    implementation(project(":core"))
    implementation(project(":net"))
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.tls.certificates)
    runtimeOnly(libs.slf4j.simple)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.junit)
    testImplementation(libs.ktor.server.test)
}

tasks.processResources {
    from("web") { into("web") }
    from("../testdata/engine/at-the-table.jsonl") { into("sample") }
}

// The hub looks for the .env file in the project's folder.
tasks.named<JavaExec>("run") {
    workingDir = rootDir
}

tasks.test {
    inputs.file("../cli/nova")
}
