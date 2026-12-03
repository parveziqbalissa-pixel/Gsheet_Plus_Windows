package gsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path

/** A picture waiting for the person to crop it (shown by [CropHost]). [finish] gets the file to use, or null to skip the picture. */
class CropJob(val path: Path, val index: Int, val total: Int, val finish: (Path?) -> Unit)

private fun isPicture(path: Path): Boolean = mimeFromName(path.fileName.toString()).let { it.startsWith("image/") && it != "image/gif" && it != "image/webp" && it != "image/heic" }

/** Offers a crop for each picture in [paths] one after another, then calls [onReady] with the files to add (other files pass straight through). */
fun Controller.cropImages(paths: List<Path>, onReady: (List<Path>) -> Unit) {
    val result = ArrayList<Path>()
    fun next(i: Int) {
        if (i >= paths.size) { cropJob.value = null; onReady(result); return }
        val p = paths[i]
        if (!isPicture(p)) { result.add(p); next(i + 1); return }
        cropJob.value = CropJob(p, i + 1, paths.size) { chosen ->
            if (chosen != null) result.add(chosen)
            next(i + 1)
        }
    }
    next(0)
}

/** Shows the crop dialog for the current [CropJob], if any. */
@Composable
fun CropHost(c: Controller) {
    val job = c.cropJob.value ?: return
    CropDialog(job)
}

@Composable
private fun CropDialog(job: CropJob) {
    val image by produceState<BufferedImage?>(null, job.path) { value = withContext(Dispatchers.IO) { ImageTools.loadUpright(job.path) } }
    var left by remember(job) { mutableStateOf(0.05f) }
    var top by remember(job) { mutableStateOf(0.05f) }
    var right by remember(job) { mutableStateOf(0.95f) }
    var bottom by remember(job) { mutableStateOf(0.95f) }
    var mode by remember(job) { mutableStateOf(0) }
    val handle = with(LocalDensity.current) { 24.dp.toPx() }
    val minSize = 0.1f

    fun useCropped() {
        val src = image ?: return
        val x = (left * src.width).toInt().coerceIn(0, src.width - 1)
        val y = (top * src.height).toInt().coerceIn(0, src.height - 1)
        val w = ((right - left) * src.width).toInt().coerceIn(1, src.width - x)
        val h = ((bottom - top) * src.height).toInt().coerceIn(1, src.height - y)
        val cropped = src.getSubimage(x, y, w, h)
        val dir = Files.createTempDirectory("gsp-crop")
        val target = dir.resolve(job.path.fileName.toString().substringBeforeLast('.') + ".jpg")
        ImageTools.writeJpeg(cropped, target, 0.92f)
        target.toFile().deleteOnExit()
        dir.toFile().deleteOnExit()
        job.finish(target)
    }

    AlertDialog(
        onDismissRequest = { job.finish(null) },
        title = { Text("Crop picture" + if (job.total > 1) " (${job.index} of ${job.total})" else "") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Drag the corners, or the middle to move. Then choose Crop, or use the whole picture.", style = MaterialTheme.typography.bodySmall)
                BoxWithConstraints(Modifier.size(680.dp, 440.dp).background(Color.Black), contentAlignment = Alignment.Center) {
                    val shown = image
                    if (shown == null) {
                        Text("Loading...", color = Color.White)
                    } else {
                        val boxW = with(LocalDensity.current) { maxWidth.toPx() }
                        val boxH = with(LocalDensity.current) { maxHeight.toPx() }
                        val scale = minOf(boxW / shown.width, boxH / shown.height)
                        val imgW = shown.width * scale
                        val imgH = shown.height * scale
                        val originX = (boxW - imgW) / 2f
                        val originY = (boxH - imgH) / 2f
                        val bitmap = remember(shown) { shown.toComposeImageBitmap() }
                        Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        Canvas(
                            Modifier.fillMaxSize().pointerInput(imgW, imgH) {
                                detectDragGestures(
                                    onDragStart = { p ->
                                        val l = originX + left * imgW
                                        val t = originY + top * imgH
                                        val r = originX + right * imgW
                                        val b = originY + bottom * imgH
                                        fun near(x: Float, y: Float) = kotlin.math.abs(p.x - x) < handle && kotlin.math.abs(p.y - y) < handle
                                        mode = when {
                                            near(l, t) -> 1
                                            near(r, t) -> 2
                                            near(l, b) -> 3
                                            near(r, b) -> 4
                                            p.x in l..r && p.y in t..b -> 5
                                            else -> 0
                                        }
                                    },
                                    onDrag = { change, drag ->
                                        change.consume()
                                        val dx = drag.x / imgW
                                        val dy = drag.y / imgH
                                        when (mode) {
                                            1 -> { left = (left + dx).coerceIn(0f, right - minSize); top = (top + dy).coerceIn(0f, bottom - minSize) }
                                            2 -> { right = (right + dx).coerceIn(left + minSize, 1f); top = (top + dy).coerceIn(0f, bottom - minSize) }
                                            3 -> { left = (left + dx).coerceIn(0f, right - minSize); bottom = (bottom + dy).coerceIn(top + minSize, 1f) }
                                            4 -> { right = (right + dx).coerceIn(left + minSize, 1f); bottom = (bottom + dy).coerceIn(top + minSize, 1f) }
                                            5 -> {
                                                val w = right - left
                                                val h = bottom - top
                                                val nl = (left + dx).coerceIn(0f, 1f - w)
                                                val nt = (top + dy).coerceIn(0f, 1f - h)
                                                left = nl; right = nl + w; top = nt; bottom = nt + h
                                            }
                                        }
                                    },
                                )
                            },
                        ) {
                            val l = originX + left * imgW
                            val t = originY + top * imgH
                            val r = originX + right * imgW
                            val b = originY + bottom * imgH
                            val dim = Color(0x99000000)
                            drawRect(dim, Offset(originX, originY), Size(imgW, t - originY))
                            drawRect(dim, Offset(originX, b), Size(imgW, originY + imgH - b))
                            drawRect(dim, Offset(originX, t), Size(l - originX, b - t))
                            drawRect(dim, Offset(r, t), Size(originX + imgW - r, b - t))
                            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(width = 3f))
                            for ((cx, cy) in listOf(l to t, r to t, l to b, r to b)) drawCircle(Color.White, radius = 9f, center = Offset(cx, cy))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(enabled = image != null, onClick = { useCropped() }) { Text("Crop") }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { job.finish(job.path) }) { Text("Use whole picture") }
                TextButton(onClick = { job.finish(null) }) { Text("Skip this picture") }
            }
        },
    )
}
