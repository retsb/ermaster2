rootProject.name = "ermaster2"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

plugins {
    // Lädt bei Bedarf passende JDKs herunter (z. B. Temurin für die Pakete)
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
    ":core:erm-import",
    ":core:format",
    ":dialect:postgres",
    ":render",
    ":app",
)
