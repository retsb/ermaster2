package org.ermaster2.dialect

import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import org.ermaster2.model.Database
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DialectConfigTest {

    private val dir = Path.of("src/commonMain/dialects")
    private val files = Files.list(dir).use { s -> s.filter { it.name.endsWith(".json") && !it.name.endsWith(".schema.json") }.sorted().toList() }

    @Test
    fun `every configuration file matches dialect schema json`() {
        val schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
            .getSchema(Files.readString(dir.resolve("dialect.schema.json")))
        val mapper = JsonMapper.builder().build()
        files.forEach { f -> assertEquals(emptyList(), schema.validate(mapper.readTree(Files.readString(f))).map { it.toString() }, f.name) }
    }

    @Test
    fun `every database has exactly its configuration file`() {
        assertEquals(Database.entries.map { "${it.id}.json" }.sorted(), files.map { it.name })
        Database.entries.forEach { assertEquals(it.id, DialectConfig.of(it).id) }
    }

    @Test
    fun `configuration files are consistent`() {
        Database.entries.map(DialectConfig::of).forEach { c ->
            val t = c.types
            val known = t.builtIn.toSet()
            assertTrue(t.aliases.values.all { it in known }, "${c.id}: aliases point to built-in types")
            assertTrue(t.autoIncrement.keys.all { it in known } && t.autoIncrement.values.all { it in known }, "${c.id}: autoIncrement uses built-in types")
            assertTrue(t.identityTypes.all { it in known }, "${c.id}: identity types are built in")
            assertTrue(c.newTable.primaryKey.keyGeneration == null || c.newTable.primaryKey.keyGeneration in c.keyGeneration, "${c.id}: template key generation is offered")
            assertTrue(c.indexMethods.default == null || c.indexMethods.default in c.indexMethods.all, "${c.id}: default index method is offered")
            assertTrue((c.identifiers.reserved + c.keywords).all { it == it.uppercase() }, "${c.id}: reserved words and keywords are upper case")
            assertTrue(c.typeSystem.classify(c.newTable.primaryKey.type) is TypeCheck.Known, "${c.id}: template type is known")
            val extensionTypes = c.extensions.flatMap { it.types }
            assertTrue(extensionTypes.none { it in known }, "${c.id}: extension types are not built in")
            assertTrue(c.extensions.flatMap { it.indexMethods }.all { it in c.indexMethods.all }, "${c.id}: extension index methods are offered")
            assertTrue(t.argumentRanges.keys.all { it in known || it in extensionTypes }, "${c.id}: argument ranges of known types")
            assertTrue(t.argumentRanges.values.all { it.size == 2 && it[0] <= it[1] }, "${c.id}: argument ranges are min, max")
            assertTrue(c.indexMethods.rules.keys.all { it in c.indexMethods.all }, "${c.id}: rules of offered methods")
            c.indexMethods.rules.forEach { (method, rules) ->
                rules.types.orEmpty().forEach { (type, rule) ->
                    assertTrue(type in known || type in extensionTypes, "${c.id}: $method indexes a known type ($type)")
                    assertTrue(rule.defaultOperatorClass == null || rule.defaultOperatorClass in rule.operatorClasses, "${c.id}: $method default operator class of $type is listed")
                }
                assertTrue(rules.options.orEmpty().values.all { it == null || (it.size == 2 && it[0] <= it[1]) }, "${c.id}: $method option ranges are min, max")
            }
        }
    }

    @Test
    fun `normalize maps an alias with arguments inside it`() {
        val types = DialectConfig.of(Database.POSTGRESQL).typeSystem
        assertEquals("timestamptz(3)", types.normalize("timestamp(3) with time zone"))
        assertEquals("timestamptz(3)", types.normalize("timestamptz(3)"))
        assertEquals("timestamp(0)", types.normalize("timestamp(0) without time zone"))
        assertEquals("varchar(20)", types.normalize("character varying(20)"))
    }
}
