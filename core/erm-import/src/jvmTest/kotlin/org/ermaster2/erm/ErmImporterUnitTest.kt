package org.ermaster2.erm

import org.ermaster2.model.Cardinality
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Table
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Checks special cases of the import on small hand-made .erm snippets (independent of corpus/). */
class ErmImporterUnitTest {

    // ------------------------------------------------------------ Building blocks for .erm XML

    private fun word(id: Int, name: String, type: String, length: Int? = null, decimal: Int? = null,
        array: Boolean = false, arrayDimension: Int? = null, logical: String = name, description: String = "") = """
        <word><id>$id</id><length>${length ?: "null"}</length><decimal>${decimal ?: "null"}</decimal>
        <array>$array</array><array_dimension>${arrayDimension ?: "null"}</array_dimension>
        <unsigned>false</unsigned><zerofill>false</zerofill><binary>false</binary><args></args><char_semantics>false</char_semantics>
        <description>$description</description><logical_name>$logical</logical_name><physical_name>$name</physical_name><type>$type</type></word>"""

    private fun column(id: Int, wordId: Int? = null, name: String = "", type: String = "", pk: Boolean = false,
        notNull: Boolean = false, default: String = "", referenced: List<Int> = emptyList(),
        relations: List<Int> = emptyList(), description: String = "") = """
        <normal_column>${wordId?.let { "<word_id>$it</word_id>" } ?: ""}<id>$id</id>
        ${referenced.joinToString("") { "<referenced_column>$it</referenced_column>" }}
        ${relations.joinToString("") { "<relation>$it</relation>" }}
        <description>$description</description><unique_key_name></unique_key_name><logical_name>$name</logical_name>
        <physical_name>$name</physical_name><type>$type</type><constraint></constraint><default_value>$default</default_value>
        <auto_increment>false</auto_increment><foreign_key>${referenced.isNotEmpty()}</foreign_key><not_null>$notNull</not_null>
        <primary_key>$pk</primary_key><unique_key>false</unique_key><character_set></character_set><collation></collation>
        <sequence></sequence></normal_column>"""

    private fun relation(id: Int, source: Int, target: Int, onDelete: String = "RESTRICT", child: String = "0..n") = """
        <relation><id>$id</id><source>$source</source><target>$target</target>
        <source_xp>-1</source_xp><source_yp>-1</source_yp><target_xp>-1</target_xp><target_yp>-1</target_yp>
        <child_cardinality>$child</child_cardinality><parent_cardinality>1</parent_cardinality><reference_for_pk>true</reference_for_pk>
        <name></name><on_delete_action>$onDelete</on_delete_action><on_update_action>RESTRICT</on_update_action>
        <referenced_column>null</referenced_column><referenced_complex_unique_key>null</referenced_complex_unique_key></relation>"""

    private fun table(id: Int, name: String, columns: String, connections: String = "", logical: String = name) = """
        <table><id>$id</id><height>-1</height><width>-1</width><font_name>Segoe UI</font_name><font_size>9</font_size>
        <x>${id * 100}</x><y>0</y><color><r>128</r><g>128</g><b>192</b></color><connections>$connections</connections>
        <physical_name>$name</physical_name><logical_name>$logical</logical_name><description></description>
        <constraint></constraint><primary_key_name></primary_key_name><option></option>
        <columns>$columns</columns><indexes></indexes><complex_unique_key_list></complex_unique_key_list>
        <table_properties><schema></schema></table_properties></table>"""

    private fun erm(words: String = "", tables: String = "", extraContents: String = "", groups: String = "", extra: String = "", database: String = "PostgreSQL") =
        """<?xml version="1.0" encoding="UTF-8"?>
        <diagram><zoom>1.0</zoom><x>0</x><y>0</y>
        <settings><database>$database</database><category_settings><categories></categories></category_settings></settings>
        <dictionary>$words</dictionary><contents>$tables$extraContents</contents>
        <column_groups>$groups</column_groups>$extra</diagram>"""

    private fun import(xml: String): ErmImportResult = ErmImporter.import(xml.trim().byteInputStream())

