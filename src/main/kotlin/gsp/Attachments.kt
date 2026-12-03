package gsp

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import javax.imageio.ImageIO
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.awt.Desktop
import java.io.File
import java.net.URI
import javax.swing.JFileChooser

fun mimeOf(file: File): String = java.net.URLConnection.guessContentTypeFromName(file.name) ?: when (file.extension.lowercase()) {
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "gif" -> "image/gif"
    "webp" -> "image/webp"
    "mp3" -> "audio/mpeg"
    "m4a" -> "audio/mp4"
    "wav" -> "audio/wav"
    "pdf" -> "application/pdf"
    "mp4", "m4v" -> "video/mp4"
    "mov" -> "video/quicktime"
    "avi" -> "video/x-msvideo"
    "mkv" -> "video/x-matroska"
    "webm" -> "video/webm"
    "3gp" -> "video/3gpp"
    else -> "application/octet-stream"
}

/** Small pictures for the attachment list: the local file if it is on this PC, otherwise Google's thumbnail. */
object Thumbs {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build()

    private fun scaled(image: BufferedImage, max: Int): BufferedImage {
        if (image.width <= max) return image
        val h = (image.height * (max.toDouble() / image.width)).toInt().coerceAtLeast(1)
        val out = BufferedImage(max, h, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(image, 0, 0, max, h, null)
        g.dispose()
        return out
    }

    /** [max] is the widest the picture is kept (small for table cells, large for the picture window). */
    fun load(a: Attachment, max: Int = 400): ImageBitmap? {
        val key = "${a.id}:$max"
        cache[key]?.let { return it }
        val image: BufferedImage? = runCatching {
            val local = a.localPath?.let { File(it) }?.takeIf { it.exists() }
            // A file that is not a picture (a PDF, say) has no local preview: fall back to Google's thumbnail of it.
            val own = if (local != null) runCatching { ImageIO.read(local) }.getOrNull() else null
            if (own != null) {
                own
            } else {
                a.driveId?.let { id ->
                    val request = HttpRequest.newBuilder(URI("https://drive.google.com/thumbnail?id=$id&sz=w$max")).build()
                    val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
                    if (response.statusCode() == 200) ImageIO.read(ByteArrayInputStream(response.body())) else null
                }
            }
        }.getOrNull()
        val bitmap = image?.let { scaled(it, max).toComposeImageBitmap() } ?: return null
        cache[key] = bitmap
        return bitmap
    }
}

/** A picture's preview (or the file type for other files). [picture] treats files without a known type as pictures. */
@Composable
fun AttachmentThumb(a: Attachment, size: androidx.compose.ui.unit.Dp, picture: Boolean, onClick: (() -> Unit)? = null, fit: Boolean = false) {
    val maxPx = if (size > 120.dp) 1000 else 400
    val isImage = a.mime.startsWith("image/") || (picture && a.mime == "application/octet-stream")
    val canPreview = isImage || a.driveId != null
    val bitmap by produceState<ImageBitmap?>(null, a.id, a.driveId, a.localPath) {
        if (canPreview) value = withContext(Dispatchers.IO) { Thumbs.load(a, maxPx) }
    }
    val base = Modifier.size(size).background(MaterialTheme.colorScheme.surfaceVariant)
    Box(if (onClick != null) base.clickable { onClick() } else base, contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(bitmap = image, contentDescription = a.name, contentScale = if (fit) ContentScale.Fit else ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Text(
                if (!isImage) a.name.substringAfterLast('.', "file").uppercase().take(5) else "...",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Lists the files in one Picture, File or Audio cell; lets the user add several at once or remove them. */
@Composable
fun AttachmentDialog(c: Controller, tableId: Long, rowId: Long, column: GridColumn, items: List<Attachment>, onDismiss: () -> Unit) {
    fun open(a: Attachment) {
        val target: URI? = a.url?.let { runCatching { URI(it) }.getOrNull() } ?: a.localPath?.let { File(it).toURI() }
        if (target != null) runCatching { Desktop.getDesktop().browse(target) }
    }

    fun add() {
        val chooser = JFileChooser()
        chooser.isMultiSelectionEnabled = true
        chooser.dialogTitle = "Choose ${if (column.type == ColumnType.PICTURE) "pictures" else if (column.type == ColumnType.AUDIO) "recordings" else if (column.type == ColumnType.VIDEO) "videos" else "files"}"
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
        val picked = chooser.selectedFiles.map { it.toPath() }
        val finish: (List<java.nio.file.Path>) -> Unit = { paths ->
            var added = 0
            var skipped = 0
            for (p in paths) {
                val mime = mimeOf(p.toFile())
                if (!attachmentFits(mime, column)) { skipped++; continue }
                if (c.edit(tableId) { c.ws.addAttachmentFile(tableId, rowId, column.id, p, mime) }) added++ else skipped++
            }
            c.say("Added $added" + if (skipped > 0) ", skipped $skipped (wrong kind of file)" else "")
        }
        // Pictures can be cropped before they are added.
        if (column.type == ColumnType.PICTURE) c.cropImages(picked, finish) else finish(picked)
    }

    var drawing by remember { mutableStateOf(false) }
    if (drawing) {
        SignaturePadDialog(onSave = { path ->
            drawing = false
            c.edit(tableId) { c.ws.addAttachmentFile(tableId, rowId, column.id, path, "image/png") }
            runCatching { java.nio.file.Files.deleteIfExists(path) }
            c.say("Signature saved")
        }, onDismiss = { drawing = false })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(column.name) },
        text = {
            Column(Modifier.width(760.dp)) {
                if (items.isEmpty()) Text("Nothing here yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.heightIn(max = 600.dp)) {
                    items(items, key = { it.id }) { a ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AttachmentThumb(a, 260.dp, column.type == ColumnType.PICTURE || column.type == ColumnType.SIGNATURE, onClick = { open(a) }, fit = true)
                            Column(Modifier.weight(1f)) {
                                Text(a.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (a.url == null) "On this PC, uploads on next sync" else "In Google Drive",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { open(a) }) { Text("Open") }
                            TextButton(onClick = { c.edit(tableId) { c.ws.removeAttachment(tableId, a.id) } }) { Text("Remove") }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (column.type == ColumnType.SIGNATURE) TextButton(onClick = { drawing = true }) { Text("Draw signature") }
                TextButton(onClick = { add() }) { Text("Add from this PC...") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
