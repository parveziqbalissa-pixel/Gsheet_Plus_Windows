package gsp

import java.nio.file.Files
import java.nio.file.Path

/** A running total shown on the panel: the sum of one number column. [period] is TODAY, MONTH or ALL. */
class PanelTotal(val name: String, val tableId: Long, val columnId: Long, val period: String)

/** A one-click row for the panel: fixed [values] (by column id) and optionally one column that is asked for each time. */
class PanelTemplate(val name: String, val tableId: Long, val values: Map<Long, String>, val askColumnId: Long?)

/** The few app settings, kept in settings.json next to the data. */
class AppSettings(private val file: Path) {
    /** Seconds between automatic syncs of the open table; 0 turns it off. */
    var syncSeconds: Int = 15
    var dark: Boolean = false
    /** Height in dp of table rows that hold pictures (0 = no pictures in the table). */
    var pictureRows: Int = 96
    /** Pictures added are shrunk to this longest side in pixels (0 keeps them as they are). */
    var pictureMaxSide: Int = 1600
    var reportBusiness: String = ""
    var reportLine2: String = ""
    var reportLogo: String? = null
    var dailyBackup: Boolean = true
    var pinSalt: String? = null
    var pinHash: String? = null
    var tableView: String = "LIST"
    var tableZoom: Float = 1f
    var tableSort: String = "MODIFIED"
    /** Tables shown as tiles in the floating panel, in order; empty = pinned then recent. */
    var panelTables: List<Long> = emptyList()
    /** Compact strip (clocks, markets, three capture buttons) instead of the full panel. */
    var panelCompact: Boolean = false
    /** After Screenshot, Picture file, Voice or Text in the panel, ask whether to add more to the same row. */
    var panelAskMore: Boolean = true
    /** Keep the panel's Save to table between runs (otherwise Inbox every time the app starts). */
    var panelRemember: Boolean = false
    /** Show the panel as a side pane inside the main window (when the window is wide enough). */
    var panelInApp: Boolean = true
    /** Mini mode: the window takes one quarter of the screen. */
    var miniMode: Boolean = false
    var panelTargetId: Long? = null
    /** Global key combination that shows or hides the panel: "Ctrl+Alt+G", "Ctrl+Alt+Space", "Win+Shift+G" or "Off". */
    var panelShortcut: String = "Ctrl+Alt+G"
    var panelX: Int? = null
    var panelY: Int? = null
    var panelTotals: List<PanelTotal> = emptyList()
    var panelTemplates: List<PanelTemplate> = emptyList()

    init {
        runCatching {
            val o = Json.parse(Files.readString(file)).obj()
            if (o != null) {
                syncSeconds = (o["syncSeconds"] as? Number)?.toInt()?.takeIf { it == 0 || it in 5..3600 } ?: 15
                dark = o["dark"] == true
                pictureRows = (o["pictureRows"] as? Number)?.toInt()?.takeIf { it == 0 || it in 48..400 } ?: 96
                pictureMaxSide = (o["pictureMaxSide"] as? Number)?.toInt()?.takeIf { it == 0 || it in 400..6000 } ?: 1600
                reportBusiness = o["reportBusiness"].text()
                reportLine2 = o["reportLine2"].text()
                reportLogo = o["reportLogo"] as? String
                dailyBackup = o["dailyBackup"] != false
                pinSalt = o["pinSalt"] as? String
                pinHash = o["pinHash"] as? String
                tableView = (o["tableView"] as? String) ?: "LIST"
                tableZoom = ((o["tableZoom"] as? Number)?.toFloat() ?: 1f).coerceIn(0.7f, 1.6f)
                tableSort = (o["tableSort"] as? String) ?: "MODIFIED"
                panelTables = o["panelTables"].arr().orEmpty().mapNotNull { (it as? Number)?.toLong() }
                panelCompact = o["panelCompact"] == true
                panelAskMore = o["panelAskMore"] != false
                panelRemember = o["panelRemember"] == true
                panelInApp = o["panelInApp"] != false
                miniMode = o["miniMode"] == true
                panelTargetId = (o["panelTargetId"] as? Number)?.toLong()
                panelShortcut = (o["panelShortcut"] as? String)?.takeIf { it in GlobalHotKey.choices } ?: "Ctrl+Alt+G"
                panelX = (o["panelX"] as? Number)?.toInt()
                panelY = (o["panelY"] as? Number)?.toInt()
                panelTotals = o["panelTotals"].arr().orEmpty().mapNotNull { item ->
                    val m = item.obj() ?: return@mapNotNull null
                    val tid = (m["tableId"] as? Number)?.toLong() ?: return@mapNotNull null
                    val cid = (m["columnId"] as? Number)?.toLong() ?: return@mapNotNull null
                    PanelTotal(m["name"].text(), tid, cid, m["period"].text().ifEmpty { "TODAY" })
                }
                panelTemplates = o["panelTemplates"].arr().orEmpty().mapNotNull { item ->
                    val m = item.obj() ?: return@mapNotNull null
                    val tid = (m["tableId"] as? Number)?.toLong() ?: return@mapNotNull null
                    val values = m["values"].obj().orEmpty().entries.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v.text() } }.toMap()
                    PanelTemplate(m["name"].text(), tid, values, (m["askColumnId"] as? Number)?.toLong())
                }
            }
        }
    }

    fun save() {
        runCatching {
            Files.createDirectories(file.parent)
            Files.writeString(file, Json.write(mapOf(
                "syncSeconds" to syncSeconds, "dark" to dark, "pictureRows" to pictureRows, "pictureMaxSide" to pictureMaxSide,
                "reportBusiness" to reportBusiness, "reportLine2" to reportLine2, "reportLogo" to reportLogo,
                "dailyBackup" to dailyBackup, "pinSalt" to pinSalt, "pinHash" to pinHash,
                "tableView" to tableView, "tableZoom" to tableZoom.toDouble(), "tableSort" to tableSort, "panelTables" to panelTables, "panelCompact" to panelCompact, "panelAskMore" to panelAskMore, "panelRemember" to panelRemember, "panelInApp" to panelInApp, "miniMode" to miniMode, "panelTargetId" to panelTargetId, "panelShortcut" to panelShortcut, "panelX" to panelX, "panelY" to panelY,
                "panelTotals" to panelTotals.map { mapOf("name" to it.name, "tableId" to it.tableId, "columnId" to it.columnId, "period" to it.period) },
                "panelTemplates" to panelTemplates.map { t ->
                    mapOf("name" to t.name, "tableId" to t.tableId, "values" to t.values.mapKeys { it.key.toString() }, "askColumnId" to t.askColumnId)
                },
            )))
        }
    }
}
