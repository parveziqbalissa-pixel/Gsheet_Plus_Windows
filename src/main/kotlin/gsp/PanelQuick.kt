package gsp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalTime

// ----- running totals -----

private fun totalText(c: Controller, t: PanelTotal): String {
    val grid = c.ws.grid(t.tableId) ?: return "?"
    val column = grid.columns.firstOrNull { it.id == t.columnId } ?: return "?"
    val dateColumn = grid.columns.firstOrNull { it.type == ColumnType.DATE }
    val today = LocalDate.now()
    var sum = 0.0
    for (row in grid.rows) {
        if (t.period != "ALL") {
            val date = dateColumn?.let { row.values[it.id] }?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
            val counts = if (t.period == "TODAY") date == today else date.year == today.year && date.month == today.month
            if (!counts) continue
        }
        sum += parseNumber(row.values[column.id].orEmpty()) ?: 0.0
    }
    return column.prefix + java.text.DecimalFormat("#,##0.##").format(sum) + column.suffix
}

/** Up to three running totals above the panel's tabs. Click one to change or remove it. */
@Composable
fun TotalsStrip(c: Controller, tick: Long) {
    val totals = c.panelTotals.value
    var editing by remember { mutableStateOf<Int?>(null) }
    val texts = remember(tick, totals) { totals.map { totalText(c, it) } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        totals.forEachIndexed { index, t ->
            Card(Modifier.weight(1f).clickable { editing = index }) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(t.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(texts[index], style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val used = totals.size
        if (used < 3) {
            Card(Modifier.weight(1f).clickable { editing = -1 }) {
                Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) { Text("+ Total", fontSize = 12.sp) }
            }
        }
        repeat((3 - used - 1).coerceAtLeast(0)) { Box(Modifier.weight(1f)) }
    }
    editing?.let { index ->
        val existing = totals.getOrNull(index)
        TotalEditor(
            c, existing,
            onSave = { t -> c.setPanelTotals(if (existing != null) totals.toMutableList().also { it[index] = t } else totals + t); editing = null },
            onRemove = if (existing != null) ({ c.setPanelTotals(totals.filterIndexed { i, _ -> i != index }); editing = null }) else null,
            onClose = { editing = null },
        )
    }
}

@Composable
private fun <T> Picker(label: String, current: String, options: List<Pair<String, T>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: $current  ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (text, value) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(value) }) }
        }
    }
}

@Composable
private fun TotalEditor(c: Controller, existing: PanelTotal?, onSave: (PanelTotal) -> Unit, onRemove: (() -> Unit)?, onClose: () -> Unit) {
    val tables = remember { c.ws.summaries() }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var tableId by remember { mutableStateOf(existing?.tableId ?: tables.firstOrNull()?.id) }
    val grid = remember(tableId) { tableId?.let { c.ws.grid(it) } }
    val numbers = grid?.columns.orEmpty().filter { it.isNumeric }
    var columnId by remember { mutableStateOf(existing?.columnId) }
    var period by remember { mutableStateOf(existing?.period ?: "TODAY") }
    val column = numbers.firstOrNull { it.id == columnId } ?: numbers.firstOrNull()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (existing == null) "New total" else "Edit total") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name (for example Expenses today)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Picker("Table", grid?.name ?: "choose", tables.map { it.name to it.id }) { tableId = it; columnId = null }
                if (numbers.isEmpty()) Text("This table has no number column.", style = MaterialTheme.typography.bodySmall)
                else Picker("Number column", column?.name ?: "choose", numbers.map { it.name to it.id }) { columnId = it }
                Picker("Period", when (period) { "TODAY" -> "Today"; "MONTH" -> "This month"; else -> "All rows" }, listOf("Today" to "TODAY", "This month" to "MONTH", "All rows" to "ALL")) { period = it }
                Text("Today and This month use the table's Date column.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && tableId != null && column != null, onClick = {
                onSave(PanelTotal(name.trim(), tableId!!, column!!.id, period))
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onRemove != null) TextButton(onClick = onRemove) { Text("Remove") }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

// ----- quick rows -----