    private fun Diagram.t(name: String): Table = tables.single { it.name == name }

    // ------------------------------------------------------------ Tests

    @Test
    fun `a SQLite model keeps its generated keys`() {
        fun import(vararg c: String) = ErmImporter.import(
            erm(word(1, "id", "integer") + word(2, "part", "bigint"), table(1, "t", c.joinToString("")), database = "SQLite").byteInputStream(),
        )
        fun columns(vararg c: String) = import(*c).diagram.tables.single().columns
        fun marked(c: String) = c.replace("<auto_increment>false", "<auto_increment>true")
        val key = marked(column(1, wordId = 1, pk = true))
        assertEquals("integer" to Identity.AUTOINCREMENT, columns(key).single().let { it.type to it.identity })
        // not marked, but SQLite generates the values of an "integer" key (not of an "int" key)
        assertEquals("integer" to null, columns(column(1, wordId = 1, pk = true)).single().let { it.type to it.identity })
        // SQLite cannot generate a part of a key
        assertEquals(listOf(null, null), columns(key, column(2, wordId = 2, pk = true)).map { it.identity })
        assertTrue(import(key, column(2, wordId = 2, pk = true)).warnings.any { "Autoincrement" in it })
        assertEquals(emptyList(), import(key).warnings)
        assertEquals("integer", columns(key, column(2, wordId = 2)).last().type)
    }

    @Test
    fun `NO ACTION stays unset, RESTRICT too where the database does not have it`() {
        fun actions(database: String, onDelete: String): Pair<ReferentialAction?, ReferentialAction?> {
            val words = word(1, "id", "integer") + word(2, "parent_id", "integer")
            val parent = table(1, "parent", column(1, wordId = 1, pk = true))
            val child = table(2, "child", column(2, wordId = 2, referenced = listOf(1), relations = listOf(9)), relation(9, 1, 2, onDelete))
            val r = ErmImporter.import(erm(words, parent + child, database = database).byteInputStream()).diagram.relationships.single()
            return r.onDelete to r.onUpdate
        }
        assertEquals(null, actions("PostgreSQL", "NO ACTION").first)
        assertEquals(ReferentialAction.RESTRICT, actions("MySQL", "RESTRICT").first)
        assertEquals(null to null, actions("Oracle", "RESTRICT"))
        assertEquals(null to null, actions("SQLServer", "RESTRICT"))
        assertEquals(ReferentialAction.CASCADE, actions("Oracle", "CASCADE").first)
    }

    @Test
    fun `a file of ERFlute is refused instead of read as an empty model`() {
        val erflute = "<diagram><presenter>ERFlute</presenter><diagram_settings><database>MySQL</database></diagram_settings><diagram_walkers/></diagram>"
        val refused = assertFailsWith<IllegalArgumentException> { ErmImporter.import(erflute.byteInputStream()) }
        assertTrue("ERFlute" in refused.message!!)
    }

    @Test
    fun `text as the web viewer passes it is read like a file, a DTD is refused`() {
        val xml = erm(word(1, "größe", "integer"), table(1, "t", column(1, wordId = 1)))
        assertEquals(import(xml), ErmImporter.import(xml))
        assertEquals("größe", ErmImporter.import(xml).diagram.t("t").columns.single().name)
        assertFails { ErmImporter.import("<!DOCTYPE diagram [<!ENTITY x \"y\">]><diagram>&x;</diagram>") }
        assertFails { ErmImporter.import("no XML") }
    }

    @Test
    fun `a time default that is a number stays an expression, another one starting with a digit is a value`() {
        fun default(raw: String) = ErmDefaults.convert(raw, "timestamp", ErmSqlTypes.byId("timestamp"))
        listOf("0", "20240101", "1.5", "1.", "2e3", "2E-3").forEach { assertEquals(ColumnDefault.Expression(it), default(it)) }
        listOf("2024-01-01", "0000-00-00 00:00:00", "1 day", "1.2.3", "1e").forEach { assertEquals(ColumnDefault.Literal(it), default(it)) }
    }

