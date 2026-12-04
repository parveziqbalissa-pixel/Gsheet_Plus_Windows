package gsp

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One system-wide key combination (Windows RegisterHotKey) that calls [register]'s callback. */
object GlobalHotKey {
    /** The combinations offered in Settings. */
    val choices = listOf("Off", "Ctrl+Alt+G", "Ctrl+Alt+Space", "Win+Shift+G")

    private const val MOD_ALT = 0x1
    private const val MOD_CONTROL = 0x2
    private const val MOD_SHIFT = 0x4
    private const val MOD_WIN = 0x8
    private const val MOD_NOREPEAT = 0x4000

    private var worker: Thread? = null
    @Volatile
    private var workerId = 0

    private fun spec(name: String): Pair<Int, Int>? = when (name) {
        "Ctrl+Alt+G" -> (MOD_CONTROL or MOD_ALT) to 0x47
        "Ctrl+Alt+Space" -> (MOD_CONTROL or MOD_ALT) to 0x20
        "Win+Shift+G" -> (MOD_WIN or MOD_SHIFT) to 0x47
        else -> null
    }

    /** Stops listening for the current combination. */
    fun unregister() {
        val id = workerId
        if (id != 0) runCatching { User32.INSTANCE.PostThreadMessage(id, WinUser.WM_QUIT, WinDef.WPARAM(0), WinDef.LPARAM(0)) }
        runCatching { worker?.join(1000) }
        worker = null
        workerId = 0
    }

    /** Starts listening for [name]; returns an error message, or null when it works (or [name] is "Off"). */
    fun register(name: String, onPressed: () -> Unit): String? {
        unregister()
        val (mods, vk) = spec(name) ?: return null
        val result = CompletableFuture<Boolean>()
        worker = thread(isDaemon = true, name = "global-hotkey") {
            try {
                val user32 = User32.INSTANCE
                workerId = Kernel32.INSTANCE.GetCurrentThreadId()
                val ok = user32.RegisterHotKey(null, 1, mods or MOD_NOREPEAT, vk)
                result.complete(ok)
                if (ok) {
                    val msg = WinUser.MSG()
                    while (user32.GetMessage(msg, null, 0, 0) > 0) {
                        if (msg.message == WinUser.WM_HOTKEY) runCatching { onPressed() }
                    }
                    user32.UnregisterHotKey(null, 1)
                }
            } catch (e: Throwable) {
                result.complete(false)
            }
        }
        val ok = runCatching { result.get(3, TimeUnit.SECONDS) }.getOrDefault(false)
        if (!ok) {
            workerId = 0
            return "Could not use $name - another program may already use it. Pick another combination in Settings."
        }
        return null
    }
}
