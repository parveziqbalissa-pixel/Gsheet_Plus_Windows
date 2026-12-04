package gsp

import java.nio.file.Path
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import kotlin.concurrent.thread

/** Records the microphone into a WAV file (16 kHz, mono: clear speech, about 2 MB a minute). */
class VoiceRecorder {
    private var line: TargetDataLine? = null
    private var worker: Thread? = null

    /** Starts recording into [target]; returns an error message, or null when it started. */
    fun start(target: Path): String? {
        val format = AudioFormat(16000f, 16, 1, true, false)
        val info = DataLine.Info(TargetDataLine::class.java, format)
        if (!AudioSystem.isLineSupported(info)) return "No microphone was found on this PC."
        val opened = try {
            (AudioSystem.getLine(info) as TargetDataLine).also { it.open(format); it.start() }
        } catch (e: Exception) {
            return "Could not use the microphone. Check Windows Settings > Privacy > Microphone."
        }
        line = opened
        worker = thread(isDaemon = true, name = "voice-recorder") {
            runCatching { AudioSystem.write(AudioInputStream(opened), AudioFileFormat.Type.WAVE, target.toFile()) }
        }
        return null
    }

    /** Stops and finishes the file. */
    fun stop() {
        runCatching { line?.stop() }
        runCatching { line?.close() }
        runCatching { worker?.join(3000) }
        line = null
    }
}
