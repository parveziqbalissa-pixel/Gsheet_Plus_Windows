package gsp

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.nio.file.Files

/** One line of the setup check: [level] is 0 = ok, 1 = needs a look, 2 = broken. */
private class CheckLine(val title: String, val detail: String, val level: Int)

private val helpPages = listOf(
    "Getting started" to "1. Open Tables and choose New table. 2. Add columns: text, date, picture, file, audio or video. 3. Add rows and fill them in. Pictures can be cropped and are shrunk to save space; the size is set in Settings.",
    "Link a Google Sheet" to "Sign in with Google in Settings, then choose Open Google Sheet and pick a spreadsheet and tab. The first sync decides what the table holds. After that, changes go both ways a moment after you edit.",
    "Capture photos, voice and files" to "Use the floating panel (tray icon, Open panel): Screenshot, Voice, Text, Picture file, Video, QR / Bar, Document and File all save to the Inbox table. You can also drop files on the panel, or use Send to from Windows Explorer.",
    "The panel" to "Clocks and market pills show New York, London and Helsinki. Tabs list your tables, rows for today, and rows that are due. The Quick tab adds ready-made rows, and totals add up a number column. Ctrl+Alt+G shows or hides the panel.",
    "If something does not sync" to "Run Check my setup on this page. A red line says what to fix: sign in again, check the internet, or allow Drive access. Changes made while offline are kept on this PC and sent later.",
)

private fun dot(level: Int) = when (level) { 0 -> Color(0xFF2E7D32); 1 -> Color(0xFFEF9F27); else -> Color(0xFFC62828) }

private fun filesWaiting(c: Controller): Int =
    c.ws.summaries().sumOf { s -> c.ws.attachments(s.id).count { it.driveId == null && it.localPath != null } }

private fun lastBackupText(c: Controller): String {
    val latest = c.backups.list().firstOrNull() ?: return "none yet"
    val time = runCatching { Files.getLastModifiedTime(latest).toInstant().atZone(java.time.ZoneId.systemDefault()) }.getOrNull() ?: return latest.fileName.toString()
    return time.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", java.util.Locale.ENGLISH)).replace("AM", "am").replace("PM", "pm")
}

/** Runs every check and reports each result through [add]. */
private suspend fun runChecks(c: Controller, add: (CheckLine) -> Unit) {
    if (!c.auth.isConfigured()) {
        add(CheckLine("Google sign-in", "This build has no Google key, so Google features are off.", 2))
        return
    }
    if (!c.auth.isSignedIn()) {
        add(CheckLine("Google sign-in", "Not signed in. Sign in with Google in Settings.", 2))
        return
    }
    add(CheckLine("Google sign-in", "Signed in", 0))
    val started = System.currentTimeMillis()
    val reachable = runCatching {
        val client = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(8)).build()
        client.send(
            java.net.http.HttpRequest.newBuilder(java.net.URI("https://www.googleapis.com/discovery/v1/apis?name=sheets&preferred=true")).timeout(java.time.Duration.ofSeconds(8)).build(),
            java.net.http.HttpResponse.BodyHandlers.discarding(),
        )
    }.isSuccess
    if (!reachable) {
        add(CheckLine("Internet", "Could not reach Google. Check this PC's connection.", 2))
        return
    }
    add(CheckLine("Internet", "Reached Google in %.1f s".format((System.currentTimeMillis() - started) / 1000.0), 0))
    try {
        c.auth.token()
        add(CheckLine("Permission", "Google accepted the sign-in", 0))
    } catch (e: Exception) {
        add(CheckLine("Permission", "Google refused the sign-in. Sign out and sign in again.", 2))
        return
    }
    val linked = c.ws.linkedTableIds()
    val first = linked.firstOrNull()
    val link = first?.let { c.ws.link(it) }
    if (first == null || link == null) {
        add(CheckLine("Sheets access", "No Sheet-linked table to test yet.", 1))
    } else {
        try {
            c.api.spreadsheet(link.spreadsheetId)
            add(CheckLine("Sheets access", "Can read the linked spreadsheet", 0))
        } catch (e: Exception) {
            add(CheckLine("Sheets access", c.explain(e), 2))
        }
    }
    try {
        c.api.call("GET", "https://www.googleapis.com/drive/v3/about?fields=user", null)
        add(CheckLine("Drive access", "Can upload pictures and files", 0))
    } catch (e: Exception) {
        add(CheckLine("Drive access", "Could not confirm Drive access: " + c.explain(e), 1))
    }
    if (first != null) {
        try {
            val result = c.engine.sync(first)
            add(CheckLine("Sync test", "Synced \"${c.ws.grid(first)?.name.orEmpty()}\": ${result.pushed} sent, ${result.pulled} received", 0))
        } catch (e: Exception) {
            add(CheckLine("Sync test", c.explain(e), 2))
        }
    }
    val waiting = filesWaiting(c)
    add(CheckLine("Waiting uploads", if (waiting == 0) "Nothing waiting" else "$waiting file(s) not uploaded yet; they go up at the next sync.", if (waiting == 0) 0 else 1))
}

@Composable
fun AboutScreen(c: Controller, onBack: () -> Unit) {
    val summaries = remember { c.ws.summaries() }
    val linked = summaries.count { it.linked }
    val waiting = remember { filesWaiting(c) }
    val lines = remember { mutableStateListOf<CheckLine>() }
    var running by remember { mutableStateOf(false) }
    var openPage by remember { mutableStateOf<Int?>(null) }
    val details = "Gsheet_Plus for Windows ${Version.NAME}\n" +
        "Google: ${if (c.signedIn.value) "signed in" else "not signed in"}\n" +
        "Tables: ${summaries.size} ($linked linked)\n" +
        "Files waiting to upload: $waiting\n" +
        "Last backup: ${lastBackupText(c)}"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Settings") }
            Text("About and help", style = MaterialTheme.typography.titleLarge)
        }
        HorizontalDivider()
        Text("Gsheet_Plus", style = MaterialTheme.typography.titleMedium)
        Text("Tables on your phone and PC, linked to Google Sheets", style = MaterialTheme.typography.bodySmall)
        listOf(
            "Version" to Version.NAME,
            "Google account" to if (c.signedIn.value) "Signed in" else "Not signed in",
            "Tables" to "${summaries.size} ($linked linked)",
            "Files waiting to upload" to waiting.toString(),
            "Last backup" to lastBackupText(c),
        ).forEach { (k, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(v)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { c.backupNow() }) { Text("Back up now") }
            OutlinedButton(onClick = {
                runCatching {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(details), null)
                    c.say("Details copied")
                }
            }) { Text("Copy details") }
        }
        HorizontalDivider()
        Text("Check my setup", style = MaterialTheme.typography.titleMedium)
        Text("Tests sign-in, internet, Sheets and Drive access, and a real sync of your first linked table.", style = MaterialTheme.typography.bodySmall)
        Button(enabled = !running, onClick = {
            lines.clear()
            running = true
            c.background("Setup check") {
                try {
                    runChecks(c) { lines.add(it) }
                } finally {
                    running = false
                }
            }
        }) { Text(if (running) "Checking..." else "Run check") }
        lines.forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(dot(line.level)))
                Column {
                    Text(line.title)
                    Text(line.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider()
        Text("User guide", style = MaterialTheme.typography.titleMedium)
        helpPages.forEachIndexed { index, (title, text) ->
            Column(Modifier.fillMaxWidth().clickable { openPage = if (openPage == index) null else index }.padding(vertical = 6.dp)) {
                Text((if (openPage == index) "▾  " else "▸  ") + title)
                if (openPage == index) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
            }
        }
    }
}
