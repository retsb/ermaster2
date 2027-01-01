package org.ermaster2.app

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.launch
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialect.ViewAnalysis
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Category
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt

/** Properties panel on the right: shows and edits the selected element (non-modal). */
@Composable
fun PropertiesPanel(editor: EditorState, modifier: Modifier) {
    Column(modifier.onKeyEvent { e ->
        (e.type == KeyEventType.KeyDown && e.key == Key.Escape).also { if (it) { if (editor.diagram.sqlBlocks.any { b -> b.id in editor.selection }) editor.showOverview() else editor.focusCanvas() } }
    }) {
        // stays while the rest scrolls: what is being edited
        val (kind, name) = propertiesTitle(editor)
        PanelHeader(kind, name)
        PropertiesContent(editor, Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp))
    }
}

/** The category whose properties show: the selected one; without a selection the one of the open tab, but not in the dialog of the model. */
private fun shownCategory(editor: EditorState): Category? =
    (editor.selection.singleOrNull() ?: editor.activeCategoryId.takeIf { editor.selection.isEmpty() && editor.dialog == null })
        ?.let { id -> editor.diagram.categories.firstOrNull { it.id == id } }

/** Kind and name of what [PropertiesContent] shows. */
fun propertiesTitle(editor: EditorState): Pair<String, String?> {
    val d = editor.diagram
    val id = editor.selection.singleOrNull()
    val table = id?.let { d.table(it) }
    val relationship = d.relationships.firstOrNull { it.id == id }
    val sqlBlock = d.sqlBlocks.firstOrNull { it.id == id }
    val category = shownCategory(editor)
    return when {
        table != null && table.view?.materialized == true -> Txt.propertiesPanel.materializedView
        table != null && table.isView -> Txt.common.view
        table != null -> Txt.common.table
        d.notes.any { it.id == id } -> Txt.common.note
        relationship != null -> Txt.common.relationship
        d.noteConnections.any { it.id == id } -> Txt.propertiesPanel.noteConnection
        sqlBlock != null -> Txt.common.ownSql
        category != null -> Txt.common.category
        editor.selection.size > 1 -> Txt.propertiesPanel.elementsSelected(selectionCount = editor.selection.size)
        else -> Txt.common.diagram
    } to (table?.name ?: category?.name ?: sqlBlock?.name
        ?: relationship?.let { "${d.table(it.parentTableId)?.name} → ${d.table(it.childTableId)?.name}" })
}

/** Properties of the selected elements, those of the diagram without a selection; for the panel and for a dialog. */
@Composable
fun PropertiesContent(editor: EditorState, modifier: Modifier) {
    val diagram = editor.diagram
    val selection = editor.selection
    val single = selection.singleOrNull()
    val table = single?.let { diagram.table(it) }
    val note = single?.let { id -> diagram.notes.firstOrNull { it.id == id } }
    val relationship = single?.let { id -> diagram.relationships.firstOrNull { it.id == id } }
    val noteConnection = single?.let { id -> diagram.noteConnections.firstOrNull { it.id == id } }
    val sqlBlock = single?.let { id -> diagram.sqlBlocks.firstOrNull { it.id == id } }
    val category = shownCategory(editor)
    ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
        // the bar lies in the padding of the panel
        ScrollColumn(inset = 0.dp, contentModifier = modifier) {
            // separate field states per element so that nothing carries over when the selection changes
            key(single ?: editor.activeCategoryId) {
                when {
                    table != null && table.isView -> ViewProperties(editor, table)
                    table != null -> TableProperties(editor, table)
                    note != null -> NoteProperties(editor, note)
                    relationship != null -> RelationshipProperties(editor, relationship)
                    noteConnection != null -> NoteConnectionProperties(editor, noteConnection)
                    sqlBlock != null -> SqlBlockProperties(editor, sqlBlock)
                    category != null -> CategoryProperties(editor, category)
                    selection.size > 1 -> {
                        AlignSection(editor)
                        CommonSchema(editor, selection.mapNotNull { diagram.table(it) })
                        val colorable = selection.filter { id -> diagram.table(id) != null || diagram.notes.any { it.id == id } }.toSet()
                        if (colorable.isNotEmpty()) {
                            val colors = colorable.map { id -> diagram.table(id)?.let { it.color } ?: diagram.notes.firstOrNull { it.id == id }?.color }.toSet()
                            ColorRow(editor, colorable, colors.singleOrNull())
                            Spacer(Modifier.height(8.dp))
                        }
                        OutlinedButton(onClick = editor::deleteSelection) { Text(Txt.common.delete) }
                    }
                    else -> Overview(editor)
                }
            }
        }
    }
}

/** Kind and name of what the panel shows. */
@Composable
fun PanelHeader(kind: String, name: String?) {
    val nameColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp)) {
        Text(
            buildAnnotatedString {
                append(kind)
                if (!name.isNullOrBlank()) withStyle(SpanStyle(color = nameColor)) { append("  $name") }
            },
            Modifier.testTag("panel-header"), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
    }
}

@Composable
private fun Overview(editor: EditorState) {
    DatabaseRow(editor)
    DefaultSchemaSection(editor)
    ExtensionsSection(editor)
    OwnSqlSection(editor)
    ModelCounts(editor)
    HintsSection(editor)
    Spacer(Modifier.height(16.dp))
    Text(
        editor.tool.hint + ".\n\n" +
            Txt.propertiesPanel.dragEmptyAreaFrameSelection +
            Txt.propertiesPanel.middleMouseButtonPanDel +
            Txt.propertiesPanel.ctrlCXVCopy +
            Txt.propertiesPanel.ctrlFFindRightClick +
            Txt.propertiesPanel.handlesSelectedElementsResizeDrag +
            Txt.propertiesPanel.escResetToolSelection,
        style = MaterialTheme.typography.bodySmall,
    )
}

/** How many tables, views, relationships, notes and categories the model has. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelCounts(editor: EditorState) {
    val d = editor.diagram
    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(Txt.common.tablesCount(count = d.tables.count { !it.isView }))
        if (d.tables.any { it.isView }) Text(Txt.propertiesPanel.views(count = d.tables.count { it.isView }))
        Text(Txt.common.relationshipsCount(relationshipsCount = d.relationships.size))
        Text(Txt.common.notesCount(notesCount = d.notes.size))
        if (d.categories.isNotEmpty()) Text(Txt.common.categoriesCount(categoriesCount = d.categories.size))
    }
}

/** All hints of the model, scrolled to on request ([EditorState.showHints]); nothing without any. */
@Composable
fun HintsSection(editor: EditorState) {
    val missing = editor.missingForeignKeyIndexes
    val issues = editor.issues
    if (missing.isNotEmpty() || issues.isNotEmpty()) {
        val hints = remember { BringIntoViewRequester() }
        LaunchedEffect(editor.hintsRequested) {
            if (editor.hintsRequested) {
                hints.bringIntoView()
                editor.hintsRequested = false
            }
        }
        Column(Modifier.bringIntoViewRequester(hints)) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Txt.propertiesPanel.hints(count = issues.size + missing.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (missing.size > 1) {
                    TextButton(onClick = {
                        editor.edit { ForeignKeyIndexes.addAll(it) }
                        editor.say { Txt.propertiesPanel.indexesForeignKeysCreated(missingCount = missing.size) }
                        editor.focusCanvas()
                    }) { Text(Txt.propertiesPanel.createAllIndexes) }
                }
            }
            Text(
                Txt.propertiesPanel.errorsSavingExportingAskFirst,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IssueList(editor, issues, clickable = true)
            ForeignKeyIndexHints(editor, missing, showTable = true)
        }
    }
}

