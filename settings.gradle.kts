rootProject.name = "ermaster2"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

plugins {
    // Downloads matching JDKs on demand (e.g. Temurin for the packages)
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

include(
    ":core:model",
    ":core:edit",
    ":core:ai-ops",
    ":core:erm-import",
    ":core:db-import",
    ":core:dialect",
    ":core:format",
    ":dialect:postgres",
    ":dialect:sqlite",
    ":dialect:mysql",
    ":dialect:h2",
    ":dialect:oracle",
    ":dialect:sqlserver",
    ":dialect:all",
    ":render",
    ":ui",
    ":mcp",
    ":cli",
    ":app",
    ":web",
    ":web-test",
)
