import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:edit"))
    implementation(project(":core:erm-import"))
    implementation(project(":core:db-import"))
    implementation(project(":core:format"))
    implementation(project(":dialect:all"))
    implementation(project(":render"))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    // MCP server for AI clients (Settings → AI interface), local only
    implementation(project(":core:ai-ops"))
    implementation(project(":mcp"))
    // the second launcher, ermaster2-cli
    runtimeOnly(project(":cli"))
    implementation(libs.mcp.kotlin.sdk.server)
    implementation(libs.ktor.server.cio)
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.sqlite.jdbc)
    testImplementation(project(":cli"))
}

compose.desktop {
    application {
        mainClass = "org.ermaster2.app.MainKt"
        jvmArgs += "--enable-native-access=ALL-UNNAMED"
        // driver downloads go through the proxy of the system, if there is one
        jvmArgs += "-Djava.net.useSystemProxies=true"
        // shown in Hilfe → Über ERMaster2
        jvmArgs += "-Dermaster2.version=${project.version}"

        // Build packages with a lean Temurin JDK, independent of the locally installed JDK
        javaHome = javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
            vendor = JvmVendorSpec.ADOPTIUM
        }.get().metadata.installationPath.asFile.absolutePath

        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Rpm, TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg)
            packageName = "ermaster2"
            packageVersion = project.version.toString()
            description = "ER-Diagramm-Editor"
            // JDBC (database import; drivers are fetched when needed over java.net.http) and XML (.erm import)
            modules("java.sql", "java.xml", "java.net.http")
            // LICENSE and THIRD-PARTY-NOTICES.md travel with the packages (app resources folder, e.g. lib/app/resources)
            appResourcesRootDir = layout.buildDirectory.dir("app-resources")
            // A double click opens the model (#5). Not .erm: that is import only and may belong to Eclipse.
            // On macOS the file arrives as an event (SystemOpen.kt), elsewhere as the first argument.
            // No icon for macOS here: Compose would copy it into the app after signing it and break the signature; without one,
            // the files get the app's icon.
            fileAssociation(
                "application/x-ermaster2", "erm2", "ERMaster2 model",
                project.file("icons/ermaster2.png"), project.file("icons/ermaster2.ico"),
            )

            linux {
                shortcut = true
                iconFile = project.file("icons/ermaster2.png")
                menuGroup = "Development"
                appCategory = "devel"
            }
            windows {
                menu = true; shortcut = true; perUserInstall = true; iconFile = project.file("icons/ermaster2.ico")
                // must never change: lets a newer .msi replace an installed older version
                upgradeUuid = "7b87e530-8e39-4cd6-8325-8369fe38bcb8"
            }
            macOS {
                bundleID = "org.ermaster2"
                iconFile = project.file("icons/ermaster2.icns")
                appCategory = "public.app-category.developer-tools"
            }
        }
    }
}

// The license texts are also packed into the jar, for the "About" dialog
tasks.processResources {
    from(rootProject.files("LICENSE", "THIRD-PARTY-NOTICES.md")) { into("legal") }
}
tasks.test {
    systemProperty("ermaster2.version", project.version.toString())
    // the sample models are input for the build cache besides the code
    inputs.dir(rootProject.file("samples")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("samples")
    // settings in memory, so that tests neither read nor change those of the user
    systemProperty("java.util.prefs.PreferencesFactory", "org.ermaster2.app.MemoryPreferences")
}

// The license texts go into every package: copied into the "common" folder of the app resources.
val copyLicenses = tasks.register<Sync>("copyLicenses") {
    from(rootProject.file("LICENSE"), rootProject.file("THIRD-PARTY-NOTICES.md"))
    into(layout.buildDirectory.dir("app-resources/common"))
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyLicenses) }

// The command line gets a launcher of its own, ermaster2-cli (#83): on Windows the app's launcher is a GUI program and
// prints nothing in a terminal. Compose has no setting for it; the packages are built from this app image.
tasks.withType<AbstractJPackageTask>().configureEach {
    if (targetFormat == TargetFormat.AppImage) {
        val launcher = project.file("launchers/ermaster2-cli.properties")
        inputs.file(launcher)
        freeArgs.addAll("--add-launcher", "ermaster2-cli=${launcher.absolutePath}")
        val image = destinationDir
        val os = System.getProperty("os.name").lowercase()
        doLast {
            fun edit(name: String, change: (String) -> String) {
                val file = image.get().asFile.walk().single { it.name == name }
                val old = file.readText()
                file.writeText(change(old).also { check(it != old) { "$file is not as expected, see the comment in app/build.gradle.kts" } })
            }
            // A launcher on Windows starts itself a second time and loses the double quotes of the arguments on the way
            // ("\"my col\" text"); jpackage only offers the setting against it in the launcher's configuration.
            if ("windows" in os) edit("ermaster2-cli.cfg") { it.replaceFirst("[Application]", "[Application]\nwin.norestart=true") }
            // The installers would give every launcher listed here a menu entry and a desktop shortcut, whatever its
            // properties say. The program stays in the image. Not on macOS: no shortcuts there, and the image is signed.
            if ("mac" !in os) edit(".jpackage.xml") { it.replace(Regex("\\s*<add-launcher name=\"ermaster2-cli\".*?</add-launcher>", RegexOption.DOT_MATCHES_ALL), "") }
        }
    }
}

// jpackage replaces the icon with its default when building .deb/.rpm from the app image, despite --icon.
// Files in --resource-dir take precedence: app/icons contains ermaster2.png (Linux) and ermaster2.ico (Windows), and
// ermaster2.desktop: jpackage's template with "%f", without which not every Linux desktop passes the file on (#5).
tasks.withType<AbstractJPackageTask>().configureEach {
    if (name.startsWith("package") && !name.contains("Distribution")) {
        inputs.dir(project.file("icons"))
        freeArgs.addAll("--resource-dir", project.file("icons").absolutePath)
    }
}