    @Test
    fun `the database of the ERMaster file is taken over, unsupported ones become PostgreSQL with a warning`() {
        assertEquals(Database.POSTGRESQL, import(erm()).diagram.database)
        assertEquals(Database.SQLITE, import(erm(database = "SQLite")).diagram.database)
        assertEquals(Database.MYSQL, import(erm(database = "MySQL")).diagram.database)
        assertEquals(Database.H2, import(erm(database = "H2")).diagram.database)
        assertEquals(Database.ORACLE, import(erm(database = "Oracle")).diagram.database)
        assertEquals(Database.SQLSERVER, import(erm(database = "SQLServer")).diagram.database)
        assertEquals(Database.SQLSERVER, import(erm(database = "SQLServer 2008")).diagram.database)
        val db2 = import(erm(database = "DB2"))
        assertEquals(Database.POSTGRESQL, db2.diagram.database)
        assertEquals(listOf("Datenbank „DB2“ wird noch nicht unterstützt; das Modell wird als PostgreSQL importiert."), db2.warnings)
    }

    @Test
    fun `a MySQL model gets MySQL types, AUTO_INCREMENT, unsigned and its table properties`() {
        val unsigned = word(2, "amount", "integer").replace("<unsigned>false</unsigned>", "<unsigned>true</unsigned>")
        val result = import(erm(
            database = "MySQL",
            words = word(1, "id", "bigserial") + unsigned + word(3, "photo", "blob") + word(4, "since", "timestamp with time zone") + word(5, "born", "year(4)"),
            tables = table(1, "item", column(10, wordId = 1, pk = true, notNull = true).replace("<auto_increment>false", "<auto_increment>true") +
                column(11, wordId = 2) + column(12, wordId = 3) + column(13, wordId = 4) + column(14, wordId = 5))
                .replace("<table_properties><schema></schema></table_properties>",
                    "<table_properties><schema></schema><storage_engine>InnoDB</storage_engine><character_set>utf8mb4</character_set><collation></collation></table_properties>"),
        ))
        val item = result.diagram.t("item")
        assertEquals(listOf("bigint", "int unsigned", "blob", "timestamp", "year"), item.columns.map { it.type })
        assertEquals(listOf(Identity.AUTOINCREMENT, null, null, null, null), item.columns.map { it.identity })
        assertEquals("ENGINE = InnoDB DEFAULT CHARSET = utf8mb4", item.rawOptions)
        assertEquals(emptyList(), result.warnings)
    }

    @Test
    fun `an H2 model gets H2 types and identity instead of serial`() {
        val result = import(erm(
            database = "H2",
            words = word(1, "id", "bigserial") + word(2, "amount", "integer") + word(3, "note", "text") + word(4, "since", "timestamp with time zone") +
                word(5, "born", "datetime") + word(6, "span", "interval day to second"),
            tables = table(1, "item", column(10, wordId = 1, pk = true, notNull = true) + column(11, wordId = 2) + column(12, wordId = 3) +
                column(13, wordId = 4) + column(14, wordId = 5) + column(15, wordId = 6)) +
                table(2, "part", column(20, referenced = listOf(10), relations = listOf(100), notNull = true), connections = relation(100, source = 1, target = 2)),
        ))
        assertEquals(Database.H2, result.diagram.database)
        val item = result.diagram.t("item")
        assertEquals(listOf("bigint", "integer", "clob", "timestamp with time zone", "timestamp", "interval day to second"), item.columns.map { it.type })
        assertEquals(listOf(Identity.BY_DEFAULT, null, null, null, null, null), item.columns.map { it.identity })
        val fk = result.diagram.t("part").columns.single()
        assertEquals("bigint" to null, fk.type to fk.identity)
        assertEquals(emptyList(), result.warnings)
    }

