package gsp

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// ----- saving into the Inbox table -----

/** The table named "Inbox" (made, with the everyday columns, when there is none). */
private fun inboxTable(c: Controller): Long {
    c.panelTarget.value?.let { chosen -> if (c.ws.summaries().any { it.id == chosen }) return chosen }
    c.ws.summaries().firstOrNull { it.name.trim().equals("inbox", ignoreCase = true) }?.let { return it.id }
    return c.ws.createTable("Inbox")
}

private fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))

/**
 * Puts [text] and/or [files] into a new row of the Inbox table, in the column that suits [type].
 * [columnName] is used for a column that has to be made; for text, [onlyNamed] picks the column with exactly that name.
 */
fun Controller.inboxAdd(
    type: ColumnType, columnName: String, files: List<Path> = emptyList(), text: String? = null,
    done: String = "Saved to Inbox", onlyNamed: Boolean = false,
    /** Called with the Inbox table id and the new row's id once the row was saved. */
    onRow: ((Long, Long) -> Unit)? = null,
) {
    background("Inbox") {
        val tid = inboxTable(this@inboxAdd)
        val tableName = ws.summaries().firstOrNull { it.id == tid }?.name ?: "Inbox"
        val columnId = inboxColumnId(this@inboxAdd, tid, type, columnName, onlyNamed)
        if (columnId == null) {
            say("Could not find or make a \"$columnName\" column in Inbox.")
            return@background
        }
        val rowId = ws.addRow(tid)
        if (rowId == null) {
            say("Could not add a row to Inbox.")
            return@background
        }
        var ok = true
        if (text != null) ok = ws.setCell(tid, rowId, columnId, text)
        for (file in files) if (!ws.addAttachmentFile(tid, rowId, columnId, file, mimeFromName(file.fileName.toString()))) ok = false
        scheduleSync(tid)
        say(if (ok) done.replace("Inbox", tableName) else "Saved to $tableName, but something did not fit.")
        if (onRow != null) onRow.invoke(tid, rowId)
        else if (panelAskMore.value) addMore.value = MoreRow(tid, rowId, 0)
    }
}

/** The column of the Inbox that suits [type]; made when there is none. */
private fun inboxColumnId(c: Controller, tid: Long, type: ColumnType, columnName: String, onlyNamed: Boolean): Long? {
    val candidates = c.ws.grid(tid)?.columns.orEmpty().filter { it.type == type && !it.locked }
    val existing = when {
        onlyNamed -> candidates.firstOrNull { it.name.equals(columnName, ignoreCase = true) }
        type == ColumnType.TEXT -> candidates.firstOrNull { !it.name.equals("Barcode", ignoreCase = true) }
        else -> candidates.firstOrNull()
    }
    return existing?.id
        ?: (if (type.isAttachment) c.ws.ensureAttachmentColumn(tid, type, columnName) else c.ws.addColumn(tid, columnName, type))
}

/**
 * Adds [text] and/or [files] to a row that already exists (the "Add more to this row?" step).
 * [finished] is told whether something was added, also when it fails.
 */
fun Controller.inboxAppend(
    tid: Long, rowId: Long, type: ColumnType, columnName: String,
    files: List<Path> = emptyList(), text: String? = null, finished: (Boolean) -> Unit,
) {
    background("Inbox") {
        try {
            val columnId = inboxColumnId(this@inboxAppend, tid, type, columnName, false)
            if (columnId == null) {
                say("Could not find or make a \"$columnName\" column in Inbox.")
                finished(false)
                return@background
            }
            var ok = true
            if (text != null) {
                val old = ws.grid(tid)?.rows?.firstOrNull { it.id == rowId }?.values?.get(columnId).orEmpty()
                ok = ws.setCell(tid, rowId, columnId, if (old.isBlank()) text else old + "\n" + text)
            }
            for (file in files) if (!ws.addAttachmentFile(tid, rowId, columnId, file, mimeFromName(file.fileName.toString()))) ok = false
            scheduleSync(tid)
            say(if (ok) "Added to the same row" else "Added, but something did not fit.")
            finished(true)
        } catch (e: Exception) {
            finished(false)
            throw e
        }
    }
}

/** The row just saved to the Inbox, offered "Add more to this row?"; [added] counts what was put on it since. */
class MoreRow(val tableId: Long, val rowId: Long, val added: Int)