/** The model's database; it can be switched only while the model has no tables or views (nothing to convert). */
@Composable
fun DatabaseRow(editor: EditorState) {
    val d = editor.diagram
    val name = DialectConfig.of(d.database).name
    if (d.tables.isEmpty()) {
        Labeled(Txt.common.database) {
            Dropdown(name, Database.entries, { DialectConfig.of(it).name }, Modifier.width(160.dp).testTag("database-choice")) { db ->
                if (db != d.database) {
                    editor.edit { it.copy(database = db, defaultSchema = it.defaultSchema.takeIf { DialectConfig.of(db).features.schemas }, extensions = it.extensions.takeIf { DialectConfig.of(db).hasExtensions }.orEmpty()) }
                    editor.say { Txt.propertiesPanel.databaseSwitched(ofName = DialectConfig.of(db).name) }
                }
            }
        }
    } else {
        Text(Txt.propertiesPanel.database(name = name))
    }
}

// ------------------------------------------------------------ Table

@Composable
private fun TableProperties(editor: EditorState, table: Table) {
    val id = table.id
    TableNameField(editor, table)
    TableSchemaField(editor, table)
    TableGeneralFields(editor, table)
    ElementHints(editor, editor.issues.filter { it.elementId == id }, ForeignKeyIndexes.missing(editor.diagram, id))

    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Txt.common.columns, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        AddColumnButton(editor, table)
    }
    ColumnHeader()
    val fkColumns = foreignKeyColumns(editor, table)
    table.columns.forEach { key(it.id) { ColumnRow(editor, table, it, it.id in fkColumns) } }

    TableItems(editor, table)

    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(Txt.propertiesPanel.deleteTable) }
}

@Composable
fun TableNameField(editor: EditorState, table: Table) = Labeled(Txt.common.name) {
    CompactField(
        table.name, { v -> editor.edit("${table.id}.name") { DiagramEdits.updateTable(it, table.id) { t -> t.copy(name = v) } } },
        Modifier.fillMaxWidth().leaveOnEnter(editor), selectAllOnFocus = DiagramEdits.isGeneratedName(table.name), tag = "element-name",
    )
}

/** The schema, where the database has some; one it lacks stays visible only while the table has it (e.g. after an import). */
@Composable
fun TableSchemaField(editor: EditorState, table: Table) {
    if (DialectConfig.of(editor.diagram.database).features.schemas || !table.schema.isNullOrBlank()) Labeled(Txt.propertiesPanel.schema) {
        CompactField(
            table.schema.orEmpty(), { v -> editor.edit("${table.id}.schema") { DiagramEdits.updateTable(it, table.id) { t -> t.copy(schema = v.ifBlank { null }) } } },
            Modifier.fillMaxWidth(), placeholder = schemaPlaceholder(editor.diagram), suggestions = { suggestSchemas(editor.diagram, it) }, tag = "table-schema",
        )
    }
}