    @Test
    fun `an Oracle model gets Oracle types and identity instead of serial`() {
        val result = import(erm(
            database = "Oracle",
            words = word(1, "id", "bigserial") + word(2, "amount", "integer") + word(3, "note", "text") + word(4, "since", "timestamp with time zone") +
                word(5, "flag", "boolean") + word(6, "span", "interval day to second") + word(7, "name", "varchar(n)", length = 40) + word(8, "key", "uuid"),
            tables = table(1, "item", column(10, wordId = 1, pk = true, notNull = true) + column(11, wordId = 2) + column(12, wordId = 3) +
                column(13, wordId = 4) + column(14, wordId = 5) + column(15, wordId = 6) + column(16, wordId = 7) + column(17, wordId = 8)) +
                table(2, "part", column(20, referenced = listOf(10), relations = listOf(100), notNull = true), connections = relation(100, source = 1, target = 2)),
        ))
        assertEquals(Database.ORACLE, result.diagram.database)
        val item = result.diagram.t("item")
        assertEquals(listOf("number(19)", "number(10)", "clob", "timestamp with time zone", "boolean", "interval day to second", "varchar2(40)", "raw(16)"),
            item.columns.map { it.type })
        assertEquals(listOf(Identity.BY_DEFAULT, null, null, null, null, null, null, null), item.columns.map { it.identity })
        val fk = result.diagram.t("part").columns.single()
        assertEquals("number(19)" to null, fk.type to fk.identity)
        assertEquals(emptyList(), result.warnings)
    }

    @Test
    fun `a SQL Server model gets SQL Server types and IDENTITY`() {
        val result = import(erm(
            database = "SQLServer",
            words = word(1, "id", "bigserial") + word(2, "amount", "integer") + word(3, "note", "text") + word(4, "since", "timestamp with time zone") +
                word(5, "flag", "boolean") + word(6, "name", "nvarchar(n)", length = 40) + word(7, "key", "uuid") + word(8, "number", "integer"),
            tables = table(1, "item", column(10, wordId = 1, pk = true, notNull = true) + column(11, wordId = 2) + column(12, wordId = 3) +
                column(13, wordId = 4) + column(14, wordId = 5) + column(15, wordId = 6) + column(16, wordId = 7)) +
                table(2, "part", column(20, referenced = listOf(10), relations = listOf(100), notNull = true) +
                    column(21, wordId = 8, pk = true, notNull = true).replace("<auto_increment>false", "<auto_increment>true"),
                    connections = relation(100, source = 1, target = 2)),
        ))
        assertEquals(Database.SQLSERVER, result.diagram.database)
        val item = result.diagram.t("item")
        assertEquals(listOf("bigint", "int", "varchar(max)", "datetimeoffset", "bit", "nvarchar(40)", "uniqueidentifier"), item.columns.map { it.type })
        assertEquals(listOf(Identity.AUTOINCREMENT, null, null, null, null, null, null), item.columns.map { it.identity })
        val part = result.diagram.t("part").columns
        assertEquals(listOf("bigint" to null, "int" to Identity.AUTOINCREMENT), part.map { it.type to it.identity })
        assertEquals(emptyList(), result.warnings)
    }

    @Test
    fun `FK column inherits name, type and comment, serial becomes integer`() {
        val result = import(erm(
            words = word(1, "id", "serial", description = "Schlüssel"),
            tables = table(1, "parent", column(10, wordId = 1, pk = true, notNull = true)) +
                table(2, "child", column(20, referenced = listOf(10), relations = listOf(100), notNull = true),
                    connections = relation(100, source = 1, target = 2, onDelete = "SET NULL", child = "1..n")),
        ))
        val fk = result.diagram.t("child").columns.single()
        assertEquals("id", fk.name)
        assertEquals("int", fk.type)
        assertEquals("Schlüssel", fk.comment)
        assertEquals("serial", result.diagram.t("parent").columns.single().type)

        val rel = result.diagram.relationships.single()
        assertEquals(listOf(ColumnPair("c20", "c10")), rel.columns)
        assertEquals(ReferentialAction.SET_NULL, rel.onDelete)
        assertEquals(ReferentialAction.RESTRICT, rel.onUpdate)
        assertEquals(Cardinality.ONE_OR_MANY, rel.childCardinality)
    }

