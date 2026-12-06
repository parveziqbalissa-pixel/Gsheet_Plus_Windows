package gsp

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The table list with its tool dock on the left, the Today / Due / Quick tabs on the right edge,
 * and the sync line at the bottom. [content] is the table list itself.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TablesShell(c: Controller, content: @Composable () -> Unit) {
    val tools = rememberCaptureTools(c)
    var tick by remember { mutableStateOf(0L) }
    DisposableEffect(Unit) {
        val stop = c.ws.changes.listen { tick = it }
        onDispose { stop() }
    }
    val dated = rememberDated(c, tick)
    val linked = remember(tick) { c.ws.linkedTableIds() }
    var flyout by remember { mutableStateOf(0) }
    var dockWide by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalCaptureTools provides tools) {
        Box(Modifier.fillMaxSize().dragAndDropTarget(shouldStartDragAndDrop = { true }, target = tools.dropTarget)) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Dock(tools, dockWide) { dockWide = !dockWide }
                    VerticalDivider()
                    Box(Modifier.weight(1f).fillMaxHeight()) { content() }
                    VerticalDivider()
                    EdgeTabs(dated, flyout) { flyout = if (flyout == it) 0 else it }
                }
                HorizontalDivider()
                Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) { SyncLight(c, linked) }
            }
            if (flyout != 0) {
                // A see-through layer closes the flyout when the person clicks the tables.
                Box(Modifier.fillMaxSize().padding(end = 30.dp).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { flyout = 0 })
                Surface(
                    Modifier.align(Alignment.CenterEnd).padding(end = 30.dp).width(340.dp).fillMaxHeight(),
                    shadowElevation = 8.dp, tonalElevation = 2.dp,
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when (flyout) { 1 -> "Today (${dated.today.size})"; 2 -> "Due (${dated.due.size})"; else -> "Quick" },
                                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { flyout = 0 }) { Text("Close") }
                        }
                        HorizontalDivider()
                        FlyoutContent(c, flyout, dated, tick)
                    }
                }
            }
        }
    }
}

/** Capture tools as icons; hovering shows the name and the "/" command. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Dock(tools: CaptureTools, wide: Boolean, onToggle: () -> Unit) {
    Column(
        Modifier.width(if (wide) 168.dp else 44.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant).verticalScroll(rememberScrollState()).padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier.height(28.dp).then(if (wide) Modifier.fillMaxWidth() else Modifier.width(36.dp)).clickable { onToggle() },
            contentAlignment = if (wide) Alignment.CenterEnd else Alignment.Center,
        ) {
            Text(if (wide) "\u00AB  Hide names" else "\u00BB", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 6.dp))
        }
        tools.actions.forEach { a ->
            if (wide) {
                Row(
                    Modifier.fillMaxWidth().height(36.dp).clickable { a.run() }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(a.icon, contentDescription = a.label, modifier = Modifier.size(20.dp))
                    Text(a.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                TooltipArea(
                    tooltip = {
                        Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.inverseSurface) {
                            Text("${a.label}   ${a.slash}", color = MaterialTheme.colorScheme.inverseOnSurface, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    },
                    delayMillis = 300,
                ) {
                    IconButton(onClick = a.run, modifier = Modifier.size(36.dp)) { Icon(a.icon, contentDescription = a.label, modifier = Modifier.size(20.dp)) }
                }
            }
        }
    }
}

/** Slim tabs on the right edge: Today, Due and Quick. */
@Composable
private fun EdgeTabs(dated: DatedState, selected: Int, onPick: (Int) -> Unit) {
    Column(Modifier.width(30.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        listOf(1 to "Today ${dated.today.size}", 2 to "Due ${dated.due.size}", 3 to "Quick").forEach { (id, label) ->
            val on = selected == id
            Box(
                Modifier.size(30.dp, 96.dp)
                    .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { onPick(id) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, fontSize = 12.sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center,
                    color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.requiredWidth(96.dp).rotate(90f),
                )
            }
        }
    }
}

/** One bar for searching tables and cell text; type "/" to see and run the capture actions. Ctrl+K reaches it. */
@Composable
fun Omnibar(c: Controller, modifier: Modifier = Modifier, onEnter: () -> Unit = {}) {
    val tools = LocalCaptureTools.current
    var text by c.omni
    val focus = remember { FocusRequester() }
    LaunchedEffect(c.focusSearch.value) {
        if (c.focusSearch.value > 0) runCatching { focus.requestFocus() }
    }
    val slash = text.startsWith("/")
    val query = text.trim().lowercase()
    val matches = if (slash && tools != null) tools.actions.filter { query == "/" || it.slash.startsWith(query) } else emptyList()
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().height(32.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f)) {
                if (text.isEmpty()) Text("Search, or type / for actions", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Clip)
                BasicTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    textStyle = TextStyle(fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && slash) {
                            matches.firstOrNull()?.let { text = ""; it.run() }
                            true
                        } else if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && text.isNotBlank()) {
                            onEnter()
                            true
                        } else if (e.type == KeyEventType.KeyDown && e.key == Key.Escape && text.isNotEmpty()) {
                            text = ""
                            true
                        } else false
                    },
                )
            }
            if (text.isNotEmpty()) Text("✕", fontSize = 12.sp, modifier = Modifier.clickable { text = "" })
        }
        DropdownMenu(expanded = slash && matches.isNotEmpty(), onDismissRequest = {}, properties = PopupProperties(focusable = false)) {
            matches.forEach { a ->
                DropdownMenuItem(
                    text = { Text("${a.slash}   ${a.label}", fontSize = 13.sp) },
                    leadingIcon = { Icon(a.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = { text = ""; a.run() },
                )
            }
        }
    }
}

/** A clock chip; clicking it opens the three clocks and the market pills. They only tick while open. */
@Composable
fun WorldChip(c: Controller) {
    var open by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Instant.now()
            delay(30_000)
        }
    }
    val ny = now.atZone(ZoneId.of("America/New_York")).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)).lowercase()
    Box {
        OutlinedButton(
            onClick = { open = true }, modifier = Modifier.height(30.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Icon(Icons.Outlined.Schedule, contentDescription = "Clocks", modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("NY $ny", fontSize = 12.sp, maxLines = 1)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.width(320.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorldClocks()
                Text("Stock markets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                MarketStrip()
            }
        }
    }
}