/** What concerns the table as a whole, besides name and schema: comment, switches of the database, color, categories. */
@Composable
fun TableGeneralFields(editor: EditorState, table: Table) {
    val id = table.id
    fun change(key: String, f: (Table) -> Table) = editor.edit("$id.$key") { DiagramEdits.updateTable(it, id, f) }
    val config = DialectConfig.of(editor.diagram.database)
    Labeled(Txt.common.comment) {
        CompactField(table.comment, { v -> change("comment") { it.copy(comment = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
    }
    if (config.features.strictTables || table.strict) {
        CheckLine(Txt.propertiesPanel.strictTypesEnforced, table.strict, "strict") { v -> change("strict") { it.copy(strict = v) } }
    }
    if (config.features.withoutRowid || table.withoutRowid) {
        CheckLine(Txt.propertiesPanel.withoutRowidStoredPrimaryKey, table.withoutRowid, "without-rowid") { v -> change("rowid") { it.copy(withoutRowid = v) } }
    }
    ColorRow(editor, setOf(id), table.color)
    Memberships(editor, id)
}

fun foreignKeyColumns(editor: EditorState, table: Table): Set<String> =
    editor.diagram.relationships.filter { it.childTableId == table.id }.flatMap { r -> r.columns.map { it.childColumnId } }.toSet()

/** Adds a column behind the selected one and puts the cursor into its name. */
@Composable
fun AddColumnButton(editor: EditorState, table: Table) {
    TextButton(onClick = {
        var newId: String? = null
        editor.edit { d -> DiagramEdits.addColumn(d, table.id, editor.focusedColumnId).also { newId = it.second }.first }
        editor.focusedColumnId = newId
        editor.focusColumnName = newId
    }) { Text(Txt.common.addColumn) }
}

/** Moves and deletes [column]; disabled without one. */
@Composable
fun ColumnActions(editor: EditorState, table: Table, column: Column?) {
    val position = table.columns.indexOfFirst { it.id == column?.id }
    fun move(by: Int) = column?.let { c -> editor.edit { DiagramEdits.moveColumn(it, table.id, c.id, by) } }
    ActionIcon(RowAction.UP, Txt.propertiesPanel.up, enabled = position > 0) { move(-1) }
    ActionIcon(RowAction.DOWN, Txt.propertiesPanel.down, enabled = position in 0..<table.columns.lastIndex) { move(1) }
    ActionIcon(RowAction.REMOVE, Txt.common.delete, enabled = position >= 0) {
        column?.let { c -> editor.edit { DiagramEdits.deleteColumns(it, table.id, setOf(c.id)) } }
        editor.focusedColumnId = null
        editor.focusCanvas()
    }
}

@Composable
fun ColumnHeader() {
    Row(Modifier.padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderCell("PK", Modifier.width(24.dp), Txt.propertiesPanel.primaryKeyTooltip)
        HeaderCell(Txt.common.name, Modifier.weight(1f))
        HeaderCell(Txt.common.type, Modifier.weight(1f))
        HeaderCell("NN", Modifier.width(24.dp), Txt.propertiesPanel.notNullTooltip)
        HeaderCell("U", Modifier.width(24.dp), Txt.propertiesPanel.uniqueTooltip)
    }
}

/** The row of [partId], which comes into view when [EditorState.scrollToPart] names it. */
@Composable
fun Modifier.scrollTarget(editor: EditorState, partId: String): Modifier {
    val row = remember { BringIntoViewRequester() }
    LaunchedEffect(editor.scrollToPart) {
        if (editor.scrollToPart == partId) {
            try {
                withFrameNanos { } // the row has just been expanded: its height is known after the layout
                row.bringIntoView()
            } finally {
                // also when another element is selected meanwhile; a newer request stays
                if (editor.scrollToPart == partId) editor.scrollToPart = null
            }
        }
    }
    return bringIntoViewRequester(row)
}

/** A column in the grid of a table; [details]: the selected one shows its other properties below, otherwise they stand elsewhere. */
@Composable
fun ColumnRow(editor: EditorState, table: Table, c: Column, foreignKey: Boolean, details: Boolean = true) {
    val expanded = editor.focusedColumnId == c.id
    fun change(key: String, f: (Column) -> Column) = editor.edit("${table.id}.${c.id}.$key") { DiagramEdits.updateColumn(it, table.id, c.id, f) }
    val columnErrors = editor.errors.filter { it.columnId == c.id }.mapNotNull { it.field }.toSet()
    // "+ Spalte" puts the cursor into the name of the new column
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(editor.focusColumnName) {
        if (editor.focusColumnName == c.id) {
            nameFocus.requestFocus()
            editor.focusColumnName = null
        }
    }
    val typeFocus = remember { FocusRequester() }
    LaunchedEffect(editor.focusColumnType) {
        if (editor.focusColumnType == c.id) {
            typeFocus.requestFocus()
            editor.focusColumnType = null
        }
    }

    Column(
        Modifier.fillMaxWidth().scrollTarget(editor, c.id)
            .background(if (expanded) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, RoundedCornerShape(4.dp))
            .onFocusEvent { if (it.hasFocus) editor.focusedColumnId = c.id }
            .clickable { editor.focusedColumnId = if (expanded && details) null else c.id }
            .padding(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallCheckbox(c.primaryKey, Modifier.width(24.dp)) { v -> change("pk") { it.copy(primaryKey = v, notNull = v || it.notNull) } }
            val nameColor = when {
                c.primaryKey -> extraColors.primaryKey
                foreignKey -> extraColors.foreignKey
                else -> MaterialTheme.colorScheme.onSurface
            }
            CompactField(c.name, { v -> change("name") { it.copy(name = v) } }, Modifier.weight(1f), color = nameColor,
                error = ModelCheck.Field.NAME in columnErrors, selectAllOnFocus = DiagramEdits.isGeneratedName(c.name),
                focusRequester = nameFocus, tag = "name-${c.id}")
            Spacer(Modifier.width(4.dp))
            CompactField(c.type, { v -> change("type") { it.copy(type = v) } }, Modifier.weight(1f),
                suggestions = { DialectConfig.of(editor.diagram.database).typeSystem.suggest(it, editor.diagram) }, openable = true, likeliest = { DialectConfig.of(editor.diagram.database).typeSystem.likeliest(it, editor.diagram) }, focusRequester = typeFocus, tag = "type-${c.id}", error = ModelCheck.Field.TYPE in columnErrors)
            SmallCheckbox(c.notNull, Modifier.width(24.dp)) { v -> change("nn") { it.copy(notNull = v) } }
            SmallCheckbox(c.unique, Modifier.width(24.dp)) { v -> change("unique") { it.copy(unique = v) } }
        }
        // a line of their own: beside a field they would seem to be about its value
        if (expanded && details) Row(Modifier.align(Alignment.End)) { ColumnActions(editor, table, c) }
        if (expanded && details) ColumnDetails(editor, table, c, foreignKey, Modifier.padding(start = 24.dp, top = 4.dp, bottom = 4.dp))
    }
}

@Composable
fun ColumnDetails(editor: EditorState, table: Table, c: Column, foreignKey: Boolean, modifier: Modifier = Modifier) {
    fun change(key: String, f: (Column) -> Column) = editor.edit("${table.id}.${c.id}.$key") { DiagramEdits.updateColumn(it, table.id, c.id, f) }
    Column(modifier) {
        if (foreignKey) Text(Txt.propertiesPanel.foreignKeyColumn, style = MaterialTheme.typography.bodySmall, color = extraColors.foreignKey)
        val expression = c.default is ColumnDefault.Expression
        val defaultText = when (val d = c.default) {
            is ColumnDefault.Literal -> d.value
            is ColumnDefault.Expression -> d.sql
            null -> ""
        }
        fun default(text: String, asExpression: Boolean): ColumnDefault? = when {
            text.isEmpty() -> null
            asExpression -> ColumnDefault.Expression(text)
            else -> ColumnDefault.Literal(text)
        }
        Text(Txt.propertiesPanel.defaultValue, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        run {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompactField(defaultText, { v -> change("default") { it.copy(default = default(v, expression)) } }, Modifier.weight(1f),
                    placeholder = Txt.propertiesPanel.noDefault, outputTransformation = if (expression) sqlColors(editor) else null)
                SmallCheckbox(expression, Modifier.width(24.dp)) { v -> change("defaultKind") { it.copy(default = default(defaultText, v)) } }
                Text("SQL", style = MaterialTheme.typography.bodySmall)
            }
        }
        // only integer types can be identity columns; a column that has one keeps the choice open to remove it
        val config = DialectConfig.of(editor.diagram.database)
        val identityPossible = config.typeSystem.identityAllowed(c.type)
        val kinds = (config.keyGeneration + listOfNotNull(c.identity)).distinct()
        if (kinds.isNotEmpty()) Choice(
            if (Identity.AUTOINCREMENT in kinds) "Autoincrement" else "Identity", c.identity, listOf(null) + kinds,
            { v -> v?.let { if (it == Identity.AUTOINCREMENT) config.autoIncrementKeyword else it.sql.removePrefix("GENERATED ").removeSuffix(" AS IDENTITY") } ?: Txt.propertiesPanel.none },
            enabled = identityPossible || c.identity != null,
        ) { v ->
            change("identity") { it.copy(identity = v, notNull = v != null || it.notNull) }
        }
        if (kinds.isNotEmpty() && !identityPossible && c.identity == null) {
            Text(
                if (Identity.AUTOINCREMENT in kinds && !config.features.keyGenerationStartsKey) Txt.propertiesPanel.autoincrementOnlyIntegerPrimaryKey
                else if (Identity.AUTOINCREMENT in kinds) Txt.propertiesPanel.onlyOneColumnPerTable(autoIncrementKeyword = config.autoIncrementKeyword, list = config.types.identityTypes.joinToString())
                else Txt.propertiesPanel.identityOnly(list = config.types.identityTypes.joinToString()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 96.dp),
            )
        }
        Labeled(Txt.common.comment) {
            CompactField(c.comment, { v -> change("comment") { it.copy(comment = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
        }
    }
}

// ------------------------------------------------------------ Note and relationship

@Composable
private fun NoteProperties(editor: EditorState, note: Note) {
    ColorRow(editor, setOf(note.id), note.color)
    Memberships(editor, note.id)
    CompactField(note.text, { v -> editor.edit("${note.id}.text") { DiagramEdits.updateNote(it, note.id) { n -> n.copy(text = v) } } },
        Modifier.fillMaxWidth(), singleLine = false, minLines = 6, tag = "element-name")
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(Txt.propertiesPanel.deleteNote) }
}

@Composable
private fun ViewProperties(editor: EditorState, v: Table) {
    TableNameField(editor, v)
    TableSchemaField(editor, v)
    ViewGeneralFields(editor, v)
    ViewQueryField(editor, v, minLines = 8)
    ViewQueryHints(editor, v)
    Spacer(Modifier.height(12.dp))
    ViewColumnList(editor, v)
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(Txt.propertiesPanel.deleteView) }
}

/** What concerns the view as a whole, besides name and schema: comment, color, categories, switches of the database. */
@Composable
fun ViewGeneralFields(editor: EditorState, v: Table) {
    val id = v.id
    val definition = v.view!!
    val config = DialectConfig.of(editor.diagram.database)
    fun change(key: String, f: (Table) -> Table) = editor.edit("$id.$key") { DiagramEdits.updateTable(it, id, f) }
    Labeled(Txt.common.comment) {
        CompactField(v.comment, { s -> change("comment") { it.copy(comment = s) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
    }
    ColorRow(editor, setOf(id), v.color)
    Memberships(editor, id)
    if (config.features.materializedViews || definition.materialized) {
        CheckLine(Txt.propertiesPanel.materializedResultStored, definition.materialized, "materialized") { m ->
            change("mat") { it.copy(view = definition.copy(materialized = m)) }
        }
    }
    if ((config.features.securityInvokerViews && !definition.materialized) || definition.securityInvoker) {
        CheckLine(Txt.propertiesPanel.securityInvoker, definition.securityInvoker, "security-invoker") { v ->
            change("invoker") { it.copy(view = definition.copy(securityInvoker = v)) }
        }
    }
}

@Composable
fun ViewQueryField(editor: EditorState, v: Table, minLines: Int, textStyle: TextStyle = MaterialTheme.typography.bodyMedium) {
    val id = v.id
    val definition = v.view!!
    fun change(key: String, f: (Table) -> Table) = editor.edit("$id.$key") { DiagramEdits.updateTable(it, id, f) }
    Labeled(Txt.propertiesPanel.querySqlAfter) {
        CompactField(
            definition.sql, { s -> change("sql") { it.copy(view = it.view!!.copy(sql = s)) } }, Modifier.fillMaxWidth().testTag("view-sql"),
            singleLine = false, minLines = minLines, textStyle = textStyle, placeholder = "SELECT … FROM …", outputTransformation = sqlColors(editor),
        )
    }
}

/** The columns follow the query (EditorState.edit refreshes them); by hand only if it cannot be analyzed. */
@Composable
private fun viewAnalysis(editor: EditorState, v: Table): ViewAnalysis = remember(editor.diagram, v.id, Texts.language) { ViewColumns.analyze(editor.diagram, v) }

/** What the analysis of the query could not settle. */
@Composable
fun ViewQueryHints(editor: EditorState, v: Table) {
    val analysis = viewAnalysis(editor, v)
    when (analysis) {
        is ViewAnalysis.Columns -> analysis.hints.forEach { Hint(it) }
        is ViewAnalysis.Failed -> if (v.view!!.sql.isNotBlank()) Hint(Txt.propertiesPanel.pleaseMaintainColumnsHand(message = analysis.message))
    }
}

@Composable
fun ViewColumnList(editor: EditorState, v: Table) {
    val id = v.id
    fun column(c: Column, key: String, f: (Column) -> Column) = editor.edit("$id.${c.id}.$key") { DiagramEdits.updateColumn(it, id, c.id, f) }
    val derived = (viewAnalysis(editor, v) as? ViewAnalysis.Columns)?.columns
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Txt.common.columns, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (derived == null) TextButton(onClick = { editor.edit { d -> DiagramEdits.addColumn(d, id).first } }) { Text(Txt.common.addColumn) }
    }
    Text(
        if (derived != null) Txt.propertiesPanel.derivedQueryTypeCanOnly
        else Txt.propertiesPanel.maintainedHandLongQueryCannot,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (v.columns.isNotEmpty()) Row(Modifier.padding(top = 4.dp)) {
        HeaderCell(Txt.common.name, Modifier.weight(1f))
        HeaderCell(Txt.common.type, Modifier.weight(1f))
        HeaderCell(Txt.common.comment, Modifier.weight(1.3f))
        if (derived == null) Spacer(Modifier.width(44.dp))
    }
    v.columns.forEachIndexed { i, c ->
        val typeDerived = derived?.getOrNull(i)?.type != null
        Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (derived != null) {
                Text(c.name, Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                CompactField(c.name, { s -> column(c, "name") { it.copy(name = s) } }, Modifier.weight(1f))
            }
            if (typeDerived) {
                Text(c.type, Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                CompactField(c.type, { s -> column(c, "type") { it.copy(type = s) } }, Modifier.weight(1f), placeholder = "?", suggestions = { DialectConfig.of(editor.diagram.database).typeSystem.suggest(it, editor.diagram) }, openable = true, likeliest = { DialectConfig.of(editor.diagram.database).typeSystem.likeliest(it, editor.diagram) })
            }
            CompactField(c.comment, { s -> column(c, "comment") { it.copy(comment = s) } }, Modifier.weight(1.3f).testTag("view-column-comment-$i"))
            if (derived == null) {
                ActionIcon(RowAction.UP, Txt.propertiesPanel.up, enabled = i > 0) { editor.edit { DiagramEdits.moveColumn(it, id, c.id, -1) } }
                ActionIcon(RowAction.REMOVE, Txt.propertiesPanel.remove) { editor.edit { DiagramEdits.deleteColumns(it, id, setOf(c.id)) }; editor.focusCanvas() }
            }
        }
    }
}

@Composable
private fun CategoryProperties(editor: EditorState, c: Category) {
    val d = editor.diagram
    fun change(key: String, f: (Category) -> Category) = editor.edit("${c.id}.$key") { CategoryEdits.update(it, c.id, f) }
    Labeled(Txt.common.name) {
        CompactField(c.name, { v -> change("name") { it.copy(name = v) } }, Modifier.fillMaxWidth().leaveOnEnter(editor), selectAllOnFocus = DiagramEdits.isGeneratedName(c.name), tag = "element-name")
    }
    ColorRow(editor, setOf(c.id), c.color)
    Spacer(Modifier.height(8.dp))
    Text(Txt.propertiesPanel.containsElement(nodeIdsCount = c.nodeIds.size), style = MaterialTheme.typography.titleSmall)
    c.nodeIds.forEach { id ->
        val label = d.table(id)?.name ?: d.notes.firstOrNull { it.id == id }?.text?.lineSequence()?.first()?.take(40)?.let { Txt.propertiesPanel.note(text = it) } ?: return@forEach
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            ActionIcon(RowAction.REMOVE, Txt.propertiesPanel.remove) { editor.edit { CategoryEdits.setMembership(it, c.id, listOf(id), member = false) }; editor.focusCanvas() }
        }
    }
    Text(
        Txt.propertiesPanel.tablesNotesJoinCategoryVia,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    if (c.bounds != null && c.nodeIds.isNotEmpty()) {
        TinyButton(Txt.propertiesPanel.fitAreaContent) { change("bounds") { it.copy(bounds = null) }; editor.focusCanvas() }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = { editor.edit { DiagramEdits.delete(it, setOf(c.id)) }; editor.focusCanvas() }) { Text(Txt.propertiesPanel.deleteCategory) }
    Text(Txt.propertiesPanel.tablesNotesKept, style = MaterialTheme.typography.bodySmall)
}

/** Check boxes for the categories a table or note belongs to. */
@Composable
private fun Memberships(editor: EditorState, nodeId: String) {
    val categories = editor.diagram.categories
    if (categories.isEmpty()) return
    Labeled(Txt.common.categoriesLabel) {
        categories.forEach { c ->
            val member = nodeId in c.nodeIds
            fun toggle() = editor.edit { CategoryEdits.setMembership(it, c.id, listOf(nodeId), !member) }
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.clickable { toggle() }.padding(vertical = 2.dp),
            ) {
                SmallCheckbox(member, Modifier.width(24.dp)) { toggle() }
                Text(c.name, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun NoteConnectionProperties(editor: EditorState, c: NoteConnection) {
    val d = editor.diagram
    fun label(id: String) = d.table(id)?.let { Txt.common.tableNamed(name = it.name) }
        ?: d.notes.firstOrNull { it.id == id }?.let { Txt.propertiesPanel.note(text = it.text.lineSequence().first().take(40)) } ?: "?"
    Text("${label(c.noteId)} → ${label(c.targetId)}")
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(Txt.propertiesPanel.deleteConnection) }
}

@Composable
private fun RelationshipProperties(editor: EditorState, r: Relationship) {
    val d = editor.diagram
    val parent = d.table(r.parentTableId)
    val child = d.table(r.childTableId)
    fun change(key: String, f: (Relationship) -> Relationship) = editor.edit("${r.id}.$key") { DiagramEdits.updateRelationship(it, r.id, f) }

    Text(Txt.common.parentChild(parentName = parent?.name, childName = child?.name))
    r.columns.forEach { p ->
        Text("${child?.column(p.childColumnId)?.name} → ${parent?.column(p.parentColumnId)?.name}",
            style = MaterialTheme.typography.bodySmall, color = extraColors.foreignKey)
    }
    ElementHints(editor, editor.issues.filter { it.elementId == r.id }, editor.missingForeignKeyIndexes.filter { it.id == r.id })
    Spacer(Modifier.height(8.dp))
    Labeled(Txt.propertiesPanel.constraintName) {
        CompactField(r.name.orEmpty(), { v -> change("name") { it.copy(name = v.ifBlank { null }) } }, Modifier.fillMaxWidth(),
            placeholder = Txt.common.assignedDatabase)
    }
    val supported = DialectConfig.of(d.database).features.referentialActions
    val actions = listOf(null) + ReferentialAction.entries.filter { it in supported || it == r.onUpdate || it == r.onDelete }
    Choice("ON UPDATE", r.onUpdate, actions, { it?.sql ?: Txt.propertiesPanel.defaultNoAction }) { v -> change("onUpdate") { it.copy(onUpdate = v) } }
    Choice("ON DELETE", r.onDelete, actions, { it?.sql ?: Txt.propertiesPanel.defaultNoAction }) { v -> change("onDelete") { it.copy(onDelete = v) } }
    Choice(Txt.propertiesPanel.parent, r.parentCardinality, Cardinality.entries, { it.notation }) { v -> change("pc") { it.copy(parentCardinality = v) } }
    Choice(Txt.propertiesPanel.child, r.childCardinality, Cardinality.entries, { it.notation }) { v -> change("cc") { it.copy(childCardinality = v) } }
    Labeled(Txt.propertiesPanel.line) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // a self relationship's loop is always rectangular; its corner is dragged on the canvas
            if (r.parentTableId != r.childTableId) TinyButton(Txt.common.orthogonal) { editor.orthogonalize(r.id); editor.focusCanvas() }
            TinyButton(Txt.propertiesPanel.reset) { editor.edit { DiagramEdits.resetRoute(it, r.id) }; editor.focusCanvas() }
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp).clickable { change("owns") { it.copy(ownsColumns = !it.ownsColumns) } },
    ) {
        SmallCheckbox(r.ownsColumns, Modifier.width(24.dp)) { v -> change("owns") { it.copy(ownsColumns = v) } }
        Text(Txt.propertiesPanel.deleteFkColumnsRelationship, style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(Txt.propertiesPanel.deleteRelationship) }
    Text(
        if (r.ownsColumns) Txt.propertiesPanel.alsoRemovesRelatedFkColumns else Txt.propertiesPanel.fkColumnsKept,
        style = MaterialTheme.typography.bodySmall,
    )
}

// ------------------------------------------------------------ Building blocks

/** Enter ends a name: the keys of the canvas work again. */
fun Modifier.leaveOnEnter(editor: EditorState) = onPreviewKeyEvent { e ->
    (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)).also { if (it) editor.focusCanvas() }
}

/** Placeholder of the schema field: what a table without a schema of its own gets. */
private fun schemaPlaceholder(d: Diagram): String =
    d.defaultSchema?.ifBlank { null }?.let { Txt.propertiesPanel.default(default = it) } ?: Txt.propertiesPanel.defaultConnectionSchema

/** Schemas in use and the usual one of the database that go on from [text]. */
private fun suggestSchemas(d: Diagram, text: String): List<String> =
    (d.schemasInUse + listOfNotNull(DialectConfig.of(d.database).identifiers.defaultSchema)).distinct()
        .filter { it.startsWith(text.trim(), ignoreCase = true) && it != text }

/** The diagram's default schema, and the tables that have another one: select them to change their schema together. */
@Composable
fun DefaultSchemaSection(editor: EditorState) {
    val d = editor.diagram
    if (!DialectConfig.of(d.database).features.schemas) return
    val focus = remember { FocusRequester() }
    LaunchedEffect(editor.focusDefaultSchema) {
        if (editor.focusDefaultSchema) {
            focus.requestFocus()
            editor.focusDefaultSchema = false
        }
    }
    Labeled(Txt.propertiesPanel.defaultSchema) {
        CompactField(
            d.defaultSchema.orEmpty(), { v -> editor.edit("default-schema") { it.copy(defaultSchema = v.ifBlank { null }) } }, Modifier.fillMaxWidth(),
            placeholder = Txt.propertiesPanel.connectionSchema, suggestions = { suggestSchemas(d, it) }, tag = "default-schema", focusRequester = focus,
        )
    }
    val own = d.tables.filter { !it.schema.isNullOrBlank() }.groupBy { it.schema!! }.entries.sortedBy { it.key }
    if (own.isNotEmpty()) {
        Text(Txt.propertiesPanel.ownSchemas, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        own.forEach { (schema, tables) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Txt.propertiesPanel.schemaTables(schema = schema, count = tables.size), Modifier.weight(1f))
                TextButton(onClick = { editor.showElements(tables.map { it.id }.toSet()) }, Modifier.testTag("select-schema-$schema")) { Text(Txt.propertiesPanel.selectTables) }
            }
        }
        IntoDefaultSchemaButton(editor, own.map { it.value }.flatten(), Txt.propertiesPanel.allIntoDefaultSchema)
    }
    Spacer(Modifier.height(8.dp))
}

/** The extensions the model lists (PostgreSQL), and those the export creates anyway because tables use them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionsSection(editor: EditorState) {
    val d = editor.diagram
    val config = DialectConfig.of(d.database)
    if (!config.hasExtensions) return
    Labeled(Txt.propertiesPanel.extensions) {
        Column {
            if (d.extensions.isNotEmpty()) {
                FlowRow(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    d.extensions.forEach { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, style = MaterialTheme.typography.bodyMedium)
                            ActionIcon(RowAction.REMOVE, Txt.propertiesPanel.remove, Modifier.testTag("remove-extension-$name")) {
                                editor.edit { it.copy(extensions = it.extensions - name) }
                                editor.focusCanvas()
                            }
                        }
                    }
                }
            }
            ExtensionChoice(remember(d) { config.extensionChoices(d) }, remember(d) { config.extensionsUsed(d).map { it.name } }, config::extensionName) { name ->
                editor.edit { it.copy(extensions = (it.extensions + name).distinct()) }
            }
        }
    }
    val detected = remember(d) { config.extensionsDetected(d).map { it.name } - d.extensions.toSet() }
    if (detected.isNotEmpty()) {
        Text(
            Txt.propertiesPanel.extensionsDetected(names = detected.joinToString(", ")), Modifier.testTag("extensions-detected"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(8.dp))
}

/**
 * Drop-down list of the extensions in [choices] with a field on top: typing filters the list, and a name that is not in it can be
 * added too ([nameOf] reads it as SQL does). ↑/↓ choose, Enter takes over. For one of [present], which the export creates already,
 * no entry is marked, so that Enter does not add a similar one.
 */
@Composable
private fun ExtensionChoice(choices: List<String>, present: List<String>, nameOf: (String) -> String, onAdd: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    // chosen with the arrow keys; null = none yet
    var chosen by remember { mutableStateOf<Int?>(null) }
    val button = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val name = nameOf(typed)
    val quoted = '"' in typed
    val matches = choices.filter { !(quoted && name.isBlank()) && it.contains(name, ignoreCase = !quoted) }.sortedBy { !it.startsWith(name, ignoreCase = true) }
    // a name of its own comes last, so that Enter prefers a known one that begins like it
    val own = name.takeIf { it.isNotBlank() && EXTENSION_NAME.matches(typed.trim()) && it !in choices && it !in present }
    val options = matches + listOfNotNull(own)
    val active = chosen?.coerceAtMost(options.lastIndex) ?: if (name in present) -1 else 0
    fun show() {
        typed = ""
        chosen = null
        open = true
    }
    fun close() {
        open = false
        button.requestFocus()
    }
    fun add(option: String) {
        // the menu still takes keys and clicks while it fades out
        if (!open) return
        close()
        onAdd(option)
    }
    Box(Modifier.fillMaxWidth()) {
        Text(
            Txt.propertiesPanel.addExtension + " ▾",
            Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                .focusRequester(button).clickable(onClick = ::show).testTag("add-extension").padding(horizontal = 6.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium, maxLines = 1,
        )
        DropdownMenu(expanded = open, onDismissRequest = ::close) {
            LaunchedEffect(Unit) { field.requestFocus() }
            // only the list below the field scrolls; the marked entry stays in view
            val scroll = rememberScrollState()
            val marked = remember { BringIntoViewRequester() }
            LaunchedEffect(active) { marked.bringIntoView() }
            Box(
                Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp).width(260.dp).onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (e.key == Key.Escape) {
                        close()
                        return@onPreviewKeyEvent true
                    }
                    if (options.isEmpty()) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionDown -> { chosen = (active + 1) % options.size; true }
                        Key.DirectionUp -> { chosen = if (active <= 0) options.lastIndex else active - 1; true }
                        Key.Enter, Key.NumPadEnter -> { options.getOrNull(active)?.let(::add); true }
                        else -> false
                    }
                },
            ) {
                CompactField(typed, { typed = it; chosen = null }, Modifier.fillMaxWidth(), placeholder = Txt.propertiesPanel.extensionsPlaceholder, tag = "extension-name", focusRequester = field)
            }
            if (name in present) {
                Text(
                    Txt.propertiesPanel.extensionPresent(name = name), Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val height = minOf(32.dp * options.size, 320.dp)
            Box(Modifier.width(276.dp).height(height)) {
                Column(Modifier.verticalScroll(scroll)) {
                    options.forEachIndexed { i, option ->
                        DropdownMenuItem(
                            text = { Text(if (option == own) Txt.propertiesPanel.addOwnExtension(name = option) else option) }, onClick = { add(option) },
                            modifier = (if (i == active) Modifier.bringIntoViewRequester(marked) else Modifier).height(32.dp)
                                .background(if (i == active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
                        )
                    }
                }
                if (scroll.maxValue > 0) {
                    VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).height(height).padding(end = 2.dp).testTag("extension-scrollbar"))
                }
            }
        }
    }
}

/** A name as in SQL: in complete quotes, or without any and without a comma. */
private val EXTENSION_NAME = Regex("""[^",]+|"([^"]|"")++"""")

/** Takes the schema of their own from [tables], so that they are in the diagram's default one. */
@Composable
private fun IntoDefaultSchemaButton(editor: EditorState, tables: List<Table>, label: String) {
    TextButton(onClick = {
        editor.edit { DiagramEdits.setSchema(it, tables.map { t -> t.id }.toSet(), null) }
        editor.say { Txt.propertiesPanel.movedIntoDefaultSchema(count = tables.size) }
        editor.focusCanvas()
    }, Modifier.testTag("into-default-schema")) { Text(label) }
}

/** Schema of several selected tables and views at once. */
@Composable
private fun CommonSchema(editor: EditorState, tables: List<Table>) {
    val d = editor.diagram
    val own = tables.filter { !it.schema.isNullOrBlank() }
    if (tables.isEmpty() || (!DialectConfig.of(d.database).features.schemas && own.isEmpty())) return
    val ids = tables.map { it.id }.toSet()
    val schemas = tables.map { it.schema?.ifBlank { null } }.distinct()
    // a field of its own per selection: the text of one must never reach the tables of the next
    key(ids) {
        Labeled(Txt.propertiesPanel.schema) {
            CompactField(
                schemas.singleOrNull().orEmpty(), { v -> editor.edit("schema.${ids.sorted()}") { DiagramEdits.setSchema(it, ids, v) } }, Modifier.fillMaxWidth(),
                placeholder = if (schemas.size > 1) Txt.propertiesPanel.differentSchemas else schemaPlaceholder(d),
                suggestions = { suggestSchemas(d, it) }, tag = "common-schema",
            )
        }
    }
    if (own.isNotEmpty()) IntoDefaultSchemaButton(editor, own, Txt.propertiesPanel.intoDefaultSchema)
}

/** Check box with a label; the whole row toggles. */
@Composable
fun CheckLine(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp).clickable { onChange(!checked) }.testTag(tag),
    ) {
        SmallCheckbox(checked, Modifier.width(24.dp), onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun HeaderCell(text: String, modifier: Modifier, tooltip: String? = null) {
    val cell = @Composable { Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    if (tooltip == null) cell() else Tooltip(tooltip, cell)
}

@Composable
fun Labeled(label: String, content: @Composable () -> Unit) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
    content()
}

/**
 * Compact input field (Material text fields are too tall for a column grid).
 * The field keeps its own text state; external model changes (e.g. undo) are picked up,
 * input goes to the model via [onChange].
 */
@Composable
fun CompactField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    placeholder: String = "",
    color: Color = MaterialTheme.colorScheme.onSurface,
    /** Completion while typing (e.g. column types): ↑/↓ choose, Enter or Tab take over, Esc closes. */
    suggestions: ((String) -> List<String>)? = null,
    /** The [suggestions] for an empty text are the whole list: ▾ or ↓ opens it, and so does the empty field when it gets the focus. */
    openable: Boolean = false,
    /** The one of the [suggestions] for a typed text that is marked, so that Enter takes it; default: the first. */
    likeliest: ((String) -> String?)? = null,
    /** Test tag of the input itself (with [suggestions], [modifier] belongs to a surrounding box). */
    tag: String? = null,
    /** Invalid input (model check): red frame. */
    error: Boolean = false,
    /**
     * Marks the whole text when the field gets the focus, also by a click, so that typing replaces it
     * (for generated names such as `column1`).
     */
    selectAllOnFocus: Boolean = false,
    focusRequester: FocusRequester? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    /** Colors of the text while it is shown, e.g. [sqlColors]. */
    outputTransformation: OutputTransformation? = null,
) {
    val state = rememberTextFieldState(value)
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onChange)
    // suggestions appear only after typing, not when a field with a text merely gets the focus
    var dismissed by remember { mutableStateOf(true) }
    // the whole list is open, whatever the field holds
    var whole by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // the marked suggestion: by its text, as the list can change its order while it is open; null = the first one ([markFirst]) or none
    var mark by remember { mutableStateOf<String?>(null) }
    var markFirst by remember { mutableStateOf(true) }
    var accepted by remember { mutableStateOf<String?>(null) }
    // typed texts the model has got, but which have not come back as [value] yet
    val sent = remember { mutableListOf<String>() }
    // the [value] the effect below has seen last
    var seen by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        // an echo of what was typed: the field may be further already, and setting it back would lose letters (#225)
        val echo = sent.lastIndexOf(value)
        if (echo >= 0) sent.subList(0, echo + 1).clear()
        else {
            sent.clear()
            if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
        }
        seen = value
    }
    fun markAll() = state.edit { selection = TextRange(0, length) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != (sent.lastOrNull() ?: currentValue)) {
                sent += it
                currentOnChange(it)
                // typed and taken back at once: [value] never changes, and a later redo to the same text is no echo.
                // A new [value] not yet seen above is one: forgotten here, it would set the field back (#250)
                scope.launch {
                    repeat(2) { withFrameNanos { } }
                    if (sent.lastOrNull() == currentValue && seen == currentValue) sent.clear()
                }
                if (it != accepted) {
                    dismissed = false
                    whole = false
                    // nothing typed, nothing marked: Enter and Tab must not put a value into a field just emptied
                    mark = if (it.isBlank()) null else likeliest?.invoke(it)
                    markFirst = it.isNotBlank()
                }
            }
        }
    }
    val options = if (suggestions != null && focused && !dismissed) suggestions(if (whole) "" else state.text.toString()) else emptyList()
    val active = if (mark == null && markFirst) 0 else options.indexOf(mark)
    fun openWhole() {
        whole = true
        dismissed = false
        markFirst = false
        // the type it has is only shown; taking it over changes nothing, not even the spelling
        mark = suggestions?.invoke("").orEmpty().firstOrNull { it.equals(state.text.toString().trim(), ignoreCase = true) }
    }
    fun accept(option: String) {
        accepted = option
        dismissed = true
        state.setTextAndPlaceCursorAtEnd(option)
    }
    val ownFocus = remember { FocusRequester() }
    val field = @Composable { m: Modifier ->
        BasicTextField(
            state = state,
            modifier = m
                .let { if (tag != null) it.testTag(tag) else it }
                .let { if (focusRequester != null) it.focusRequester(focusRequester) else if (openable) it.focusRequester(ownFocus) else it }
                .onFocusChanged {
                    if (it.isFocused && !focused && selectAllOnFocus) markAll()
                    if (!it.isFocused) dismissed = true
                    else if (!focused && openable && state.text.isBlank()) openWhole()
                    focused = it.isFocused
                }
                .let {
                    if (!selectAllOnFocus) it
                    // a click places the caret on release, after the focus event: mark everything again after that
                    else it.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val focusing = !focused
                            if (waitForUpOrCancellation(PointerEventPass.Initial) != null && focusing) scope.launch { markAll() }
                        }
                    }
                }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    if (options.isEmpty()) return@onPreviewKeyEvent (openable && e.key == Key.DirectionDown).also { if (it) openWhole() }
                    when (e.key) {
                        Key.DirectionDown -> { mark = options[(active + 1) % options.size]; true }
                        Key.DirectionUp -> { mark = options[if (active <= 0) options.lastIndex else active - 1]; true }
                        Key.Enter, Key.NumPadEnter, Key.Tab -> {
                            val option = options.getOrNull(active)
                            if (option != null && !option.equals(state.text.toString().trim(), ignoreCase = true)) {
                                accept(option)
                                true
                            } else {
                                // nothing to take over: Tab goes on to the next field
                                dismissed = true
                                e.key != Key.Tab
                            }
                        }
                        Key.Escape -> { dismissed = true; true }
                        else -> false
                    }
                }
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp))
                .border(
                    if (error || focused) 1.5.dp else 1.dp,
                    when {
                        error -> MaterialTheme.colorScheme.error
                        focused -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.outlineVariant
                    },
                    RoundedCornerShape(4.dp),
                )
                .padding(start = 6.dp, end = if (openable) 18.dp else 6.dp, top = 4.dp, bottom = 4.dp),
            // a text of several lines in a one-line field would lose its colors (and is hard to read)
            lineLimits = if (singleLine && (outputTransformation == null || '\n' !in value)) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minHeightInLines = minLines),
            textStyle = textStyle.copy(color = color),
            outputTransformation = outputTransformation,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorator = { inner ->
                Box {
                    if (state.text.isEmpty() && placeholder.isNotEmpty()) {
                        Text(placeholder, style = textStyle, color = extraColors.placeholder)
                    }
                    inner()
                }
            },
        )
    }
    if (suggestions == null) {
        field(modifier)
        return
    }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Box(modifier.onGloballyPositioned { bounds = it.boundsInWindow() }) {
        field(Modifier.fillMaxWidth())
        if (openable) {
            val focus = focusRequester ?: ownFocus
            Text(
                "▾",
                // not reached with Tab: ↓ in the field does the same
                Modifier.align(Alignment.CenterEnd).focusProperties { canFocus = false }.clickable(role = Role.Button) {
                    if (options.isNotEmpty()) dismissed = true
                    else {
                        focus.requestFocus()
                        openWhole()
                    }
                }.let { if (tag != null) it.testTag("$tag-open") else it }.padding(horizontal = 4.dp, vertical = 3.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (options.isNotEmpty()) {
            // not focusable: typing continues in the field
            Popup(popupPositionProvider = BelowOrAbove, properties = PopupProperties(focusable = false)) {
                // in a low window the list is as high as the larger side allows, so that it never covers the field
                val window = LocalWindowInfo.current.containerSize.height
                val room = with(LocalDensity.current) { maxOf(bounds.top, window - bounds.bottom).toDp() }
                val marked = remember { BringIntoViewRequester() }
                LaunchedEffect(active, options) { if (active in options.indices) marked.bringIntoView() }
                ScrollColumn(
                    Modifier.testTag("suggestions").width(IntrinsicSize.Max).widthIn(min = 160.dp).heightIn(max = room.coerceIn(60.dp, 320.dp))
                        .shadow(4.dp, RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                        .padding(vertical = 2.dp),
                ) {
                    options.forEachIndexed { i, option ->
                        Text(
                            option,
                            (if (i == active) Modifier.bringIntoViewRequester(marked) else Modifier).fillMaxWidth()
                                .background(if (i == active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .clickable { accept(option) }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** A list below its field, or above it where the window has no room below. */
private object BelowOrAbove : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val above = anchorBounds.top - popupContentSize.height
        val fitsBelow = anchorBounds.bottom + popupContentSize.height <= windowSize.height
        return IntOffset(
            anchorBounds.left.coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0),
            if (fitsBelow || above < 0) anchorBounds.bottom else above,
        )
    }
}

@Composable
fun SmallCheckbox(checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Checkbox(checked, onChange, Modifier.size(20.dp))
        }
    }
}

@Composable
fun <T> Choice(label: String, value: T, options: List<T>, text: (T) -> String, enabled: Boolean = true, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
        Box {
            TextButton(onClick = { open = true }, enabled = enabled) { Text(text(value) + if (enabled) " ▾" else "") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(text(option)) }, onClick = { open = false; onSelect(option) })
                }
            }
        }
    }
}

/** Drop-down list without a label, e.g. for columns in an index. */
@Composable
fun <T> Dropdown(text: String, options: List<T>, optionText: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Text(
            "$text ▾",
            Modifier.fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                .clickable { open = true }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option -> DropdownMenuItem(text = { Text(optionText(option)) }, onClick = { open = false; onSelect(option) }) }
        }
    }
}

/** Small text button in a row. */
@Composable
fun TinyButton(label: String, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clickable(onClick = onClick).padding(horizontal = 5.dp, vertical = 2.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** What the analysis of a view's query could not settle. */
@Composable
private fun Hint(text: String) = HintText(isError = false, text, Modifier.padding(top = 4.dp))

// the panel builds all rows at once: thousands of hints of a large model would make it slow
private const val MAX_HINTS = 100

/** Up to so many hints of an element are shown unfolded. */
private const val MAX_OPEN_HINTS = 2

/** Opacity of the color behind a hint. */
const val HINT_BACKGROUND = 0.08f

/**
 * Foreign keys without an index ([ForeignKeyIndexes]), each with a button that creates the index.
 * With [showTable], clicking the text selects the child table and scrolls it into view.
 */
@Composable
private fun ForeignKeyIndexHints(editor: EditorState, relationships: List<Relationship>, showTable: Boolean = false) {
    relationships.take(MAX_HINTS).forEach { r ->
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp)
                .background(extraColors.warning.copy(alpha = HINT_BACKGROUND), RoundedCornerShape(4.dp))
                .padding(start = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HintText(
                isError = false, ForeignKeyIndexes.message(editor.diagram, r),
                Modifier.weight(1f).let { if (showTable) it.clickable { editor.reveal(r.childTableId); editor.showElements(setOf(r.childTableId)) } else it },
            )
            TextButton(onClick = {
                val target = ForeignKeyIndexes.message(editor.diagram, r).substringBefore(":")
                var created: String? = null
                editor.edit { d -> ForeignKeyIndexes.addIndex(d, r.id)?.also { created = it.second }?.first ?: d }
                if (!showTable) editor.expandedItemId = created
                editor.say { Txt.propertiesPanel.indexCreated(target = target) }
                editor.focusCanvas()
            }) { Text(Txt.common.createIndex, style = MaterialTheme.typography.bodySmall) }
        }
    }
    MoreHints(relationships.size - MAX_HINTS)
}

/**
 * Hints of the selected element. A few are shown at once; more are folded into one line with their numbers, so that they
 * do not push the columns away.
 */
@Composable
fun ElementHints(editor: EditorState, issues: List<ModelCheck.Issue>, missing: List<Relationship>) {
    val count = issues.size + missing.size
    var open by remember { mutableStateOf(false) }
    if (count > MAX_OPEN_HINTS) {
        val errors = issues.count { it.isError }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp)
                .background(hintColor(errors > 0).copy(alpha = HINT_BACKGROUND), RoundedCornerShape(4.dp))
                .clickable { open = !open }.testTag("element-hints").padding(horizontal = 6.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(Txt.propertiesPanel.hints(count = count), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            if (errors > 0) HintText(isError = true, errors.toString())
            if (count > errors) HintText(isError = false, (count - errors).toString())
            Text(if (open) "▾" else "▸", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (open || count <= MAX_OPEN_HINTS) {
        IssueList(editor, issues, clickable = true)
        ForeignKeyIndexHints(editor, missing)
    }
}

/** Findings of the model check, errors (red) before warnings (amber); with [clickable], a click shows the place. */
@Composable
private fun IssueList(editor: EditorState, issues: List<ModelCheck.Issue>, clickable: Boolean = false) {
    issues.sortedBy { !it.isError }.take(MAX_HINTS).forEach { issue ->
        HintText(
            issue.isError, issue.message,
            Modifier.fillMaxWidth().padding(top = 4.dp)
                .background(hintColor(issue.isError).copy(alpha = HINT_BACKGROUND), RoundedCornerShape(4.dp))
                .let { if (clickable) it.clickable { editor.showIssue(issue) } else it }
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
    MoreHints(issues.size - MAX_HINTS)
}

@Composable
private fun MoreHints(count: Int) {
    if (count > 0) Text(Txt.propertiesPanel.moreHints(count = count), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
}