private fun runTemplate(c: Controller, t: PanelTemplate, askValue: String?) {
    c.background("Quick row") {
        val grid = c.ws.grid(t.tableId)
        if (grid == null) {
            c.say("That table no longer exists.")
            return@background
        }
        val rowId = c.ws.addRow(t.tableId)
        if (rowId == null) {
            c.say("Could not add a row.")
            return@background
        }
        var bad = 0
        fun fill(columnId: Long, raw: String) {
            val text = raw.trim()
            val value = when {
                text.equals("today", true) || text.equals("{today}", true) -> LocalDate.now().toString()
                text.equals("now", true) || text.equals("{now}", true) -> LocalTime.now().withSecond(0).withNano(0).toString()
                else -> raw
            }
            if (value.isNotBlank() && !c.ws.setCell(t.tableId, rowId, columnId, value)) bad++
        }
        for ((columnId, raw) in t.values) fill(columnId, raw)
        if (t.askColumnId != null && askValue != null) fill(t.askColumnId, askValue)
        c.scheduleSync(t.tableId)
        c.toast.value = Toast(
            "Row added to ${grid.name}" + if (bad > 0) " ($bad value(s) did not fit)" else "", "Undo",
            {
                c.ws.deleteRow(t.tableId, rowId)?.let { c.ws.discardSnapshot(it) }
                c.scheduleSync(t.tableId)
            },
            seconds = 8,
        )
    }
}

/** The "Quick" tab: one-click templates that add a ready-made row. */
@Composable
fun QuickTab(c: Controller) {
    val templates = c.panelTemplates.value
    var editing by remember { mutableStateOf<Int?>(null) }
    var asking by remember { mutableStateOf<Int?>(null) }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    val cards: List<Int> = templates.indices.toList() + (-1)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        cards.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { index ->
                    val t = templates.getOrNull(index)
                    Card(Modifier.weight(1f).height(72.dp)) {
                        Box(Modifier.fillMaxSize().clickable { if (t == null) editing = -1 else if (t.askColumnId != null) asking = index else runTemplate(c, t, null) }) {
                            if (t == null) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("+ New template") }
                            } else {
                                val tableName = remember(t.tableId, c.panelTemplates.value) { c.ws.grid(t.tableId) }
                                val askName = tableName?.columns?.firstOrNull { it.id == t.askColumnId }?.name
                                Column(Modifier.padding(10.dp)) {
                                    Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 24.dp))
                                    Text(
                                        (tableName?.name ?: "missing table") + if (askName != null) " · asks $askName" else " · one click",
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box(Modifier.align(Alignment.TopEnd)) {
                                    Text("⋯", modifier = Modifier.clickable { menuFor = index }.padding(horizontal = 10.dp, vertical = 4.dp))
                                    DropdownMenu(expanded = menuFor == index, onDismissRequest = { menuFor = null }) {
                                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menuFor = null; editing = index })
                                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menuFor = null; c.setPanelTemplates(templates.filterIndexed { i, _ -> i != index }) })
                                    }
                                }
                            }
                        }
                    }
                }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
    editing?.let { index ->
        val existing = templates.getOrNull(index)
        TemplateEditor(
            c, existing,
            onSave = { t -> c.setPanelTemplates(if (existing != null) templates.toMutableList().also { it[index] = t } else templates + t); editing = null },
            onClose = { editing = null },
        )
    }
    asking?.let { index ->
        val t = templates.getOrNull(index)
        if (t != null) {
            val columnName = c.ws.grid(t.tableId)?.columns?.firstOrNull { it.id == t.askColumnId }?.name ?: "Value"
            var value by remember(index) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { asking = null },
                title = { Text(t.name) },
                text = { OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(columnName) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
                confirmButton = {
                    TextButton(enabled = value.isNotBlank(), onClick = { asking = null; runTemplate(c, t, value.trim()) }) { Text("Add row") }
                },
                dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun TemplateEditor(c: Controller, existing: PanelTemplate?, onSave: (PanelTemplate) -> Unit, onClose: () -> Unit) {
    val tables = remember { c.ws.summaries() }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var tableId by remember { mutableStateOf(existing?.tableId ?: tables.firstOrNull()?.id) }
    val grid = remember(tableId) { tableId?.let { c.ws.grid(it) } }
    val fields = grid?.columns.orEmpty().filter { !it.locked && !it.type.isAttachment }
    val values = remember { mutableStateMapOf<Long, String>().apply { putAll(existing?.values.orEmpty()) } }
    var askId by remember { mutableStateOf(existing?.askColumnId) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (existing == null) "New template" else "Edit template") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Button name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Picker("Table", grid?.name ?: "choose", tables.map { it.name to it.id }) { tableId = it; values.clear(); askId = null }
                Text("Fixed values (type today for the current date)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                fields.filter { it.id != askId }.forEach { col ->
                    OutlinedTextField(
                        value = values[col.id].orEmpty(), onValueChange = { values[col.id] = it },
                        label = { Text(col.name) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                Picker("Ask for", fields.firstOrNull { it.id == askId }?.name ?: "nothing, one click", listOf("nothing, one click" to (null as Long?)) + fields.map { it.name to (it.id as Long?) }) { askId = it }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && tableId != null, onClick = {
                onSave(PanelTemplate(name.trim(), tableId!!, values.filter { it.value.isNotBlank() && it.key != askId }.toMap(), askId))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
