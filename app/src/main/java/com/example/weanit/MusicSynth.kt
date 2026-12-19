package com.example.weanit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Makes every Music Maker loop in code, so the tool adds almost nothing to the app's size and
 * has no sample licences to worry about. Every loop is exactly [MusicSynth.LOOP_BEATS] beats long
 * at [MusicSynth.BPM], so they all line up and loop with no gap. Sounds that ring past the end of
 * the loop wrap round to the start, which is what makes the join seamless.
 */
internal class MusicSynth(
    val bpm: Double = DEFAULT_BPM,
    /** Semitones up or down from A minor. Drums aren't affected. */
    val transpose: Int = 0,
    /** 0 is straight; up to [MAX_SWING] pushes every second sixteenth later for a shuffled groove. */
    val swing: Double = 0.0,
    /** Which genre's sounds to make. */
    val pack: MusicPack = MusicPack.HOUSE,
    /** Major key instead of the pack's minor key: each pack has its own major chord progression. */
    val major: Boolean = false
) {
    companion object {
        const val SAMPLE_RATE = 44_100
        const val DEFAULT_BPM = 133.0
        const val MIN_BPM = 70
        const val MAX_BPM = 180
        const val MAX_SWING = 0.5
        const val LOOP_BEATS = 16
        private const val STEPS_PER_BEAT = 4
        const val STEPS = LOOP_BEATS * STEPS_PER_BEAT

        /** Every loop is brought to this loudness (RMS) so no pad is louder than another. */
        const val TARGET_RMS = 0.14f
        private const val PEAK_LIMIT = 0.95f

        /** Scales the loop to [TARGET_RMS], never letting a peak go past [PEAK_LIMIT]. */
        internal fun normalise(loop: FloatArray): FloatArray {
            // Remove any DC offset first. Exact for a loop, and it frees up headroom.
            val mean = loop.sumOf { it.toDouble() } / loop.size
            for (index in loop.indices) loop[index] -= mean.toFloat()
            // Loudness is measured the way ears hear it: very deep bass counts for less, and bright
            // sounds (hats, cymbals) count for more, so a cymbal loop isn't left louder than a bass loop.
            var sum = 0.0
            var peak = 0f
            var low = 0.0
            var high = 0.0
            var previous = 0.0
            val lowCoefficient = 1 - exp(-2 * PI * 1500.0 / SAMPLE_RATE)
            val highPass = exp(-2 * PI * 60.0 / SAMPLE_RATE)
            for (value in loop) {
                low += lowCoefficient * (value - low)
                val shelved = value + 0.6 * (value - low)
                high = highPass * (high + shelved - previous)
                previous = shelved
                sum += high * high
                peak = max(peak, abs(value))
            }
            val rms = sqrt(sum / loop.size).toFloat()
            if (rms <= 0f || peak <= 0f) return loop
            val gain = min(TARGET_RMS / rms, PEAK_LIMIT / peak)
            for (index in loop.indices) loop[index] *= gain
            return loop
        }

        fun loopSamplesAt(bpm: Double): Int = (LOOP_BEATS * 60.0 / bpm * SAMPLE_RATE).roundToInt()
    }

    /** Loop length in samples. Every loop at this tempo is exactly this long. */
    val loopSamples: Int = loopSamplesAt(bpm)
    internal val stepSamples: Double = loopSamples.toDouble() / STEPS

    /** One chord per bar. Minor: A minor, F, C, G. Major: A, F sharp minor, D, E. */
    private val ROOTS = if (major) intArrayOf(45, 42, 38, 40) else intArrayOf(45, 41, 48, 43)
    private val CHORDS = if (major) arrayOf(intArrayOf(57, 61, 64), intArrayOf(54, 57, 61), intArrayOf(54, 57, 62), intArrayOf(52, 56, 59))
        else arrayOf(intArrayOf(57, 60, 64), intArrayOf(53, 57, 60), intArrayOf(52, 55, 60), intArrayOf(55, 59, 62))

    /**
     * Moves a melody note written in the pack's minor key into its major key, by scale step: the
     * minor third, sixth and seventh each go up a semitone. Chords don't use this; they have their own
     * major progressions, because shifting them note by note would make some of them sour.
     */
    fun k(midi: Int): Int {
        if (!major || midi < 0) return midi
        val interval = ((midi - pack.keyRoot) % 12 + 12) % 12
        return if (interval == 3 || interval == 8 || interval == 10) midi + 1 else midi
    }

    fun k(notes: IntArray): IntArray = IntArray(notes.size) { k(notes[it]) }

    fun stepStart(step: Int): Int = ((step + if (step % 2 == 1) swing else 0.0) * stepSamples).roundToInt()
    internal fun steps(count: Double): Int = (count * stepSamples).roundToInt()
    fun hz(midi: Int): Double = 440.0 * 2.0.pow((midi + transpose - 69) / 12.0)

    /** Renders one pad's loop, already loudness-matched. */
    fun render(pad: MusicPad): FloatArray {
        val out = FloatArray(loopSamples)
        val random = Random(pad.ordinal * 7919 + 13 + pack.ordinal * 104729)
        when (pack) {
            MusicPack.HOUSE -> renderHouse(pad, out, random)
            MusicPack.DUBSTEP -> renderDubstep(pad.ordinal, out, random)
            MusicPack.DNB -> renderDrumAndBass(pad.ordinal, out, random)
            MusicPack.DANCE -> renderDance(pad.ordinal, out, random)
            MusicPack.TECHNO -> renderTechno(pad.ordinal, out, random)
            MusicPack.TRAP -> renderTrap(pad.ordinal, out, random)
            MusicPack.HIPHOP -> renderHipHop(pad.ordinal, out, random)
        }
        return normalise(out)
    }

    /** The original House and Garage pack, at 133 BPM in A minor. */
    private fun renderHouse(pad: MusicPad, out: FloatArray, random: Random) {
        when (pad) {
            MusicPad.DRUMS_FOUR -> for (step in 0 until STEPS) {
                if (step % 4 == 0) kick(out, step)
                if (step % 16 == 4 || step % 16 == 12) clap(out, step, random)
                if (step % 4 == 2) hat(out, step, random, open = false, gain = 0.5f)
            }
            MusicPad.DRUMS_SYNC -> for (step in 0 until STEPS) {
                val inBar = step % 16
                if (inBar == 0 || inBar == 7 || inBar == 10) kick(out, step)
                if (inBar == 4 || inBar == 12) rim(out, step, 0.7f)
                if (inBar % 2 == 1) hat(out, step, random, open = false, gain = 0.25f)
            }
            MusicPad.DRUMS_BREAK -> for (step in 0 until STEPS) {
                val inBar = step % 16
                val lastBar = step >= 48
                if (inBar == 0 || inBar == 10) kick(out, step, 0.9f)
                if (inBar == 4 || inBar == 12) snare(out, step, random, 1f)
                if (inBar == 7 || inBar == 15) snare(out, step, random, 0.25f)
                if (lastBar && inBar >= 12) snare(out, step, random, 0.35f + (inBar - 12) * 0.15f)
                if (step % 2 == 0) hat(out, step, random, open = false, gain = 0.3f)
            }
            MusicPad.DRUMS_HEAVY -> for (step in 0 until STEPS step 4) {
                kick(out, step, 1f, punch = 1.3f)
                subTail(out, step, if ((step / 4) % 4 == 3) 0.5 else 0.8)
            }
            MusicPad.BASS_HELD -> for (bar in 0 until 4) {
                bass(out, bar * 16, 15.0, ROOTS[bar], attack = 0.02, release = 0.08)
            }
            MusicPad.BASS_HITS -> for (bar in 0 until 4) {
                bass(out, bar * 16, 2.0, ROOTS[bar], release = 0.15, drive = 1.6)
                bass(out, bar * 16 + 10, 2.0, ROOTS[bar], release = 0.15, drive = 1.6)
            }
            MusicPad.BASS_OFFBEAT -> for (step in 2 until STEPS step 4) {
                bass(out, step, 1.5, ROOTS[step / 16], release = 0.04, drive = 1.3)
            }
            MusicPad.BASS_CALL -> for (bar in 0 until 4) {
                val root = ROOTS[bar]
                if (bar % 2 == 0) {
                    bass(out, bar * 16, 1.5, root)
                    bass(out, bar * 16 + 3, 1.5, root)
                    bass(out, bar * 16 + 6, 3.0, root + 12)
                } else {
                    bass(out, bar * 16 + 8, 1.5, root + 7)
                    bass(out, bar * 16 + 11, 1.5, root + 5)
                    bass(out, bar * 16 + 14, 2.0, root)
                }
            }
            MusicPad.PERC_OPEN -> for (step in 2 until STEPS step 4) hat(out, step, random, open = true, gain = 0.6f)
            MusicPad.PERC_SIXTEENTHS -> for (step in 0 until STEPS) {
                shaker(out, step, random, if (step % 4 == 2) 0.6f else if (step % 2 == 1) 0.35f else 0.22f)
            }
            MusicPad.PERC_ROLLS -> for (step in 0 until STEPS) {
                val inTwoBars = step % 32
                if (inTwoBars >= 28) {
                    // A quick roll into the next phrase: two hits per step, getting louder.
                    hat(out, step, random, open = false, gain = 0.25f + (inTwoBars - 28) * 0.08f)
                    hat(out, step, random, open = false, gain = 0.25f + (inTwoBars - 28) * 0.08f, offset = 0.5)
                } else if (step % 2 == 0) hat(out, step, random, open = false, gain = if (step % 4 == 2) 0.45f else 0.25f)
                if (step % 16 == 11) rim(out, step, 0.5f)
            }
            MusicPad.PERC_CONGA -> for (step in 0 until STEPS) {
                when (step % 16) {
                    0, 6 -> conga(out, step, 210.0, 0.8f)
                    3, 10 -> conga(out, step, 160.0, 0.7f)
                    12, 14 -> conga(out, step, 280.0, 0.55f)
                }
                if (step % 4 == 2) shaker(out, step, random, 0.15f)
            }
            MusicPad.CHORD_STABS -> for (step in 2 until STEPS step 4) {
                chord(out, step, 1.2, CHORDS[step / 16], Wave.SAW, cutoff = 2400.0, attack = 0.003, release = 0.09)
            }
            MusicPad.CHORD_PAD -> for (bar in 0 until 4) {
                chord(out, bar * 16, 16.0, CHORDS[bar], Wave.SAW, cutoff = 1100.0, attack = 0.35, release = 0.5, voices = 3)
            }
            MusicPad.CHORD_SKANK -> for (bar in 0 until 4) {
                for (inBar in intArrayOf(0, 3, 6, 10, 12)) {
                    chord(out, bar * 16 + inBar, 1.8, CHORDS[bar], Wave.SQUARE, cutoff = 1800.0, attack = 0.004, release = 0.12)
                }
            }
            MusicPad.CHORD_ARP -> for (step in 0 until STEPS) {
                val chord = CHORDS[step / 16]
                val note = chord[intArrayOf(0, 1, 2, 1)[step % 4]] + if (step % 8 >= 4) 12 else 0
                tone(out, step, 0.9, hz(note), Wave.SQUARE, gain = 0.5, attack = 0.002, release = 0.12, cutoff = 2600.0)
            }
            MusicPad.LEAD_RIFF -> melody(out, k(intArrayOf(76, -1, 74, 72, -1, 69, 72, -1, 74, -1, 76, 79, -1, 76, 74, -1)), 2.0)
            MusicPad.LEAD_BOUNCE -> for (step in 2 until STEPS step 4) {
                val note = CHORDS[step / 16][(step / 4) % 3] + 24
                tone(out, step, 1.2, hz(note), Wave.SAW, gain = 0.45, attack = 0.002, release = 0.07, cutoff = 3200.0)
            }
            MusicPad.LEAD_ANSWER -> for (bar in intArrayOf(1, 3)) {
                val phrase = k(if (bar == 1) intArrayOf(81, 79, 76, 79) else intArrayOf(81, 84, 81, 76))
                phrase.forEachIndexed { index, note ->
                    tone(out, bar * 16 + 8 + index * 2, 1.8, hz(note), Wave.SQUARE, gain = 0.5, attack = 0.004, release = 0.15, cutoff = 2400.0)
                }
            }
            MusicPad.LEAD_BELLS -> melody(out, k(intArrayOf(81, 76, 84, 81, 79, 76, 74, 76)), 4.0, Wave.SINE, bell = true)
        }
    }

    internal enum class Wave { SINE, SAW, SQUARE }

    /** Adds [value] at [index], wrapping round so tails carry into the start of the loop. */
    internal fun FloatArray.add(index: Int, value: Double) {
        val wrapped = ((index % size) + size) % size
        this[wrapped] += value.toFloat()
    }

    internal fun kick(out: FloatArray, step: Int, gain: Float = 1f, punch: Float = 1f) {
        val start = stepStart(step)
        val length = (0.32 * SAMPLE_RATE).toInt()
        var phase = 0.0
        for (i in 0 until length) {
            val t = i.toDouble() / SAMPLE_RATE
            val frequency = 48 + 110 * exp(-t * 32) * punch
            phase += 2 * PI * frequency / SAMPLE_RATE
            val body = sin(phase) * exp(-t * 9)
            val click = if (i < 60) (1 - i / 60.0) * 0.4 else 0.0
            out.add(start + i, (body + click) * gain)
        }
    }

    internal fun subTail(out: FloatArray, step: Int, seconds: Double) {
        val start = stepStart(step)
        val length = (seconds * SAMPLE_RATE).toInt()
        for (i in 0 until length) {
            val t = i.toDouble() / SAMPLE_RATE
            val fade = min(1.0, i / 400.0) * exp(-t * 3.2)
            // A touch of the second harmonic so it can be heard on phone speakers.
            val wave = sin(2 * PI * 55 * t) + 0.35 * sin(2 * PI * 110 * t)
            out.add(start + i, wave * fade * 0.55)
        }
    }

    /** Noise through a simple band filter, used by claps, snares, hats and shakers. */
    internal fun noiseHit(out: FloatArray, start: Int, seconds: Double, decay: Double, highPass: Double, lowPass: Double, gain: Double, random: Random) {
        val length = (seconds * SAMPLE_RATE).toInt()
        val hp = exp(-2 * PI * highPass / SAMPLE_RATE)
        val lp = 1 - exp(-2 * PI * lowPass / SAMPLE_RATE)
        var lowState = 0.0
        var highState = 0.0
        var previous = 0.0
        for (i in 0 until length) {
            val t = i.toDouble() / SAMPLE_RATE
            val noise = random.nextDouble() * 2 - 1
            lowState += lp * (noise - lowState)
            highState = hp * (highState + lowState - previous)
            previous = lowState
            out.add(start + i, highState * exp(-t * decay) * gain)
        }
    }

    internal fun clap(out: FloatArray, step: Int, random: Random) {
        val start = stepStart(step)
        // Three quick bursts, like several hands, then the main tail.
        for (burst in 0 until 3) noiseHit(out, start + burst * 280, 0.02, 120.0, 900.0, 5000.0, 0.6, random)
        noiseHit(out, start + 840, 0.22, 22.0, 900.0, 5000.0, 0.9, random)
    }

    internal fun snare(out: FloatArray, step: Int, random: Random, gain: Float) {
        val start = stepStart(step)
        noiseHit(out, start, 0.2, 24.0, 1200.0, 7000.0, 0.8 * gain, random)
        for (i in 0 until (0.12 * SAMPLE_RATE).toInt()) {
            val t = i.toDouble() / SAMPLE_RATE
            out.add(start + i, sin(2 * PI * 190 * t) * exp(-t * 30) * 0.5 * gain)
        }
    }

    internal fun hat(out: FloatArray, step: Int, random: Random, open: Boolean, gain: Float, offset: Double = 0.0) {
        val start = stepStart(step) + (offset * stepSamples).roundToInt()
        noiseHit(out, start, if (open) 0.28 else 0.05, if (open) 14.0 else 90.0, 7000.0, 14000.0, gain.toDouble(), random)
    }

    internal fun shaker(out: FloatArray, step: Int, random: Random, gain: Float) {
        noiseHit(out, stepStart(step), 0.07, 45.0, 5000.0, 11000.0, gain.toDouble(), random)
    }

    internal fun rim(out: FloatArray, step: Int, gain: Float) {
        val start = stepStart(step)
        for (i in 0 until (0.05 * SAMPLE_RATE).toInt()) {
            val t = i.toDouble() / SAMPLE_RATE
            val wave = sin(2 * PI * 1700 * t) * 0.6 + sin(2 * PI * 820 * t)
            out.add(start + i, wave * exp(-t * 90) * 0.6 * gain)
        }
    }

    internal fun conga(out: FloatArray, step: Int, frequency: Double, gain: Float) {
        val start = stepStart(step)
        var phase = 0.0
        for (i in 0 until (0.25 * SAMPLE_RATE).toInt()) {
            val t = i.toDouble() / SAMPLE_RATE
            phase += 2 * PI * frequency * (1 + 0.25 * exp(-t * 40)) / SAMPLE_RATE
            out.add(start + i, sin(phase) * exp(-t * 16) * 0.8 * gain)
        }
    }

    /** Sub bass with a little drive, so its harmonics carry on small speakers. */
    internal fun bass(out: FloatArray, step: Int, lengthSteps: Double, midi: Int, attack: Double = 0.005, release: Double = 0.06, drive: Double = 1.0) {
        val start = stepStart(step)
        val frequency = hz(midi)
        val held = steps(lengthSteps)
        val total = held + (release * SAMPLE_RATE).toInt()
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val envelope = envelope(i, held, attack, release)
            val raw = sin(2 * PI * frequency * t) + 0.3 * sin(4 * PI * frequency * t)
            val shaped = kotlin.math.tanh(raw * drive * 1.4) / kotlin.math.tanh(drive * 1.4)
            out.add(start + i, shaped * envelope * 0.8)
        }
    }

    internal fun chord(out: FloatArray, step: Int, lengthSteps: Double, notes: IntArray, wave: Wave, cutoff: Double,
                      attack: Double, release: Double, voices: Int = 1) {
        for (note in notes) {
            for (voice in 0 until voices) {
                val detune = 1 + (voice - (voices - 1) / 2.0) * 0.004
                tone(out, step, lengthSteps, hz(note) * detune, wave, gain = 0.35 / voices, attack = attack, release = release, cutoff = cutoff)
            }
        }
    }

    /** Plays [notes] evenly spaced across the loop; -1 is a rest. */
    internal fun melody(out: FloatArray, notes: IntArray, lengthSteps: Double, wave: Wave = Wave.SAW, bell: Boolean = false) {
        val spacing = STEPS / notes.size
        notes.forEachIndexed { index, note ->
            if (note < 0) return@forEachIndexed
            val step = index * spacing
            if (bell) {
                tone(out, step, 0.5, hz(note), Wave.SINE, gain = 0.5, attack = 0.002, release = 0.9)
                tone(out, step, 0.5, hz(note) * 2.76, Wave.SINE, gain = 0.15, attack = 0.002, release = 0.35)
            } else {
                tone(out, step, lengthSteps, hz(note), wave, gain = 0.45, attack = 0.003, release = 0.1, cutoff = 2800.0)
            }
        }
    }

    /** One note: an oscillator, an attack-hold-release envelope and an optional low-pass filter. */
    internal fun tone(out: FloatArray, step: Int, lengthSteps: Double, frequency: Double, wave: Wave, gain: Double,
                     attack: Double, release: Double, cutoff: Double? = null) {
        val start = stepStart(step)
        val held = steps(lengthSteps)
        val total = held + (release * SAMPLE_RATE).toInt()
        val increment = frequency / SAMPLE_RATE
        val lp = cutoff?.let { 1 - exp(-2 * PI * it / SAMPLE_RATE) }
        var phase = 0.0
        var filtered = 0.0
        for (i in 0 until total) {
            val raw = when (wave) {
                Wave.SINE -> sin(2 * PI * phase)
                Wave.SAW -> 2 * phase - 1 - polyBlep(phase, increment)
                Wave.SQUARE -> (if (phase < 0.5) 1.0 else -1.0) + polyBlep(phase, increment) - polyBlep((phase + 0.5) % 1.0, increment)
            }
            filtered = if (lp == null) raw else filtered + lp * (raw - filtered)
            out.add(start + i, filtered * envelope(i, held, attack, release) * gain)
            phase += increment
            if (phase >= 1) phase -= 1
        }
    }

    /** Smooths the jumps in saw and square waves, so high notes don't sound harsh. */
    internal fun polyBlep(phase: Double, increment: Double): Double = when {
        phase < increment -> {
            val x = phase / increment
            x + x - x * x - 1
        }
        phase > 1 - increment -> {
            val x = (phase - 1) / increment
            x * x + x + x + 1
        }
        else -> 0.0
    }

    internal fun envelope(index: Int, held: Int, attack: Double, release: Double): Double {
        val attackSamples = max(1.0, attack * SAMPLE_RATE)
        val rise = min(1.0, index / attackSamples)
        if (index < held) return rise
        val t = (index - held).toDouble() / SAMPLE_RATE
        return rise * exp(-t * 5 / max(release, 0.001))
    }
}

