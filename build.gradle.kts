import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

buildscript {
    dependencies {
        constraints {
            // Kover brings 2.3.32, which has CVE-2026-84939; only the build uses it. Remove when Kover brings 2.3.35 or newer.
            classpath("org.freemarker:freemarker:2.3.35")
        }
    }
}

plugins {
    // the root project's build task (Kotlin/Wasm applies it to the root project as well)
    base
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.kover) apply false
}

// Code format (#108): ktlint for Kotlin, configured in .editorconfig; other text files only get the basics, their
// content is not reformatted. spotlessCheck is part of `./gradlew build`; `./gradlew spotlessApply` formats.
// Never touched: the test corpus, test inputs whose layout is the test (*.sql, .erm2), generated code, local folders.
spotless {
    val excluded = listOf("**/build/**", "**/.gradle/**", "**/.kotlin/**", "corpus/**", "testdata/**", "legacy/**")
    kotlin {
        target("**/*.kt")
        targetExclude(excluded)
        // as an explicit path, so that a change of the rules is an input of the task (and not served from the cache)
        ktlint(libs.versions.ktlint.get()).setEditorConfigPath(rootProject.file(".editorconfig").path)
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude(excluded)
        ktlint(libs.versions.ktlint.get()).setEditorConfigPath(rootProject.file(".editorconfig").path)
    }
    format("misc") {
        target(
            "**/*.md", "**/*.yml", "**/*.yaml", "**/*.properties", "**/*.json",
            ".gitignore", ".gitattributes", ".editorconfig",
        )
        targetExclude(excluded + listOf("**/node_modules/**", "kotlin-js-store/**"))
        trimTrailingWhitespace()
        endWithNewline()
        leadingTabsToSpaces(4)
    }
    // the hooks are LF everywhere (.gitattributes); Spotless assumes one line ending for all other files, which is CRLF
    // in a Windows checkout with core.autocrlf
    format("hooks") {
        target(".githooks/*")
        lineEndings = com.diffplug.spotless.LineEnding.UNIX
        trimTrailingWhitespace()
        endWithNewline()
        leadingTabsToSpaces(4)
    }
}

allprojects {
    group = "org.ermaster2"
    // version: from gradle.properties
}

// Git settings for every clone (#108): the hooks in .githooks (commit messages name their issue) and git blame
// without the reformatting commits (.git-blame-ignore-revs). The build sets them once; nothing happens outside a git
// checkout or in CI.
val installGitHooks = tasks.register("installGitHooks") {
    description = "Activates the git hooks in .githooks and the ignore list of git blame."
    val root = rootDir
    val inCi = System.getenv("CI") != null
    onlyIf { !inCi && root.resolve(".git").exists() }
    doLast {
        fun git(vararg args: String): Pair<Int, String> {
            val process = ProcessBuilder("git", *args).directory(root).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText().trim()
            return process.waitFor() to output
        }
        fun setting(key: String, value: String) {
            if (git("config", "--local", "--get", key).second == value) return
            val (exit, output) = git("config", "--local", key, value)
            if (exit == 0) logger.lifecycle("git config $key = $value") else logger.warn("Could not run git config $key $value: $output")
        }
        setting("core.hooksPath", ".githooks")
        if (root.resolve(".git-blame-ignore-revs").exists()) setting("blame.ignoreRevsFile", ".git-blame-ignore-revs")
    }
}

// `./gradlew build` runs the build task of every project, so the root project's own one activates the hooks
tasks.named("build") { dependsOn(installGitHooks) }

