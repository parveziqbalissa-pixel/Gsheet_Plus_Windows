package gsp

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import androidx.compose.ui.window.Window
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.application
import androidx.compose.ui.window.Tray
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import java.io.File
import java.nio.file.Path

object Version {
    const val NAME = "0.39.1"
}

/** Writes what went wrong to Gsheet_Plus_crash.log in the user folder and tells the person, instead of failing silently. */
private fun reportCrash(error: Throwable) {
    val text = java.io.StringWriter().also { error.printStackTrace(java.io.PrintWriter(it)) }.toString()
    val log = File(System.getProperty("user.home"), "Gsheet_Plus_crash.log")
    runCatching { log.appendText("${java.time.LocalDateTime.now()}  v${Version.NAME}\n$text\n") }
    runCatching {
        javax.swing.JOptionPane.showMessageDialog(
            null,
            "Gsheet_Plus stopped because of an error.\nDetails were saved to:\n${log.absolutePath}\n\n${error.javaClass.simpleName}: ${error.message}",
            "Gsheet_Plus ${Version.NAME}",
            javax.swing.JOptionPane.ERROR_MESSAGE,
        )
    }
}

fun main(args: Array<String>) {
    val startFiles = args.filter { File(it).isFile }
    // A crash in the window code used to leave a hidden copy running, so every later start did nothing.
    Thread.setDefaultUncaughtExceptionHandler { _, error ->
        reportCrash(error)
        kotlin.system.exitProcess(1)
    }
    if (!SingleInstance.claim(startFiles)) return
    try {
        runApp(startFiles)
    } catch (e: Throwable) {
        reportCrash(e)
        kotlin.system.exitProcess(1)
    }
}

@OptIn(FlowPreview::class)
private fun runApp(startFiles: List<String>) = application {
    val appScope = rememberCoroutineScope()
    val controller = remember { Controller(appScope) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (startFiles.isNotEmpty()) controller.incoming.value = startFiles.map { Path.of(it) }
        SingleInstance.listen { files ->
            if (files.isNotEmpty()) controller.incoming.value = files.map { Path.of(it) }
            visible = true
        }
    }
    Tray(
        icon = painterResource("icon.png"),
        tooltip = "Gsheet_Plus",
        onAction = { visible = true },
        menu = {
            Item("Quick add row", onClick = { controller.quickAdd.value = true })
            Item("Add to Windows \"Send to\" menu", onClick = { controller.say(installSendToShortcut()); visible = true })
            Item("Open Gsheet_Plus", onClick = { visible = true })
            Item("Exit", onClick = ::exitApplication)
        },
    )
    LaunchedEffect(Unit) { controller.applyShortcut() }
    LaunchedEffect(controller.showMain.value) { if (controller.showMain.value > 0) visible = true }
    if (controller.quickAdd.value) {
        Window(
            onCloseRequest = { controller.quickAdd.value = false },
            title = "Quick add - Gsheet_Plus",
            icon = painterResource("icon.png"),
            alwaysOnTop = true,
            state = rememberWindowState(width = 440.dp, height = 600.dp),
        ) {
            MaterialTheme(colorScheme = if (controller.dark.value) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    if (controller.locked.value) LockScreen(controller) else QuickAddContent(controller) { controller.quickAdd.value = false }
                }
            }
        }
    }
    val mainState = rememberWindowState(width = 1280.dp, height = 800.dp)
    val firstLayout = remember { booleanArrayOf(true) }
    LaunchedEffect(controller.mini.value) {
        val area = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        if (controller.mini.value) {
            // One quarter of the usable screen, in its bottom-right corner.
            val w = area.width / 2
            val h = area.height / 2
            mainState.placement = androidx.compose.ui.window.WindowPlacement.Floating
            mainState.size = DpSize(w.dp, h.dp)
            mainState.position = WindowPosition.Absolute((area.x + area.width - w).dp, (area.y + area.height - h).dp)
        } else if (!firstLayout[0]) {
            mainState.placement = androidx.compose.ui.window.WindowPlacement.Maximized
        }
        firstLayout[0] = false
    }
    Window(
        // Hidden for a moment while a screen area is being chosen, so the window is not in the picture.
        visible = visible && !controller.panelHiding.value,
        onCloseRequest = ::exitApplication,
        title = "Gsheet_Plus ${Version.NAME}",
        icon = painterResource("icon.png"),
        state = mainState,
        onPreviewKeyEvent = { e ->
            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.isCtrlPressed && e.key == androidx.compose.ui.input.key.Key.K) {
                controller.focusSearch.value++
                true
            } else false
        },
    ) {
        LaunchedEffect(controller.showMain.value) {
            if (controller.showMain.value > 0) {
                mainState.isMinimized = false
                window.toFront()
                window.requestFocus()
            }
        }
        LaunchedEffect(Unit) {
            if (controller.restoredAtStart) controller.say("Backup restored")
            if (controller.dailyBackup.value) controller.backupNow(quiet = true)
        }
        MaterialTheme(colorScheme = if (controller.dark.value) darkColorScheme() else lightColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (controller.locked.value) LockScreen(controller) else App(controller)
                        if (!controller.locked.value) SendToDialog(controller)
                        if (!controller.locked.value) CropHost(controller)
                    }
                    val toast = controller.toast.value
                    if (toast != null) {
                        LaunchedEffect(toast) {
                            delay(toast.seconds * 1000L)
                            if (controller.toast.value === toast) controller.toast.value = null
                        }
                        Surface(color = MaterialTheme.colorScheme.inverseSurface) {
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(toast.text, color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.weight(1f))
                                if (toast.actionLabel != null && toast.action != null) {
                                    TextButton(onClick = { toast.action.invoke(); controller.toast.value = null }) { Text(toast.actionLabel) }
                                }
                                TextButton(onClick = { controller.toast.value = null }) { Text("OK") }
                            }
                        }
                    }
                }
            }
        }
    }
}