/** "Save to: Inbox" with a menu of all tables; the choice is used by every capture from the panel. */
@Composable
private fun SaveToPicker(c: Controller, tick: Long) {
    var open by remember { mutableStateOf(false) }
    val tables = remember(tick, open) { c.ws.summaries() }
    val chosen = c.panelTarget.value?.let { id -> tables.firstOrNull { it.id == id } }
    Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Save to:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            TextButton(onClick = { open = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(26.dp)) {
                Text((chosen?.name ?: "Inbox") + " \u25BE", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                androidx.compose.material3.DropdownMenuItem(text = { Text("Inbox (default)") }, onClick = { c.setPanelTarget(null); open = false })
                tables.filter { !it.name.trim().equals("inbox", ignoreCase = true) }.forEach { t ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text(t.name) }, onClick = { c.setPanelTarget(t.id); open = false })
                }
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text((if (c.panelRemember.value) "\u2713 " else "") + "Remember my choice") },
                    onClick = { c.setPanelRemember(!c.panelRemember.value) },
                )
            }
        }
    }
}

/** The little title bar of the panel: title with version and mode, the Compact / Full button, minimise and close. */
@Composable
fun PanelTitleBar(c: Controller, drag: @Composable (@Composable () -> Unit) -> Unit, onMinimize: () -> Unit) {
    val compact = c.panelCompact.value
    val small = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                drag {
                    Text(
                        "Gsheet_Plus panel ${Version.NAME} \u00B7 ${if (compact) "Compact" else "Full"}",
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                    )
                }
            }
            TextButton(onClick = { c.settingsRequest.value++; c.showMain.value++ }, contentPadding = small, modifier = Modifier.height(28.dp)) {
                Text("Settings", fontSize = 12.sp)
            }
            TextButton(onClick = { c.setPanelCompact(!compact) }, contentPadding = small, modifier = Modifier.height(28.dp)) {
                Text(if (compact) "Full" else "Compact", fontSize = 12.sp)
            }
            TextButton(onClick = onMinimize, contentPadding = small, modifier = Modifier.height(28.dp)) { Text("\u2013", fontSize = 14.sp) }
            TextButton(onClick = { c.panelOpen.value = false }, contentPadding = small, modifier = Modifier.height(28.dp)) { Text("\u2715", fontSize = 12.sp) }
        }
    }
}

