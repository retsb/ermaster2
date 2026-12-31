package org.ermaster2.dbimport

import kotlin.test.Test
import kotlin.test.assertEquals

class SqlTokensTest {

    @Test
    fun `Unicode escapes in names and strings are decoded`() {
        // as H2's SCRIPT writes names and comments beyond ASCII
        val tokens = SqlTokens.tokenize("""CREATE TABLE "PUBLIC".U&"\9867\5ba2" COMMENT U&'\65e5\672c''s \+01F600 \\' (U&"KUNDE_\00c4" INT)""")
        assertEquals(
            listOf("顧客", "KUNDE_Ä"),
            tokens.filter { it.kind == Token.Kind.QUOTED && it.text.startsWith("U&") }.map { it.name },
        )
        assertEquals(listOf("日本's \uD83D\uDE00 \\"), tokens.filter { it.kind == Token.Kind.STRING }.map { it.name })
    }

    @Test
    fun `unquoted Japanese names are one word`() {
        val words = SqlTokens.tokenize("CREATE TABLE 顧客 (顧客番号 integer, kunde_ä integer)").filter { it.kind == Token.Kind.WORD }.map { it.text }
        assertEquals(listOf("CREATE", "TABLE", "顧客", "顧客番号", "integer", "kunde_ä", "integer"), words)
    }

    @Test
    fun `a word that starts with U is not mistaken for an escape`() {
        assertEquals(listOf("UPDATE", "u", "&", "x"), SqlTokens.tokenize("UPDATE u & x").map { it.text })
    }
}