    @Test
    fun `FK column with its own name keeps it, type comes through a chain of relationships`() {
        val result = import(erm(
            words = word(1, "id", "bigserial"),
            tables = table(1, "a", column(10, wordId = 1, pk = true)) +
                table(2, "b", column(20, name = "a_id", referenced = listOf(10), relations = listOf(100), pk = true),
                    connections = relation(100, 1, 2)) +
                table(3, "c", column(30, referenced = listOf(20), relations = listOf(101)),
                    connections = relation(101, 2, 3)),
        ))
        assertEquals("a_id" to "bigint", result.diagram.t("b").columns.single().let { it.name to it.type })
        // c inherits the name from b (a_id) and, through b, the type from a
        assertEquals("a_id" to "bigint", result.diagram.t("c").columns.single().let { it.name to it.type })
    }

    @Test
    fun `defaults are interpreted like ERMaster does`() {
        val result = import(erm(
            words = word(1, "n", "integer") + word(2, "s", "varchar(n)", length = 10) +
                word(3, "ts", "timestamp with time zone") + word(4, "j", "jsonb") + word(5, "d", "date"),
            tables = table(1, "t",
                column(1, wordId = 1, default = "0") +
                    column(2, wordId = 2, default = "medium") +
                    column(3, wordId = 3, default = "CURRENT_TIMESTAMP") +
                    column(4, wordId = 3, default = "&lt;CURRENT TIME&gt;") +
                    column(5, wordId = 2, default = "&lt;EMPTY STRING&gt;") +
                    column(6, wordId = 4, default = "'{}'") +
                    column(7, wordId = 5, default = "2024-01-01") +
                    column(8, wordId = 2)),
        ))
        val defaults = result.diagram.t("t").columns.map { it.default }
        assertEquals(
            listOf(
                ColumnDefault.Expression("0"),
                ColumnDefault.Literal("medium"),
                ColumnDefault.Expression("CURRENT_TIMESTAMP"),
                ColumnDefault.Expression("CURRENT_TIMESTAMP"),
                ColumnDefault.Literal(""),
                ColumnDefault.Expression("'{}'"), // unknown type: unchanged
                ColumnDefault.Literal("2024-01-01"),
                null,
            ),
            defaults,
        )
    }

    @Test
    fun `types are formatted for PostgreSQL`() {
        val result = import(erm(
            words = word(1, "a", "numeric(p,s)", length = 10, decimal = 2) +
                word(2, "b", "character(n)", length = 3) +
                word(3, "c", "integer", array = true, arrayDimension = 2) +
                word(4, "d", "varchar(n)") +
                word(5, "e", "blob") +
                word(6, "f", "jsonb"),
            tables = table(1, "t", (1..6).joinToString("") { column(it, wordId = it) }),
        ))
        assertEquals(
            listOf("numeric(10,2)", "char(3)", "int[][]", "varchar", "bytea", "jsonb"),
            result.diagram.t("t").columns.map { it.type },
        )
        assertTrue(result.warnings.any { "ohne Länge" in it })
    }

    @Test
    fun `column groups are resolved into separate columns per table`() {
        val group = """<column_group><id>7</id><group_name>audit</group_name><columns>
            ${column(70, name = "updated_at", type = "timestamp with time zone", notNull = true)}</columns></column_group>"""
        val result = import(erm(
            tables = table(1, "a", "<column_group>7</column_group>") + table(2, "b", "<column_group>7</column_group>"),
            groups = group,
        ))
        val a = result.diagram.t("a").columns.single()
        val b = result.diagram.t("b").columns.single()
        assertEquals("updated_at", a.name)
        assertEquals("timestamp with time zone", b.type)
        assertTrue(a.id != b.id, "IDs must be unique per table")
        assertTrue(result.warnings.any { "Spaltengruppe" in it })
    }

    @Test
    fun `differing logical name ends up in the comment`() {
        val result = import(erm(
            words = word(1, "cust_no", "integer", logical = "Kundennummer", description = "fortlaufend") +
                word(2, "name", "text", logical = "name "),
            tables = table(1, "customer", column(1, wordId = 1) + column(2, wordId = 2), logical = "Kunde"),
        ))
        val t = result.diagram.t("customer")
        assertEquals("Kunde", t.comment)
        assertEquals("fortlaufend\n(logischer Name: Kundennummer)", t.columns[0].comment)
        assertEquals("", t.columns[1].comment)
        assertEquals(2, result.warnings.count { "logischer Name" in it })
    }