internal enum class MusicRow(val label: String, val colour: Long) {
    DRUMS("Drums", 0xFF3DDC84),
    BASS("Bass", 0xFFE040FB),
    PERC("Perc", 0xFF536DFE),
    CHORDS("Chords", 0xFFFF5252),
    LEADS("Leads", 0xFFFFEA00)
}

/** The 20 pad slots, in rows of four. Each pack gives them their own sounds and names (see [MusicPack.padLabels]). */
internal enum class MusicPad(val row: MusicRow) {
    DRUMS_FOUR(MusicRow.DRUMS),
    DRUMS_SYNC(MusicRow.DRUMS),
    DRUMS_BREAK(MusicRow.DRUMS),
    DRUMS_HEAVY(MusicRow.DRUMS),
    BASS_HELD(MusicRow.BASS),
    BASS_HITS(MusicRow.BASS),
    BASS_OFFBEAT(MusicRow.BASS),
    BASS_CALL(MusicRow.BASS),
    PERC_OPEN(MusicRow.PERC),
    PERC_SIXTEENTHS(MusicRow.PERC),
    PERC_ROLLS(MusicRow.PERC),
    PERC_CONGA(MusicRow.PERC),
    CHORD_STABS(MusicRow.CHORDS),
    CHORD_PAD(MusicRow.CHORDS),
    CHORD_SKANK(MusicRow.CHORDS),
    CHORD_ARP(MusicRow.CHORDS),
    LEAD_RIFF(MusicRow.LEADS),
    LEAD_BOUNCE(MusicRow.LEADS),
    LEAD_ANSWER(MusicRow.LEADS),
    LEAD_BELLS(MusicRow.LEADS)
}
