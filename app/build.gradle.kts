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
    implementation(libs.mcp.kotlin.sdk.server)
    implementation(libs.ktor.server.cio)
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.sqlite.jdbc)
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
                appCategory = "public.app-category.developer-tools"
            }
        }
    }
}

// The license texts are also packed into the jar, for the "About" dialog
tasks.processResources {
    from(rootProject.files("LICENSE", "THIRD-PARTY-NOTICES.md")) { into("legal") }
}
tasks.test { systemProperty("ermaster2.version", project.version.toString()) }

// The license texts go into every package: copied into the "common" folder of the app resources.
val copyLicenses = tasks.register<Sync>("copyLicenses") {
    from(rootProject.file("LICENSE"), rootProject.file("THIRD-PARTY-NOTICES.md"))
    into(layout.buildDirectory.dir("app-resources/common"))
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyLicenses) }

// jpackage replaces the icon with its default when building .deb/.rpm from the app image, despite --icon.
// Files in --resource-dir take precedence: app/icons contains ermaster2.png (Linux) and ermaster2.ico (Windows).
tasks.withType<AbstractJPackageTask>().configureEach {
    if (name.startsWith("package") && !name.contains("Distribution")) {
        freeArgs.addAll("--resource-dir", project.file("icons").absolutePath)
    }
}
