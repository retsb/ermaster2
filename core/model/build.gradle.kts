plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

/**
 * The user interface texts: one file per language in src/commonMain/texts (`<language code>.properties`, see
 * README there). They become the object `Txt` with one accessor per text, so that a wrong key is a compile error.
 * The build fails if a language lacks a key, has one more, or a text's placeholders differ between the languages.
 */
val generateTexts = tasks.register("generateTexts") {
    val input = layout.projectDirectory.dir("src/commonMain/texts")
    val output = layout.buildDirectory.dir("generated/texts/kotlin")
    inputs.dir(input)
    outputs.dir(output)
    doLast {
        // language code of the file → entry of org.ermaster2.model.Language
        val languages = mapOf("de" to "GERMAN", "en" to "ENGLISH", "ja" to "JAPANESE")
        val identifier = Regex("[a-z][A-Za-z0-9]*")
        // Kotlin's hard keywords cannot be names in the generated code
        val keywords = setOf("as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is",
            "null", "object", "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof", "val", "var", "when", "while")
        val placeholder = Regex("""\{([^{}]*)}""")
        val problems = mutableListOf<String>()

        fun unescape(raw: String, where: String): String = buildString {
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c != '\\') { append(c); i++; continue }
                when (val n = raw.getOrNull(i + 1)) {
                    'n' -> append('\n')
                    't' -> append('\t')
                    '\\' -> append('\\')
                    'u' -> raw.substring(i + 2, minOf(i + 6, raw.length)).toIntOrNull(16)
                        ?.takeIf { i + 6 <= raw.length }
                        ?.let { append(it.toChar()); i += 4 }
                        ?: problems.add("$where: \\u needs four hex digits")
                    else -> problems += "$where: unknown escape \\$n"
                }
                i += 2
            }
        }

        fun read(file: File): Map<String, Pair<String, Int>> { // key → (text, line)
            val entries = linkedMapOf<String, Pair<String, Int>>()
            file.readLines().forEachIndexed { index, line ->
                val where = "${file.name}:${index + 1}"
                if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
                val separator = line.indexOf('=')
                if (separator < 0) { problems += "$where: no '=' in \"$line\""; return@forEachIndexed }
                val key = line.substring(0, separator).trim()
                val value = unescape(line.substring(separator + 1).trim(), where)
                val parts = key.split('.')
                if (parts.size != 2 || parts.any { !identifier.matches(it) }) problems += "$where: key \"$key\" is not area.name"
                else if (parts.any { it in keywords }) problems += "$where: key \"$key\" uses a Kotlin keyword"
                if (value.isBlank()) problems += "$where: empty text for $key"
                if (entries.put(key, value to index + 1) != null) problems += "$where: $key appears twice"
            }
            return entries
        }

        val files = input.asFile.listFiles { f -> f.name.endsWith(".properties") }!!.sortedBy { it.name }
        val texts = files.associate { it.nameWithoutExtension to read(it) }
        texts.keys.filter { it !in languages }.forEach { problems += "$it.properties: unknown language (known: ${languages.keys})" }
        languages.keys.filter { it !in texts }.forEach { problems += "$it.properties is missing" }
        val reference = texts.getValue("de")
        fun placeholders(text: String) = placeholder.findAll(text).map { it.groupValues[1] }.toSet()
        for ((code, entries) in texts) {
            (reference.keys - entries.keys).forEach { problems += "$code.properties lacks $it" }
            (entries.keys - reference.keys).forEach { problems += "$code.properties has $it, which de.properties lacks" }
            for ((key, entry) in entries) {
                val (text, line) = entry
                val names = placeholders(text)
                names.filter { !identifier.matches(it) || it in keywords }.forEach { problems += "$code.properties:$line: placeholder {$it} is not a name (or a Kotlin keyword)" }
                val rest = placeholder.replace(text, "")
                if ('{' in rest || '}' in rest) problems += "$code.properties:$line: unmatched brace in $key"
                val expected = reference[key]?.let { placeholders(it.first) } ?: continue
                if (names != expected) problems += "$code.properties:$line: $key has placeholders $names, de.properties $expected"
            }
        }
        if (problems.isNotEmpty()) throw GradleException("Texts in src/commonMain/texts:\n" + problems.joinToString("\n"))

        fun literal(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
            .replace("\n", "\\n").replace("\t", "\\t")
            .let { placeholder.replace(it) { m -> "\${${m.groupValues[1]}}" } } + "\""
        fun doc(text: String) = text.replace("*/", "*&#47;").replace("/*", "/&#42;").replace("\n", " ⏎ ")
        val source = buildString {
            append("package org.ermaster2.model\n\n")
            append("/** Generated from src/commonMain/texts at build time: the user interface texts in the current language. */\n")
            append("@Suppress(\"ClassName\", \"unused\")\n")
            append("object Txt {\n")
            for ((area, keys) in reference.keys.groupBy { it.substringBefore('.') }) {
                append("    object $area {\n")
                for (key in keys) {
                    val name = key.substringAfter('.')
                    val args = placeholders(reference.getValue(key).first)
                    append("        /** ${doc(reference.getValue(key).first)} */\n")
                    val head = if (args.isEmpty()) "val $name: String get()" else "fun $name(${args.joinToString { "$it: Any?" }}): String"
                    append("        $head = when (Texts.language) {\n")
                    for ((code, entry) in languages) append("            Language.$entry -> ${literal(texts.getValue(code).getValue(key).first)}\n")
                    append("        }\n")
                }
                append("    }\n")
            }
            append("}\n")
        }
        val dir = output.get().asFile.resolve("org/ermaster2/model")
        dir.mkdirs()
        dir.resolve("Txt.kt").writeText(source)
    }
}

kotlin {
    jvm()
    // the web viewer runs in the browser
    wasmJs { browser() }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateTexts)
        }
    }
}