private fun chooseFiles(title: String, filterName: String? = null, vararg extensions: String): List<Path> {
    val chooser = javax.swing.JFileChooser()
    chooser.dialogTitle = title
    chooser.isMultiSelectionEnabled = true
    if (filterName != null && extensions.isNotEmpty()) {
        chooser.fileFilter = javax.swing.filechooser.FileNameExtensionFilter(filterName, *extensions)
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFiles.map { it.toPath() } else emptyList()
}

private fun writeTempPng(image: BufferedImage, prefix: String): Path {
    val dir = Files.createTempDirectory("gspshot")
    val file = dir.resolve("$prefix ${stamp()}.png")
    javax.imageio.ImageIO.write(image, "png", file.toFile())
    return file
}

/** The tables shown as tiles: the ones chosen in Settings (in that order), or pinned then recent. */
private fun panelTableList(c: Controller): List<Workspace.Summary> {
    val all = c.ws.summaries()
    val chosen = c.panelTables.value
    if (chosen.isEmpty()) return all.take(6)
    val byId = all.associateBy { it.id }
    return chosen.mapNotNull { byId[it] }
}

/** New York, London and Helsinki time (daylight saving is handled by Windows time zone data). */
@Composable
private fun WorldClocks() {
    var now by remember { mutableStateOf(java.time.Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = java.time.Instant.now()
            delay(10_000)
        }
    }
    val zones = listOf("New York" to "America/New_York", "London" to "Europe/London", "Helsinki" to "Europe/Helsinki")
    val here = java.time.LocalDate.now()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        zones.forEach { (city, id) ->
            val time = now.atZone(java.time.ZoneId.of(id))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(time.format(DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)).lowercase(), style = MaterialTheme.typography.titleSmall)
                Text(
                    city + if (time.toLocalDate() != here) " · " + time.format(DateTimeFormatter.ofPattern("EEE")) else "",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
    }
}

/** Opens (open) and closes (close) of a cash session, in minutes after midnight of the exchange's own time. */
private class MarketHours(val name: String, val zone: String, val open: Int, val close: Int)

private val markets = listOf(
    MarketHours("Frankfurt", "Europe/Berlin", 9 * 60, 17 * 60 + 30),
    MarketHours("London", "Europe/London", 8 * 60, 16 * 60 + 30),
    MarketHours("New York", "America/New_York", 9 * 60 + 30, 16 * 60),
)

/** Green when the exchange is open now (weekdays only; public holidays are not known). */
@Composable
private fun MarketStrip() {
    var now by remember { mutableStateOf(java.time.Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = java.time.Instant.now()
            delay(30_000)
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        markets.forEach { m ->
            val t = now.atZone(java.time.ZoneId.of(m.zone))
            val minutes = t.hour * 60 + t.minute
            val weekday = t.dayOfWeek != java.time.DayOfWeek.SATURDAY && t.dayOfWeek != java.time.DayOfWeek.SUNDAY
            val open = weekday && minutes >= m.open && minutes < m.close
            Column(
                Modifier.weight(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .background(if (open) Color(0xFF2E7D32) else MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val fg = if (open) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                Text("${m.name} \u00B7 ${if (open) "open" else "closed"}", color = fg, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Clip)
            }
        }
    }
}

/** Saves what is on the Windows clipboard (files, a picture or text) as a new Inbox row. */
private fun Controller.clipboardToInbox() {
    val board = java.awt.Toolkit.getDefaultToolkit().systemClipboard
    val files = runCatching {
        if (board.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
            @Suppress("UNCHECKED_CAST")
            (board.getData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<java.io.File>).filter { it.isFile }.map { it.toPath() }
        } else emptyList()
    }.getOrDefault(emptyList())
    if (files.isNotEmpty()) {
        inboxFiles(files)
        return
    }
    val picture = runCatching {
        if (board.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)) board.getData(java.awt.datatransfer.DataFlavor.imageFlavor) as? java.awt.Image else null
    }.getOrNull()
    if (picture != null) {
        val w = picture.getWidth(null)
        val h = picture.getHeight(null)
        if (w > 0 && h > 0) {
            val image = if (picture is BufferedImage) picture else BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { b ->
                val g = b.createGraphics()
                g.drawImage(picture, 0, 0, null)
                g.dispose()
            }
            inboxAdd(ColumnType.PICTURE, "Picture", files = listOf(writeTempPng(image, "Clipboard")), done = "Clipboard picture saved to Inbox")
            return
        }
    }
    val text = runCatching {
        if (board.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.stringFlavor)) board.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String else null
    }.getOrNull()?.trim()
    if (!text.isNullOrEmpty()) {
        inboxAdd(ColumnType.TEXT, "Description", text = text, done = "Clipboard text saved to Inbox")
        return
    }
    say("Nothing to save: copy some text, a picture or files first.")
}

/** One row per kind of file (pictures, recordings, videos, other files) in the Inbox. */
fun Controller.inboxFiles(paths: List<Path>) {
    paths.groupBy { kindFor(listOf(it)).first }.forEach { (type, group) ->
        val column = when (type) {
            ColumnType.PICTURE -> "Picture"
            ColumnType.AUDIO -> "Audio"
            ColumnType.VIDEO -> "Video"
            else -> "File"
        }
        inboxAdd(type, column, files = group)
    }
}

/** A coloured dot, the last sync result, and a button that syncs every linked table now. */
@Composable
private fun SyncLight(c: Controller, linked: List<Long>) {
    val status = c.status.value
    val (color, label) = when {
        linked.isEmpty() -> Color(0xFF888780) to "No Sheet-linked tables"
        !c.signedIn.value -> Color(0xFFC62828) to "Signed out - sign in to sync"
        c.syncing.value -> Color(0xFFEF9F27) to "Syncing..."
        status.startsWith("Synced") -> Color(0xFF2E7D32) to status.substringBefore(" - ")
        status.isBlank() -> Color(0xFF888780) to "Not synced yet"
        else -> Color(0xFFC62828) to status
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        TextButton(enabled = linked.isNotEmpty() && !c.syncing.value, onClick = {
            if (!c.signedIn.value) c.say("Sign in with Google first.") else linked.forEach { c.syncNow(it, announce = false) }
        }) { Text("Sync now") }
    }
}

/** A row that may belong on Today or Due: [dates] are its DATE values, [createdAt] when it was added here (or null). */
private class DatedRow(
    val tableId: Long, val tableName: String, val rowId: Long, val title: String,
    val dates: List<java.time.LocalDate>, val createdAt: Long?, val checkboxId: Long?, val done: Boolean,
) {
    val first: java.time.LocalDate? get() = dates.minOrNull()
    val createdDate: java.time.LocalDate? get() = createdAt?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
}

private fun datedRows(c: Controller): List<DatedRow> {
    val out = ArrayList<DatedRow>()
    for (summary in c.ws.summaries()) {
        val grid = c.ws.grid(summary.id) ?: continue
        val dateColumns = grid.columns.filter { it.type == ColumnType.DATE }
        val check = grid.columns.firstOrNull { it.type == ColumnType.CHECKBOX && !it.locked }
        val titleColumn = titleColumn(grid.columns)
        for (row in grid.rows) {
            val dates = dateColumns.mapNotNull { col ->
                row.values[col.id]?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
            }
            if (dates.isEmpty() && row.createdAt == null) continue
            val title = titleColumn?.let { row.values[it.id] }?.lines()?.firstOrNull()?.trim().orEmpty().ifBlank { "Row ${row.id}" }
            out += DatedRow(summary.id, grid.name, row.id, title, dates, row.createdAt, check?.id, check != null && row.values[check.id] == "true")
        }
    }
    return out
}

private class Hit(val tableId: Long, val name: String, val detail: String)

private fun searchHits(c: Controller, text: String): List<Hit> {
    val q = text.trim().trimStart('#')
    val cells = c.ws.searchCells(text)
    return c.ws.summaries().mapNotNull { s ->
        val nameHit = s.name.contains(q, ignoreCase = true) || s.tags.any { it.contains(q, ignoreCase = true) }
        val n = cells[s.id] ?: 0
        if (!nameHit && n == 0) null
        else Hit(s.id, s.name, listOfNotNull(if (nameHit) "name or tag" else null, if (n > 0) (if (n == 1) "1 cell" else "$n cells") else null).joinToString(" · ") + " match")
    }
}

@Composable
private fun DatedItem(c: Controller, row: DatedRow, subtitle: String, late: Boolean) {
    Row(
        Modifier.fillMaxWidth().clickable { c.openRequest.value = row.tableId; c.showMain.value++ }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (row.checkboxId != null) {
            Checkbox(checked = row.done, onCheckedChange = { c.edit(row.tableId) { c.ws.setCell(row.tableId, row.rowId, row.checkboxId, if (it) "true" else "false") } })
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(
                row.tableName + " · " + subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ----- the panel -----

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun PanelContent(c: Controller, forceFull: Boolean = false) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0L) }
    DisposableEffect(Unit) {
        val stop = c.ws.changes.listen { tick = it }
        onDispose { stop() }
    }
    val tables = remember(tick, c.panelTables.value) { panelTableList(c) }
    val linked = remember(tick) { c.ws.linkedTableIds() }
    var search by remember { mutableStateOf("") }
    var textDialog by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var qrDialog by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<VoiceRecorder?>(null) }
    var recordFile by remember { mutableStateOf<Path?>(null) }
    var seconds by remember { mutableStateOf(0) }
    // "Add more to this row?": [more] is the sheet shown now; [extending] is the row a voice / text step is adding to.
    var more by c.addMore
    var extending by remember { mutableStateOf<MoreRow?>(null) }
    val afterNew: (Long, Long) -> Unit = { t, r -> if (c.panelAskMore.value) more = MoreRow(t, r, 0) }
    fun backToMore(added: Boolean) {
        val e = extending ?: return
        extending = null
        more = MoreRow(e.tableId, e.rowId, e.added + if (added) 1 else 0)
    }

    LaunchedEffect(recorder) {
        seconds = 0
        while (recorder != null) {
            delay(1000)
            seconds++
        }
    }

    var tab by remember { mutableStateOf(0) }
    var hits by remember { mutableStateOf<List<Hit>?>(null) }
    val todayDate = java.time.LocalDate.now()
    // Scanned off the UI thread, a moment after the last change, so big tables do not make the panel stutter.
    val dated by produceState(emptyList<DatedRow>(), tick) {
        delay(300)
        value = withContext(Dispatchers.Default) { datedRows(c) }
    }
    var todayFilter by remember { mutableStateOf(0) }
    val todayRows = remember(dated) {
        dated.filter { todayDate in it.dates || it.createdDate == todayDate }
            .sortedWith(compareByDescending<DatedRow> { it.createdAt ?: 0L }.thenBy { it.title })
    }
    val dueRows = remember(dated) { dated.filter { !it.done && (it.first ?: java.time.LocalDate.MAX) <= todayDate }.sortedBy { it.first } }

    fun goSearch(openFirst: Boolean = false) {
        if (search.trim().length < 2) {
            c.say("Type at least 2 letters to search.")
            return
        }
        val found = searchHits(c, search)
        hits = found
        if (openFirst && found.isNotEmpty()) {
            c.openRequest.value = found.first().tableId
            c.showMain.value++
        }
    }

    /** Hides the panel, lets the person choose an area of the screen, and gives the picture to [use]. */
    fun grabScreen(onCancel: () -> Unit = {}, use: (BufferedImage) -> Unit) {
        c.panelHiding.value = true
        scope.launch {
            delay(450)
            ScreenGrab.selectRegion { image ->
                c.panelHiding.value = false
                if (image != null) use(image) else onCancel()
            }
        }
    }

    fun readCode(image: BufferedImage) {
        val code = BarcodeReader.read(image)
        if (code == null) c.say("No QR or bar code found in that picture.")
        else c.inboxAdd(ColumnType.TEXT, "Barcode", text = code, onlyNamed = true, done = "Code saved to Inbox: ${code.take(40)}")
    }

    fun startVoice() {
        val file = Files.createTempDirectory("gspvoice").resolve("Voice ${stamp()}.wav")
        val r = VoiceRecorder()
        val error = r.start(file)
        if (error != null) {
            c.say(error)
            backToMore(false)
        } else {
            recordFile = file
            recorder = r
        }
    }

    fun addPictures() {
        val picked = chooseFiles("Choose pictures", "Pictures", "jpg", "jpeg", "png", "gif", "bmp", "webp")
        if (picked.isEmpty()) return
        // The crop window lives in the main window, so bring it to the front.
        c.showMain.value++
        c.cropImages(picked) { ready -> if (ready.isNotEmpty()) c.inboxAdd(ColumnType.PICTURE, "Picture", files = ready, onRow = afterNew) }
    }

    val dropNow by rememberUpdatedState<(List<java.io.File>) -> Unit>({ files ->
        c.inboxFiles(files.filter { it.isFile }.map { it.toPath() })
    })
    val dropTarget = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val transfer = event.awtTransferable
                if (!transfer.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) return false
                @Suppress("UNCHECKED_CAST")
                val files = runCatching {
                    transfer.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<java.io.File>
                }.getOrNull().orEmpty()
                if (files.isEmpty()) return false
                dropNow(files)
                return true
            }
        }
    }

    val buttons: List<Pair<String, () -> Unit>> = listOf(
        "Screenshot" to { grabScreen { image -> c.inboxAdd(ColumnType.PICTURE, "Picture", files = listOf(writeTempPng(image, "Screenshot")), onRow = afterNew) } },
        "Voice" to { startVoice() },
        "Text" to { text = ""; textDialog = true },
        "Picture file" to { addPictures() },
        "Video" to { chooseFiles("Choose videos", "Videos", "mp4", "mov", "avi", "mkv", "webm", "m4v").takeIf { it.isNotEmpty() }?.let { c.inboxAdd(ColumnType.VIDEO, "Video", files = it) } ; Unit },
        "QR / Bar" to { qrDialog = true },
        "Document" to { chooseFiles("Choose documents", "Documents", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt").takeIf { it.isNotEmpty() }?.let { c.inboxAdd(ColumnType.FILE, "File", files = it) } ; Unit },
        "File" to { chooseFiles("Choose files").takeIf { it.isNotEmpty() }?.let { c.inboxAdd(ColumnType.FILE, "File", files = it) } ; Unit },
        "+ Add row" to { c.quickAdd.value = true },
    )

    Column(Modifier.fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropTarget).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val compact = c.panelCompact.value && !forceFull
        WorldClocks()
        MarketStrip()
        SaveToPicker(c, tick)
        if (compact) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                buttons.take(3).forEach { (label, action) ->
                    OutlinedButton(onClick = action, modifier = Modifier.weight(1f).height(32.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Clip, fontSize = 13.sp)
                    }
                }
            }
        } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            OutlinedTextField(
                value = search, onValueChange = { search = it }, placeholder = { Text("Search tables, tags, cell text") },
                singleLine = true, modifier = Modifier.weight(1f).height(50.dp), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { goSearch(openFirst = true) }),
            )
            Button(onClick = { goSearch() }, enabled = search.isNotBlank(), modifier = Modifier.height(36.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp)) { Text("Go") }
        }
        buttons.chunked(3).forEach { rowButtons ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowButtons.forEach { (label, action) ->
                    OutlinedButton(onClick = action, modifier = Modifier.weight(1f).height(32.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Clip, fontSize = 13.sp)
                    }
                }
                repeat(3 - rowButtons.size) { Box(Modifier.weight(1f)) }
            }
        }
        OutlinedButton(onClick = { c.clipboardToInbox() }, modifier = Modifier.fillMaxWidth().height(32.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 0.dp)) { Text("Clipboard to Inbox (or drop files here)", fontSize = 13.sp) }
        TotalsStrip(c, tick)
        val results = hits
        if (results == null) {
            TabRow(selectedTabIndex = tab) {
                listOf("Tables", "Today (${todayRows.size})", "Due (${dueRows.size})", "Quick").forEachIndexed { i, label ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label, fontSize = 13.sp, maxLines = 1) })
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Results for \"${search.trim()}\" (${results.size})", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { hits = null }) { Text("Clear") }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (results != null) {
                if (results.isEmpty()) Text("Nothing found.", style = MaterialTheme.typography.bodySmall)
                results.forEach { h ->
                    Column(Modifier.fillMaxWidth().clickable { c.openRequest.value = h.tableId; c.showMain.value++ }.padding(vertical = 4.dp)) {
                        Text(h.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(h.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (tab == 0) {
                if (tables.isEmpty()) Text("No tables yet.")
                tables.chunked(3).forEach { rowTables ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowTables.forEach { t ->
                            Card(Modifier.weight(1f).height(54.dp).clickable { c.openRequest.value = t.id; c.showMain.value++ }) {
                                Column(Modifier.padding(6.dp)) {
                                    Text(t.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                    Text("${t.rows} rows", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        repeat(3 - rowTables.size) { Box(Modifier.weight(1f)) }
                    }
                }
            } else if (tab == 3) {
                QuickTab(c)
            } else if (tab == 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("All", "Added today", "Dated today").forEachIndexed { i, label ->
                        androidx.compose.material3.FilterChip(selected = todayFilter == i, onClick = { todayFilter = i }, label = { Text(label, fontSize = 12.sp) })
                    }
                }
                val shownToday = todayRows.filter {
                    when (todayFilter) { 1 -> it.createdDate == todayDate; 2 -> todayDate in it.dates; else -> true }
                }
                if (shownToday.isEmpty()) Text("Nothing here today.", style = MaterialTheme.typography.bodySmall)
                shownToday.forEach { r ->
                    val reasons = listOfNotNull(
                        r.createdAt?.takeIf { r.createdDate == todayDate }?.let { "added " + java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)).lowercase() },
                        if (todayDate in r.dates) "dated today" else null,
                    )
                    DatedItem(c, r, reasons.joinToString(" · "), late = false)
                }
            } else {
                if (dueRows.isEmpty()) Text("Nothing is due.", style = MaterialTheme.typography.bodySmall)
                dueRows.forEach { r ->
                    val days = java.time.temporal.ChronoUnit.DAYS.between(r.first ?: todayDate, todayDate)
                    DatedItem(c, r, if (days <= 0) "due today" else if (days == 1L) "1 day overdue" else "$days days overdue", late = days > 0)
                }
            }
        }
        SyncLight(c, linked)
        }
        // The same toast as in the main window, so the person sees "Saved to Inbox".
        val toast = c.toast.value
        if (toast != null) {
            LaunchedEffect(toast) {
                delay(toast.seconds * 1000L)
                if (c.toast.value === toast) c.toast.value = null
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(toast.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                if (toast.actionLabel != null && toast.action != null) {
                    TextButton(onClick = { toast.action.invoke(); c.toast.value = null }) { Text(toast.actionLabel) }
                }
            }
        }
    }

    more?.let { m ->
        AlertDialog(
            onDismissRequest = { more = null },
            title = { Text("Add more to this row?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (m.added == 0) "Saved to Inbox." else "Saved to Inbox (+${m.added} added).", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        extending = m
                        more = null
                        grabScreen(onCancel = { backToMore(false) }) { image ->
                            c.inboxAppend(m.tableId, m.rowId, ColumnType.PICTURE, "Picture", files = listOf(writeTempPng(image, "Screenshot"))) { ok -> backToMore(ok) }
                        }
                    }) { Text("Another screenshot") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { extending = m; more = null; startVoice() }) { Text("Voice note") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { extending = m; more = null; text = ""; textDialog = true }) { Text("Text note") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        val picked = chooseFiles("Choose pictures", "Pictures", "jpg", "jpeg", "png", "gif", "bmp", "webp")
                        if (picked.isNotEmpty()) {
                            extending = m
                            more = null
                            c.showMain.value++
                            c.cropImages(picked) { ready ->
                                if (ready.isEmpty()) backToMore(false)
                                else c.inboxAppend(m.tableId, m.rowId, ColumnType.PICTURE, "Picture", files = ready) { ok -> backToMore(ok) }
                            }
                        }
                    }) { Text("Another picture") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        val picked = chooseFiles("Choose videos", "Videos", "mp4", "mov", "avi", "mkv", "webm", "m4v")
                        if (picked.isNotEmpty()) {
                            extending = m
                            more = null
                            c.inboxAppend(m.tableId, m.rowId, ColumnType.VIDEO, "Video", files = picked) { ok -> backToMore(ok) }
                        }
                    }) { Text("Video file") }
                    OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        val picked = chooseFiles("Choose files")
                        if (picked.isNotEmpty()) {
                            extending = m
                            more = null
                            c.inboxAppend(m.tableId, m.rowId, ColumnType.FILE, "File", files = picked) { ok -> backToMore(ok) }
                        }
                    }) { Text("File") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = c.panelAskMore.value, onCheckedChange = { c.setPanelAskMore(it) })
                        Text("Ask this after each capture", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { Button(onClick = { more = null }) { Text("Done") } },
        )
    }
    if (textDialog) {
        AlertDialog(
            onDismissRequest = { textDialog = false; backToMore(false) },
            title = { Text(if (extending != null) "Text note for the same row" else "Text for Inbox") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().height(140.dp)) },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    textDialog = false
                    val row = extending
                    if (row != null) c.inboxAppend(row.tableId, row.rowId, ColumnType.TEXT, "Description", text = text.trim()) { ok -> backToMore(ok) }
                    else c.inboxAdd(ColumnType.TEXT, "Description", text = text.trim(), onRow = afterNew)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { textDialog = false; backToMore(false) }) { Text("Cancel") } },
        )
    }
    if (qrDialog) {
        AlertDialog(
            onDismissRequest = { qrDialog = false },
            title = { Text("QR / Bar code") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Read the code from a picture. A code on screen can be read with Screenshot area.", style = MaterialTheme.typography.bodySmall)
                    Button(modifier = Modifier.fillMaxWidth(), onClick = {
                        qrDialog = false
                        val picked = chooseFiles("Choose a picture with a code", "Pictures", "jpg", "jpeg", "png", "gif", "bmp").firstOrNull()
                        if (picked != null) {
                            val image = ImageTools.loadUpright(picked)
                            if (image == null) c.say("Could not open that picture.") else readCode(image)
                        }
                    }) { Text("Pick a picture") }
                    Button(modifier = Modifier.fillMaxWidth(), onClick = {
                        qrDialog = false
                        grabScreen { image -> readCode(image) }
                    }) { Text("Screenshot area") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { qrDialog = false }) { Text("Cancel") } },
        )
    }
    recorder?.let { active ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Recording  %d:%02d".format(seconds / 60, seconds % 60)) },
            text = { Text("Speak now. Stop saves the recording to Inbox.") },
            confirmButton = {
                Button(onClick = {
                    active.stop()
                    val file = recordFile
                    recorder = null
                    if (file != null && Files.exists(file) && Files.size(file) > 100) {
                        val row = extending
                        if (row != null) c.inboxAppend(row.tableId, row.rowId, ColumnType.AUDIO, "Audio", files = listOf(file)) { ok -> backToMore(ok) }
                        else c.inboxAdd(ColumnType.AUDIO, "Audio", files = listOf(file), done = "Recording saved to Inbox", onRow = afterNew)
                    } else {
                        c.say("Nothing was recorded. Check that the microphone is allowed in Windows Settings > Privacy > Microphone.")
                        backToMore(false)
                    }
                }) { Text("Stop and save") }
            },
            dismissButton = {
                TextButton(onClick = { active.stop(); recorder = null; backToMore(false) }) { Text("Cancel") }
            },
        )
    }
}
