import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose) apply false
}

allprojects {
    group = "org.ermaster2"
    // version: from gradle.properties
}

// Common settings for all Kotlin modules: JVM modules and the JVM part of multiplatform modules
subprojects {
    val libs = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")

    fun Project.junit(prefix: String) = dependencies {
        "${prefix}Implementation"(platform(libs.findLibrary("junit-bom").get()))
        "${prefix}Implementation"(libs.findLibrary("junit-jupiter").get())
        "${prefix}Implementation"(kotlin("test-junit5"))
        "${prefix}RuntimeOnly"(libs.findLibrary("junit-platform-launcher").get())
    }

    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinJvmProjectExtension> { jvmToolchain(25) }
        junit("test")
    }
    // multiplatform modules (core, render, dialects, web): tests run on the JVM only
    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        extensions.configure<KotlinMultiplatformExtension> { jvmToolchain(25) }
        afterEvaluate { if (configurations.findByName("jvmTestImplementation") != null) junit("jvmTest") }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        jvmArgs("--enable-native-access=ALL-UNNAMED") // Skia loads native libraries
        // test data lives in the project root directory
        systemProperty("ermaster2.testdata", rootProject.file("testdata").absolutePath)
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }
}