// Test coverage (#56): `./gradlew coverageReport -Pcoverage` runs the tests of `build` and writes the HTML report to
// build/reports/kover/html and a table per module to build/reports/kover/summary.md. Only with the property, because
// Kover changes how every test runs. The tests in database servers do not count, so the importers for servers look bad.
if (providers.gradleProperty("coverage").isPresent) {
    apply(plugin = "org.jetbrains.kotlinx.kover")
    extensions.configure<KoverProjectExtension> {
        merge {
            // Without the projects that hold no code: Kover refuses :dialect beside :core:dialect (same group and name).
            // The web editor is tested in browsers, where Kover cannot measure.
            subprojects { it.path !in setOf(":core", ":dialect", ":web", ":web-test") }
            sources { excludedSourceSets.add("testFixtures") }
        }
        // generated at build time: the text catalog and the embedded dialect configurations
        reports { filters { excludes { classes("org.ermaster2.model.Txt", "org.ermaster2.model.Txt$*", "org.ermaster2.dialect.DialectSources") } } }
    }
    tasks.register("coverageReport") {
        group = "verification"
        description = "Measures the test coverage: HTML report and a table per module (needs -Pcoverage)."
        dependsOn("koverXmlReport", "koverHtmlReport")
        val root = rootDir
        val modules = subprojects.filter { it.projectDir.resolve("src").exists() }.associate { it.path.drop(1).replace(':', '/') to it.projectDir.resolve("src") }
        val reports = layout.buildDirectory.dir("reports/kover").get().asFile
        doLast {
            // the report knows packages and files, not modules
            val moduleOf = modules.flatMap { (module, src) ->
                src.walk().filter { it.extension == "kt" }.map { file ->
                    val pkg = file.useLines { lines -> lines.firstOrNull { it.startsWith("package ") } }?.removePrefix("package ")?.trim().orEmpty()
                    "${pkg.replace('.', '/')}/${file.name}" to module
                }
            }.toMap()
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            val files = factory.newDocumentBuilder().parse(reports.resolve("report.xml")).getElementsByTagName("sourcefile")
            val lines = sortedMapOf<String, Pair<Int, Int>>() // module → covered and all lines
            for (i in 0 until files.length) {
                val file = files.item(i) as org.w3c.dom.Element
                val name = "${(file.parentNode as org.w3c.dom.Element).getAttribute("name")}/${file.getAttribute("name")}"
                val module = moduleOf[name] ?: throw GradleException("Coverage: no source file for $name. Generated code belongs in the filter in build.gradle.kts.")
                val counters = file.getElementsByTagName("counter")
                for (c in 0 until counters.length) {
                    val counter = counters.item(c) as org.w3c.dom.Element
                    if (counter.getAttribute("type") != "LINE") continue
                    val covered = counter.getAttribute("covered").toInt()
                    val (oldCovered, oldAll) = lines[module] ?: (0 to 0)
                    lines[module] = (oldCovered + covered) to (oldAll + covered + counter.getAttribute("missed").toInt())
                }
            }
            check(lines.isNotEmpty()) { "The coverage report is empty." }
            fun row(name: String, value: Pair<Int, Int>) =
                "| $name | ${"%.1f".format(java.util.Locale.ROOT, 100.0 * value.first / value.second)} % | ${value.first} | ${value.second} |"
            val total = lines.values.sumOf { it.first } to lines.values.sumOf { it.second }
            val table = listOf("| Module | Lines covered | Covered | All |", "|---|---:|---:|---:|") +
                lines.map { (module, value) -> row("`$module`", value) } + row("**Total**", total)
            val summary = reports.resolve("summary.md")
            summary.writeText(
                "## Test coverage\n\n${table.joinToString("\n")}\n\n" +
                    "Without the tests in database servers (`databaseTest`), which are what mainly covers the importers for servers in " +
                    "`core/db-import`. The web editor is tested in browsers and not listed.\n",
            )
            logger.lifecycle(summary.readText())
            logger.lifecycle("Line by line: ${reports.resolve("html/index.html").relativeTo(root)}")
        }
    }
}

/** Whether a Docker daemon is likely reachable (needed by `databaseTest`). `File`, not Gradle's `file()`, which breaks the path of the Windows pipe. */
val dockerAvailable: Boolean = System.getenv("DOCKER_HOST") != null ||
    listOf("/var/run/docker.sock", "${System.getProperty("user.home")}/.docker/run/docker.sock", "\\\\.\\pipe\\docker_engine").any { File(it).exists() }

/**
 * The database tests with containers run one module after another: together (up to ten databases, four of them heavy)
 * they need more memory than Docker has on a normal machine, and a server then fails to start (#89).
 */
abstract class DatabaseContainers : BuildService<BuildServiceParameters.None>

val databaseContainers = gradle.sharedServices.registerIfAbsent("databaseContainers", DatabaseContainers::class) { maxParallelUsages = 1 }

/** Modules whose `*DatabaseTest` classes need containers; they run in the task `databaseTest`, not in `build` (#144). */
val containerModules = setOf(":dialect:postgres", ":dialect:mysql", ":dialect:oracle", ":dialect:sqlserver")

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
        // input for the build cache besides the code
        inputs.dir(rootProject.file("corpus")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("corpus")
        // the queries of the website that read a schema, run by the database tests (#244)
        systemProperty("ermaster2.queries", rootProject.file("site/queries").absolutePath)
        inputs.dir(rootProject.file("site/queries")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("queries")
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }

    // The tests in real servers take most of the time and rarely depend on a change, so they have a task of their own:
    // `./gradlew :dialect:oracle:databaseTest`, for all databases `./gradlew databaseTest`; the newest version of each, or
    // every one with -PdatabaseVersions=all. Which ones a change affects: .github/affected.sh (#144).
    if (path in containerModules) {
        plugins.withId("org.jetbrains.kotlin.multiplatform") {
            val containerTests = "**/*DatabaseTest*"
            afterEvaluate {
                val jvmTest = tasks.named<Test>("jvmTest") { exclude(containerTests) }
                // the compiled tests, not the classpath of the task jvmTest, which would run it first
                val tests = extensions.getByType<KotlinMultiplatformExtension>().targets.getByName("jvm").compilations.getByName("test")
                tasks.register<Test>("databaseTest") {
                    group = "verification"
                    description = "Runs the generated SQL in real database servers (Docker); -PdatabaseVersions=all for every version."
                    testClassesDirs = tests.output.classesDirs
                    classpath = tests.output.allOutputs + tests.runtimeDependencyFiles!!
                    javaLauncher = jvmTest.flatMap { it.javaLauncher }
                    include(containerTests)
                    usesService(databaseContainers)
                    systemProperty("ermaster2.databaseVersions", providers.gradleProperty("databaseVersions").getOrElse("newest"))
                    val docker = dockerAvailable
                    // the count, so that the log shows that the tests really ran
                    val name = path
                    afterSuite(
                        KotlinClosure2<TestDescriptor, TestResult, Unit>({ suite, result ->
                            if (suite.parent == null) logger.lifecycle("$name: ${result.testCount} tests, ${result.failedTestCount} failed, ${result.skippedTestCount} skipped")
                        }),
                    )
                    doFirst { if (!docker) throw GradleException("The database tests need Docker, which is not running.") }
                }
            }
        }
    }
}
