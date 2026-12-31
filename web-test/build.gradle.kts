import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// The web editor in real browsers (#227): Playwright opens the page that `:web:wasmJsBrowserDistribution` builds.
dependencies {
    testImplementation(project(":core:model"))
    testImplementation(project(":core:format"))
    testImplementation(project(":core:db-import"))
    testImplementation(libs.playwright)
}

// Needs browsers, which Playwright downloads (about 300 MB, once per version, into its own cache), so it is not part of `build`.
tasks.test { enabled = false }

abstract class BrowserInstall @Inject constructor(private val exec: ExecOperations) {
    fun run(classpath: FileCollection, java: String, withSystemLibraries: Boolean) {
        exec.javaexec {
            executable = java
            this.classpath = classpath
            mainClass = "com.microsoft.playwright.CLI"
            args("install", "--only-shell")
            if (withSystemLibraries) args("--with-deps")
            args("chromium", "firefox", "webkit")
        }
    }
}

tasks.register<Test>("browserTest") {
    group = "verification"
    description = "Tests the built web editor in Chromium, Firefox and WebKit (downloads them the first time)."
    val tests = sourceSets.test.get()
    testClassesDirs = tests.output.classesDirs
    classpath = tests.runtimeClasspath
    javaLauncher = tasks.test.flatMap { it.javaLauncher }

    val page = rootProject.layout.projectDirectory.dir("web/build/dist/wasmJs/productionExecutable")
    dependsOn(":web:wasmJsBrowserDistribution")
    inputs.dir(page).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("page")
    systemProperty("ermaster2.page", page.asFile.absolutePath)
    inputs.dir(rootProject.layout.projectDirectory.dir("site")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("site")
    val shots = layout.buildDirectory.dir("test-output")
    outputs.dir(shots)
    systemProperty("ermaster2.shots", shots.get().asFile.absolutePath)
    testLogging { events("passed", "failed"); exceptionFormat = TestExceptionFormat.FULL }

    // the three browsers side by side, the tests of each one after another
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", "3")

    // here and not in a task of its own: a result from the build cache needs no browsers
    environment("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")
    val install = objects.newInstance<BrowserInstall>()
    val libraries = classpath
    val java = javaLauncher.map { it.executablePath.asFile.absolutePath }
    val ci = providers.environmentVariable("CI").orNull == "true"
    systemProperty("ermaster2.firefoxWindow", ci.toString())
    systemProperty("java.awt.headless", "true") // reading an image must not look for a screen
    doFirst {
        shots.get().asFile.listFiles()?.forEach { it.delete() } // those of an earlier run
        install.run(libraries, java.get(), ci)
    }
}
