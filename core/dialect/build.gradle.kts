plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

/**
 * The configuration files in src/commonMain/dialects become string constants (DialectSources), so that the JVM and the
 * Wasm build read them the same way, without a resource mechanism.
 */
val generateDialectSources = tasks.register("generateDialectSources") {
    val input = layout.projectDirectory.dir("src/commonMain/dialects")
    val output = layout.buildDirectory.dir("generated/dialects/kotlin")
    inputs.dir(input)
    outputs.dir(output)
    doLast {
        fun literal(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
            .replace("\r", "").replace("\n", "\\n") + "\""
        val files = input.asFile.listFiles { f -> f.name.endsWith(".json") && !f.name.endsWith(".schema.json") }!!.sortedBy { it.name }
        val source = buildString {
            append("package org.ermaster2.dialect\n\n")
            append("/** Generated from src/commonMain/dialects at build time: database id → configuration (JSON). */\n")
            append("internal object DialectSources {\n    val files: Map<String, String> = mapOf(\n")
            files.forEach { append("        ").append(literal(it.nameWithoutExtension)).append(" to ").append(literal(it.readText())).append(",\n") }
            append("    )\n}\n")
        }
        val dir = output.get().asFile.resolve("org/ermaster2/dialect")
        dir.mkdirs()
        dir.resolve("DialectSources.kt").writeText(source)
    }
}

kotlin {
    jvm()
    wasmJs { browser() }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateDialectSources)
            dependencies {
                api(project(":core:model"))
                // api: the configuration classes (DialectConfig, PortableKind …) are @Serializable
                api(libs.kotlinx.serialization.json)
            }
        }
        jvmMain.dependencies {
            // SQL parser for deriving view columns from their query (desktop only so far)
            implementation(libs.jsqlparser)
        }
        jvmTest.dependencies {
            // checks the configuration files against dialect.schema.json
            implementation(libs.json.schema.validator)
        }
    }
}
