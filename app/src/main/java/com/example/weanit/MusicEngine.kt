package com.example.weanit

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import android.provider.MediaStore
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

/** One set of rendered loops at one tempo, key and swing. All loops are the same length. */
internal class LoopBank(val loops: Array<ShortArray>, val bpm: Double) {
    val length: Int get() = loops.first().size
}

internal fun renderBank(
    bpm: Double, transpose: Int, swing: Double, pack: MusicPack = MusicPack.HOUSE, major: Boolean = pack.defaultMajor,
    progress: (Int) -> Unit = {}
): LoopBank {
    val synth = MusicSynth(bpm, transpose, swing, pack, major)
    val done = java.util.concurrent.atomic.AtomicInteger()
    // Each loop is made separately, so they're shared across the phone's processor cores.
    val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    val pool = java.util.concurrent.Executors.newFixedThreadPool(threads)
    try {
        val jobs = MusicPad.entries.map { pad ->
            pool.submit<ShortArray> {
                val rendered = synth.render(pad)
                progress(done.incrementAndGet())
                ShortArray(rendered.size) { (rendered[it] * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort() }
            }
        }
        return LoopBank(jobs.map { it.get() }.toTypedArray(), bpm)
    } finally {
        pool.shutdown()
    }
}

/**
 * The live mixer. A single audio thread reads every playing loop at the same shared position, so
 * all loops stay locked to one 16-beat clock and a pad joins exactly in time the moment it's tapped.
 * Pads fade in and out over a few milliseconds so there are never clicks, and a limiter keeps any
 * number of stacked loops from distorting.
 */
internal class MusicEngine {
    @Volatile private var bank: LoopBank? = null
    /** Where each pad is heading: 1 when on, 0 when off. */
    private val targets = FloatArray(MusicPad.entries.size)
    private val gains = FloatArray(MusicPad.entries.size)
    val rowVolumes = FloatArray(MusicRow.entries.size) { 1f }
    /** Each pad's own volume, from 0 (silent) to [MAX_PAD_VOLUME]. Set by holding a pad and sliding. */
    val padVolumes = FloatArray(MusicPad.entries.size) { 1f }

    @Volatile var muted = false
    @Volatile var fxA = false
    @Volatile var fxB = false
    /** -1 (low-pass, darker) to 0 (off) to 1 (high-pass, thinner). */
    @Volatile var filterX = 0f
    /** 0 (smooth) to 1 (resonant, peaky). */
    @Volatile var filterY = 0f

    /** The loop position the listener is hearing now, from 0 to 1, for the pad circles. */
    @Volatile var progress = 0f
        private set
    @Volatile var recording = false
        private set

    private var position = 0
    @Volatile private var resetRequested = false
    @Volatile private var running = false
    private var thread: Thread? = null
    private var track: AudioTrack? = null
    private var recorder: WavRecorder? = null

    /**
     * Perfect sync: pad changes wait for the top of the next loop, so a new loop always starts from its
     * beginning, exactly on the beat, and the loop it replaces finishes completely first.
     */
    @Volatile var perfectSync = true
    /** Changes waiting for the next loop: [NONE], or 0 (turn off) / 1 (turn on). */
    private val pending = java.util.concurrent.atomic.AtomicIntegerArray(MusicPad.entries.size).apply {
        for (i in 0 until length()) set(i, NONE)
    }
    /** Goes up whenever waiting changes are applied, so the screen knows to redraw the pads. */
    @Volatile var changes = 0
        private set
    /** Fade speed per pad: quick for changes landing on the downbeat, so the first hit keeps its punch. */
    private val fades = FloatArray(MusicPad.entries.size) { FADE }

    fun isOn(pad: MusicPad) = targets[pad.ordinal] > 0f
    fun anyOn() = targets.any { it > 0f }
    fun isWaiting(pad: MusicPad) = pending.get(pad.ordinal) != NONE
    /** True if the pad is waiting to start, false if waiting to stop. Only meaningful when [isWaiting]. */
    fun waitingToStart(pad: MusicPad) = pending.get(pad.ordinal) == 1
    private fun silent() = !anyOn() && gains.all { it < SILENT }

    fun anyWaitingToStart() = (0 until pending.length()).any { pending.get(it) == 1 }

    /**
     * Turns a pad on or off. With [perfectSync], turning on waits for the top of the next loop.
     * Turning off is instant, unless another loop is already lined up: then the stop lines up too,
     * so the old loop hands over to the new one on the same downbeat. When nothing is playing,
     * a loop always starts at once, from the downbeat.
     */
    fun request(pad: MusicPad, on: Boolean) {
        if (!on && perfectSync && isOn(pad) && anyWaitingToStart() && !silent()) {
            pending.set(pad.ordinal, 0)
            return
        }
        if (!on || !perfectSync || silent()) {
            pending.set(pad.ordinal, NONE)
            setPad(pad, on)
            return
        }
        pending.set(pad.ordinal, if (isOn(pad)) NONE else 1)
    }

    /**
     * For swapping loops in a row ("One loop per row"): with [perfectSync] the old loop plays to the end
     * of its loop and hands over to the new one on the downbeat. Otherwise it stops at once.
     */
    fun stopAtLoopEnd(pad: MusicPad) {
        if (!perfectSync || silent()) request(pad, false) else pending.set(pad.ordinal, 0)
    }

    fun cancelWaiting(pad: MusicPad) = pending.set(pad.ordinal, NONE)

    /** Stops a pad straight away, even if its stop was lined up for the end of the loop. */
    fun stopNow(pad: MusicPad) {
        pending.set(pad.ordinal, NONE)
        setPad(pad, false)
    }

    fun setPad(pad: MusicPad, on: Boolean) {
        // Starting from silence begins at the downbeat, so the first loop always starts on beat one.
        if (on && !anyOn() && gains.all { it < SILENT }) resetRequested = true
        targets[pad.ordinal] = if (on) 1f else 0f
    }

    fun stopAll() {
        for (i in 0 until pending.length()) pending.set(i, NONE)
        targets.fill(0f)
    }

    /** Swaps in loops at a new tempo, key or swing. The playing position is scaled, so the groove carries on. */
    fun load(newBank: LoopBank) {
        bank = newBank
    }

    /** Stops everything and drops the current sounds, so nothing from an old pack can play while a new one is made. */
    fun unload() {
        stopAll()
        padVolumes.fill(1f)
        bank = null
    }

    fun start() {
        if (running) return
        running = true
        val minBytes = AudioTrack.getMinBufferSize(MusicSynth.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bytes = max(minBytes, BLOCK * 2 * 4)
        val builder = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(MusicSynth.SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(bytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= 26) builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        val created = runCatching { builder.build() }.getOrNull() ?: run { running = false; return }
        track = created
        created.play()
        val latencyFrames = bytes / 2
        thread = Thread({ loop(created, latencyFrames) }, "WeanItMusic").apply { start() }
    }

    fun release() {
        running = false
        thread?.join(500)
        thread = null
        stopRecording()
        track?.let {
            runCatching { it.stop() }
            it.release()
        }
        track = null
    }

    fun startRecording(file: File) {
        if (recording) return
        recorder = WavRecorder(file).also { it.start() }
        recording = true
    }

    /** Stops recording and returns the finished WAV file, or null if nothing was recording. */
    fun stopRecording(): File? {
        if (!recording) return null
        recording = false
        return recorder?.finish().also { recorder = null }
    }

    // Everything below runs on the audio thread only.

    private val delayA = FloatArray(MusicSynth.SAMPLE_RATE * 2)
    private val delayB = FloatArray(MusicSynth.SAMPLE_RATE * 2)
    private var delayWrite = 0
    private var sendA = 0f
    private var sendB = 0f
    private var muteGain = 1f
    private var autoGain = 1f
    private var limiterEnvelope = 0f
    private var low1 = 0f
    private var low2 = 0f
    private var cutoff = 0f
    private var lastLength = 0

    private fun loop(output: AudioTrack, latencyFrames: Int) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val block = ShortArray(BLOCK)
        while (running) {
            val current = bank
            if (current == null) {
                block.fill(0)
            } else {
                render(current, block)
                progress = (((position - latencyFrames) % current.length + current.length) % current.length).toFloat() / current.length
            }
            if (recording) recorder?.write(block.copyOf())
            output.write(block, 0, block.size)
        }
    }

    private fun render(current: LoopBank, block: ShortArray) {
        val length = current.length
        if (lastLength != 0 && lastLength != length) {
            // New tempo: keep the same place in the bar.
            position = (position.toLong() * length / lastLength).toInt().coerceIn(0, length - 1)
        }
        lastLength = length
        if (resetRequested) {
            position = 0
            resetRequested = false
        }
        // Back to the gentle fade once a quick downbeat change has landed.
        for (pad in gains.indices) if (fades[pad] == QUICK_FADE && abs(gains[pad] - targets[pad]) < 0.01f) fades[pad] = FADE
        val active = targets.count { it > 0f }
        val beat = 60.0 / current.bpm * MusicSynth.SAMPLE_RATE
        val delayTimeA = (beat * 0.75).toInt().coerceAtMost(delayA.size - 1)
        val delayTimeB = (beat * 0.5).toInt().coerceAtMost(delayB.size - 1)
        // More loops are turned down a little each, so the mix stays at a steady level as you stack them.
        val wantedGain = if (active <= 1) 1f else active.toFloat().pow(-0.35f)
        val x = filterX
        val wantedCutoff = when {
            x < -FILTER_DEAD_ZONE -> 18_000f * 0.012f.pow((-x - FILTER_DEAD_ZONE) / (1 - FILTER_DEAD_ZONE))
            x > FILTER_DEAD_ZONE -> 20f + 5_000f * ((x - FILTER_DEAD_ZONE) / (1 - FILTER_DEAD_ZONE)).pow(2)
            else -> 0f
        }
        cutoff = if (wantedCutoff == 0f) 0f else if (cutoff == 0f) wantedCutoff else cutoff + (wantedCutoff - cutoff) * 0.3f
        val g = if (cutoff > 0f) tan(PI * cutoff.coerceAtMost(19_000f) / MusicSynth.SAMPLE_RATE).toFloat() else 0f
        val k = 1.4f - filterY * 1.3f
        val a1 = 1f / (1f + g * (g + k))
        val a2 = g * a1
        val a3 = g * a2
        val lowPass = x < 0
        val silent = active == 0 && gains.all { it < SILENT }

        for (i in block.indices) {
            var mix = 0f
            for (pad in gains.indices) {
                val target = targets[pad] * rowVolumes[MusicPad.entries[pad].row.ordinal] * padVolumes[pad]
                val gain = gains[pad] + (target - gains[pad]) * fades[pad]
                gains[pad] = gain
                if (gain > SILENT) mix += current.loops[pad][position] * gain / 32768f
            }
            autoGain += (wantedGain - autoGain) * FADE
            mix *= autoGain

            // FX A: a single dotted-eighth echo. FX B: a rhythmic eighth-note echo that keeps repeating.
            sendA += ((if (fxA) 1f else 0f) - sendA) * FADE
            sendB += ((if (fxB) 1f else 0f) - sendB) * FADE
            val readA = (delayWrite - delayTimeA + delayA.size) % delayA.size
            val readB = (delayWrite - delayTimeB + delayB.size) % delayB.size
            val echoA = delayA[readA]
            val echoB = delayB[readB]
            delayA[delayWrite] = mix * sendA + echoA * 0.3f
            delayB[delayWrite] = mix * sendB + echoB * 0.62f
            delayWrite = (delayWrite + 1) % delayA.size
            var out = mix + echoA * 0.8f + echoB * 0.7f

            if (g > 0f) {
                // A state-variable filter: smooth, stable, and resonant when filterY is up.
                val v3 = out - low2
                val v1 = a1 * low1 + a2 * v3
                val v2 = low2 + a2 * low1 + a3 * v3
                low1 = 2 * v1 - low1
                low2 = 2 * v2 - low2
                out = if (lowPass) v2 else out - k * v1 - v2
            }

            muteGain += ((if (muted) 0f else 1f) - muteGain) * MUTE_FADE
            out *= muteGain

            // Limiter: fast to catch peaks, slow to let go, then a soft clip as a final guard.
            val level = abs(out)
            limiterEnvelope = if (level > limiterEnvelope) level else limiterEnvelope * LIMITER_RELEASE
            if (limiterEnvelope > LIMIT) out *= LIMIT / limiterEnvelope
            out = (out / (1 + abs(out) * 0.1f)).coerceIn(-1f, 1f)
            block[i] = (out * 32767).toInt().toShort()

            if (!silent) {
                position = (position + 1) % length
                if (position == 0) applyWaiting()
            }
        }
        if (silent) position = 0
    }

    /** At the top of the loop: every waiting change happens now, together, right on the downbeat. */
    private fun applyWaiting() {
        var applied = false
        for (pad in gains.indices) {
            val change = pending.getAndSet(pad, NONE)
            if (change == NONE) continue
            targets[pad] = change.toFloat()
            fades[pad] = QUICK_FADE
            applied = true
        }
        if (applied) changes++
    }

    companion object {
        const val MAX_PAD_VOLUME = 1.5f
        private const val NONE = -1
        private const val BLOCK = 512
        private const val SILENT = 0.0005f
        /** About 10 ms fades, so turning loops on or off never clicks. */
        private val FADE = (1 - exp(-1.0 / (0.01 * MusicSynth.SAMPLE_RATE))).toFloat()
        /** About 1.5 ms: fast enough to keep the downbeat sharp, slow enough not to click. */
        private val QUICK_FADE = (1 - exp(-1.0 / (0.0015 * MusicSynth.SAMPLE_RATE))).toFloat()
        private val MUTE_FADE = (1 - exp(-1.0 / (0.004 * MusicSynth.SAMPLE_RATE))).toFloat()
        private val LIMITER_RELEASE = exp(-1.0 / (0.15 * MusicSynth.SAMPLE_RATE)).toFloat()
        private const val LIMIT = 0.89f
        private const val FILTER_DEAD_ZONE = 0.08f
    }
}

/** Writes 16-bit mono WAV audio on its own thread, so saving never stutters the music. */
private class WavRecorder(private val file: File) {
    private val queue = LinkedBlockingQueue<ShortArray>()
    @Volatile private var open = true
    private var thread: Thread? = null
    private var bytes = 0L

    fun start() {
        thread = Thread({
            RandomAccessFile(file, "rw").use { out ->
                out.setLength(0)
                out.write(ByteArray(44))
                val buffer = java.nio.ByteBuffer.allocate(MAX_BLOCK * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                while (open || queue.isNotEmpty()) {
                    val block = queue.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    buffer.clear()
                    block.forEach { buffer.putShort(it) }
                    out.write(buffer.array(), 0, block.size * 2)
                    bytes += block.size * 2
                }
                out.seek(0)
                out.write(wavHeader(bytes))
            }
        }, "WeanItRecorder").apply { start() }
    }

    fun write(block: ShortArray) {
        if (open && block.size <= MAX_BLOCK) queue.offer(block)
    }

    fun finish(): File {
        open = false
        thread?.join(3_000)
        return file
    }

    companion object {
        private const val MAX_BLOCK = 4096
    }
}

internal fun wavHeader(dataBytes: Long, sampleRate: Int = MusicSynth.SAMPLE_RATE): ByteArray {
    val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVE".toByteArray())
    header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
        .putShort(2).putShort(16)
    header.put("data".toByteArray()).putInt(dataBytes.toInt())
    return header.array()
}

/** Copies a finished recording into the phone's Music folder, in a "Wean It" folder. */
internal fun saveRecordingToPhone(context: Context, file: File): Boolean = runCatching {
    val resolver = context.contentResolver
    val name = "WeanIt-jam-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
    val values = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.wav")
        put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Wean It")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
    val copied = resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) }; true } ?: false
    if (Build.VERSION.SDK_INT >= 29) {
        resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
    }
    if (!copied) resolver.delete(uri, null, null)
    copied
}.getOrDefault(false)
