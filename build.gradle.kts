import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

plugins {
    // the root project's build task (Kotlin/Wasm applies it to the root project as well)
    base
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.spotless)
}

// Code format (#108): ktlint for Kotlin, configured in .editorconfig; other text files only get the basics, their
// content is not reformatted. spotlessCheck is part of `./gradlew build`; `./gradlew spotlessApply` formats.
// Never touched: the test corpus, test inputs whose layout is the test (*.sql, .erm2), generated code, local folders.
spotless {
    val excluded = listOf("**/build/**", "**/.gradle/**", "**/.kotlin/**", "corpus/**", "testdata/**", "legacy/**")
    kotlin {
        target("**/*.kt")
        targetExclude(excluded)
        ktlint(libs.versions.ktlint.get())
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude(excluded)
        ktlint(libs.versions.ktlint.get())
    }
    format("misc") {
        target(
            "**/*.md", "**/*.yml", "**/*.yaml", "**/*.properties", "**/*.json",
            ".gitignore", ".gitattributes", ".editorconfig", ".githooks/*",
        )
        targetExclude(excluded + listOf("**/node_modules/**", "kotlin-js-store/**"))
        trimTrailingWhitespace()
        endWithNewline()
        leadingTabsToSpaces(4)
    }
}

allprojects {
    group = "org.ermaster2"
    // version: from gradle.properties
}

// The git hooks in .githooks (commit messages name their issue, #108) for every clone: the build points
// core.hooksPath there once; nothing happens outside a git checkout or in CI.
val installGitHooks = tasks.register("installGitHooks") {
    description = "Activates the git hooks in .githooks (core.hooksPath)."
    val root = rootDir
    val inCi = System.getenv("CI") != null
    onlyIf { !inCi && root.resolve(".git").exists() }
    doLast {
        fun git(vararg args: String): Pair<Int, String> {
            val process = ProcessBuilder("git", *args).directory(root).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText().trim()
            return process.waitFor() to output
        }
        if (git("config", "--local", "--get", "core.hooksPath").second != ".githooks") {
            val (exit, output) = git("config", "--local", "core.hooksPath", ".githooks")
            if (exit == 0) logger.lifecycle("git hooks activated: core.hooksPath = .githooks")
            else logger.warn("Could not activate the git hooks (git config core.hooksPath .githooks): $output")
        }
    }
}

// `./gradlew build` runs the build task of every project, so the root project's own one activates the hooks
tasks.named("build") { dependsOn(installGitHooks) }

/** Whether a Docker daemon is likely reachable (Testcontainers' database tests are skipped otherwise). */
val dockerAvailable: Boolean = System.getenv("DOCKER_HOST") != null ||
    listOf("/var/run/docker.sock", "${System.getProperty("user.home")}/.docker/run/docker.sock", "\\\\.\\pipe\\docker_engine").any { file(it).exists() }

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
        // the test corpus (checked in)
        systemProperty("ermaster2.corpus", rootProject.file("corpus").absolutePath)
        // inputs for the build cache besides the code: the corpus and whether Docker is there (the database tests
        // are skipped without it), so that no skip is reused
        inputs.dir(rootProject.file("corpus")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("corpus")
        inputs.property("dockerAvailable", dockerAvailable)
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }
}