    @Test
    fun `views are imported with query, columns and comment, relationships to views are left out`() {
        val view = """<view><id>9</id><x>300</x><y>200</y><width>-1</width><height>-1</height>
            <color><r>128</r><g>128</g><b>192</b></color>
            <connections>${relation(20, 1, 9)}</connections>
            <physical_name>open_t</physical_name><logical_name>Offene</logical_name><description>nur offene</description>
            <sql>SELECT id FROM t WHERE open</sql>
            <columns>${column(5, wordId = 1, referenced = listOf(1), relations = listOf(20))}${column(6, name = "label", type = "varchar(n)", notNull = true)}</columns>
            <view_properties><schema>rep</schema></view_properties></view>"""
        val noteToView = """<note><id>2</id><x>0</x><y>200</y><width>100</width><height>50</height><text>n</text>
            <connections>${commentConnection(11, 9, 2)}</connections></note>"""
        val result = import(erm(
            words = word(1, "id", "bigserial"),
            tables = table(1, "t", column(1, wordId = 1, pk = true, notNull = true)),
            extraContents = view + noteToView,
        ))
        val v = result.diagram.tables.single { it.isView }
        assertEquals("open_t", v.name)
        assertEquals("rep", v.schema)
        assertEquals("SELECT id FROM t WHERE open", v.view!!.sql)
        assertTrue("nur offene" in v.comment && "Offene" in v.comment, v.comment)
        assertEquals(listOf("id", "label"), v.columns.map { it.name })
        assertTrue(v.columns.none { it.primaryKey || it.notNull || it.unique })
        assertTrue(result.diagram.relationships.isEmpty())
        assertTrue(result.warnings.any { "mit einer View weggelassen" in it }, result.warnings.toString())
        assertEquals(listOf(NoteConnection("nc11", "n2", v.id)), result.diagram.noteConnections)
        assertTrue(result.warnings.none { "View(s) nicht übernommen" in it })
    }

    @Test
    fun `unsupported elements are reported`() {
        val result = import(erm(
            extra = "<sequence_set><sequence><name>s</name></sequence></sequence_set><trigger_set></trigger_set>",
        ))
        assertTrue(result.warnings.any { "Sequenz" in it })
        assertTrue(result.diagram.tables.isEmpty())
    }

    private fun commentConnection(id: Int, source: Int, target: Int) = """
        <comment_connection><id>$id</id><source>$source</source><target>$target</target>
        <source_xp>-1</source_xp><source_yp>-1</source_yp><target_xp>-1</target_xp><target_yp>-1</target_yp></comment_connection>"""

    @Test
    fun `note connections are imported, connections to inserted images are left out`() {
        val note = """<note><id>2</id><x>0</x><y>200</y><width>100</width><height>50</height>
            <color><r>255</r><g>255</g><b>206</b></color><text>Hinweis</text>
            <connections>${commentConnection(11, 9, 2)}</connections></note>"""
        val image = "<image><id>9</id></image>"
        val result = import(erm(
            words = word(1, "id", "bigint"),
            // ERMaster also allows the line to be drawn from the table to the note
            tables = table(1, "t", column(1, wordId = 1), connections = commentConnection(10, 2, 1)) +
                table(3, "u", column(2, wordId = 1), connections = commentConnection(12, 3, 2)),
            extraContents = note + image,
        ))
        assertEquals(
            listOf(NoteConnection("nc10", "n2", "t1"), NoteConnection("nc12", "n2", "t3")),
            result.diagram.noteConnections,
        )
        assertTrue(result.warnings.any { "1 Notiz-Verbindung(en)" in it }, result.warnings.toString())
    }

    @Test
    fun `names are trimmed of surrounding spaces`() {
        val result = import(erm(words = word(1, "name ", "text"), tables = table(1, " t", column(1, wordId = 1))))
        assertEquals("t", result.diagram.tables.single().name)
        assertEquals("name", result.diagram.tables.single().columns.single().name)
        assertNull(result.warnings.firstOrNull { "logischer Name" in it })
    }
}
