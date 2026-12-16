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
    implementation(project(":core:format"))
    implementation(project(":dialect:all"))
    // view columns from the query (JSqlParser, JVM only)
    implementation(project(":dialect:postgres"))
    implementation(project(":render"))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.compose.ui.test)
}

compose.desktop {
    application {
        mainClass = "org.ermaster2.app.MainKt"
        jvmArgs += "--enable-native-access=ALL-UNNAMED"

        // Build packages with a lean Temurin JDK, independent of the locally installed JDK
        javaHome = javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
            vendor = JvmVendorSpec.ADOPTIUM
        }.get().metadata.installationPath.asFile.absolutePath

        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Rpm, TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg)
            packageName = "ermaster2"
            packageVersion = "0.1.0"
            description = "ER-Diagramm-Editor"
            // For JDBC (reverse engineering) and XML (.erm import)
            modules("java.sql", "java.xml")

            linux {
                shortcut = true
                iconFile = project.file("icons/ermaster2.png")
                menuGroup = "Development"
                appCategory = "devel"
            }
            windows { menu = true; shortcut = true; perUserInstall = true; iconFile = project.file("icons/ermaster2.ico") }
        }
    }
}

// jpackage replaces the icon with its default when building .deb/.rpm from the app image, despite --icon.
// Files in --resource-dir take precedence: app/icons contains ermaster2.png (Linux) and ermaster2.ico (Windows).
tasks.withType<AbstractJPackageTask>().configureEach {
    if (name.startsWith("package") && !name.contains("Distribution")) {
        freeArgs.addAll("--resource-dir", project.file("icons").absolutePath)
    }
}
