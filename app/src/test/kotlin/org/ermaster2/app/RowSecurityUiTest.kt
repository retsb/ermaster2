package org.ermaster2.app

import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import org.ermaster2.model.Bounds
import org.ermaster2.model.Column
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.ViewDefinition
import kotlin.test.Test
import kotlin.test.assertEquals

/** Row-level security in the panel of a table, `security_invoker` in that of a view. */
@OptIn(ExperimentalTestApi::class)
class RowSecurityUiTest {

    private val doc = Table(
        "t1", "document", Bounds(60, 60),
        columns = listOf(Column("c1", "id", "bigint", notNull = true, primaryKey = true), Column("c2", "tenant_id", "bigint", notNull = true), Column("c3", "title", "text")),
    )
    private val tenant = Table("t2", "tenant", Bounds(60, 220), columns = listOf(Column("c4", "id", "bigint", notNull = true, primaryKey = true)))

    @Test
    fun `a policy is added, edited and deleted, and the switch marks the table`() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val editor = EditorState(Diagram(listOf(doc, tenant)))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("+ Policy").performScrollTo().performClick()
        waitForIdle()
        fun security() = editor.diagram.tables.first().rowSecurity
        assertEquals(listOf("Policy document_policy (document): ohne Bedingung wirkungslos"), editor.issues.map { it.message }.take(1))
        onNodeWithTag("policy-name").performScrollTo().performTextReplacement("tenant_reads")
        onNodeWithText("ALL ▾").performScrollTo().performClick()
        onNodeWithText("SELECT").performClick()
        waitForIdle()
        onNodeWithTag("policy-check").assertDoesNotExist()
        // letter by letter, past the word "public"
        onNodeWithTag("policy-roles").performScrollTo()
        "public_reader, app, app_admin".forEach { onNodeWithTag("policy-roles").performTextInput(it.toString()) }
        onNodeWithTag("policy-using").performScrollTo().performTextReplacement("tenant_id = current_tenant()")
        waitForIdle()
        assertEquals(
            RowSecurity(enabled = true, policies = listOf(Policy(security().policies.single().id, "tenant_reads", PolicyCommand.SELECT, listOf("public_reader", "app", "app_admin"), using = "tenant_id = current_tenant()"))),
            security(),
        )
        assertEquals(emptyList(), editor.issues.map { it.message })
        manualShot("row-security") { onRoot().captureToImage().toAwtImage() }

        // undo and redo show in the field, whatever was typed there
        onNodeWithTag("policy-roles").performScrollTo().performTextReplacement("other")
        waitForIdle()
        editor.undo()
        waitForIdle()
        onNodeWithTag("policy-roles").assertTextEquals("public_reader, app, app_admin")
        editor.redo()
        waitForIdle()
        onNodeWithTag("policy-roles").assertTextEquals("other")
        assertEquals(listOf("other"), security().policies.single().roles)

        onNodeWithTag("row-security-forced").performScrollTo().performClick()
        onNodeWithTag("row-security").performScrollTo().performClick()
        waitForIdle()
        assertEquals(false to true, security().let { it.enabled to it.forced })
        onNodeWithText("Policy löschen").performScrollTo().performClick()
        waitForIdle()
        assertEquals(emptyList(), security().policies)
    }

    @Test
    fun `a view offers security_invoker, and only PostgreSQL has any of it`() = runDesktopComposeUiTest(width = 1100, height = 900) {
        val view = Table("v1", "documents", Bounds(300, 60), view = ViewDefinition("SELECT id FROM document"))
        val editor = EditorState(Diagram(listOf(doc, view)))
        setContent { AppTheme { Surface { MainLayout(editor) {} } } }
        editor.selection = setOf("v1")
        waitForIdle()
        onNodeWithTag("security-invoker").performScrollTo().performClick()
        waitForIdle()
        assertEquals(true, editor.diagram.tables.last().view!!.securityInvoker)
        editor.edit { it.copy(database = Database.SQLITE, tables = listOf(doc, view)) }
        waitForIdle()
        onNodeWithTag("security-invoker").assertDoesNotExist()
        editor.selection = setOf("t1")
        waitForIdle()
        onNodeWithText("+ Policy").assertDoesNotExist()
    }
}
