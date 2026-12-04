package gsp

import java.awt.Color
import java.awt.Cursor
import java.awt.Graphics
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Rectangle
import java.awt.Robot
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.swing.JFrame
import javax.swing.JPanel

/** Lets the person drag a rectangle on the screen and gives back that part as a picture. */
object ScreenGrab {
    /** Call on the UI thread, after any of our own windows are hidden. [onDone] gets the picture, or null when cancelled. */
    fun selectRegion(onDone: (BufferedImage?) -> Unit) {
        val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
        val bounds = screens.reduce { a, b -> a.union(b) }
        val shot = try {
            Robot().createScreenCapture(bounds)
        } catch (e: Exception) {
            onDone(null)
            return
        }
        val frame = JFrame()
        frame.isUndecorated = true
        frame.isAlwaysOnTop = true
        frame.bounds = bounds
        var start: Point? = null
        var end: Point? = null
        fun selection(): Rectangle? {
            val s = start ?: return null
            val e = end ?: return null
            return Rectangle(minOf(s.x, e.x), minOf(s.y, e.y), Math.abs(s.x - e.x), Math.abs(s.y - e.y))
        }
        var finished = false
        fun finish(result: BufferedImage?) {
            if (finished) return
            finished = true
            frame.dispose()
            onDone(result)
        }
        val panel = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                g.drawImage(shot, 0, 0, null)
                g.color = Color(0, 0, 0, 110)
                g.fillRect(0, 0, width, height)
                selection()?.let { r ->
                    g.drawImage(shot, r.x, r.y, r.x + r.width, r.y + r.height, r.x, r.y, r.x + r.width, r.y + r.height, null)
                    g.color = Color(0x29, 0x62, 0xFF)
                    g.drawRect(r.x, r.y, r.width, r.height)
                }
                g.color = Color.WHITE
                g.drawString("Drag to choose the area. Esc cancels.", 20, 30)
            }
        }
        panel.cursor = Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR)
        panel.isFocusable = true
        panel.addMouseListener(object : MouseAdapter() {
            override fun mousePressed(e: MouseEvent) {
                start = e.point
                end = e.point
                panel.repaint()
            }

            override fun mouseReleased(e: MouseEvent) {
                end = e.point
                val r = selection()
                if (r == null || r.width < 5 || r.height < 5) {
                    finish(null)
                } else {
                    val clipped = r.intersection(Rectangle(0, 0, shot.width, shot.height))
                    finish(if (clipped.isEmpty) null else shot.getSubimage(clipped.x, clipped.y, clipped.width, clipped.height))
                }
            }
        })
        panel.addMouseMotionListener(object : MouseAdapter() {
            override fun mouseDragged(e: MouseEvent) {
                end = e.point
                panel.repaint()
            }
        })
        panel.addKeyListener(object : KeyAdapter() {
            override fun keyPressed(e: KeyEvent) {
                if (e.keyCode == KeyEvent.VK_ESCAPE) finish(null)
            }
        })
        frame.contentPane = panel
        frame.isVisible = true
        frame.toFront()
        panel.requestFocusInWindow()
    }
}
