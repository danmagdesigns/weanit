package com.example.weanit

import com.example.weanit.MusicSynth.Companion.STEPS
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

// Trap and Hip Hop packs, and the sounds they need: 808s, plucked strings, flute, vinyl, scratches.

private val SR = MusicSynth.SAMPLE_RATE.toDouble()

private fun MusicSynth.at(step: Double): Int {
    val whole = floor(step).toInt()
    return stepStart(whole) + ((step - whole) * stepSamples).roundToInt()
}

private fun MusicSynth.len(steps: Double): Int = (steps * stepSamples).roundToInt()

private fun dirt(value: Double, amount: Double) = if (amount <= 0) value else tanh(value * amount) / tanh(amount)

/**
 * An 808: a sine bass with a punchy pitch drop at the start, an optional glide from the previous note,
 * and [grit] for a dirty, distorted edge that carries on small speakers.
 */
private fun MusicSynth.eightOhEight(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double,
                                    glideFrom: Int? = null, grit: Double = 1.5, decay: Double = 0.8) {
    val start = at(step)
    val held = len(lengthSteps)
    val total = held + (0.06 * SR).toInt()
    val target = hz(midi)
    val from = glideFrom?.let { hz(it) }
    var phase = 0.0
    for (i in 0 until total) {
        val t = i / SR
        val glide = if (from == null) target else target + (from - target) * exp(-t * 14)
        val frequency = glide * (1 + 1.2 * exp(-t * 45))
        phase += 2 * PI * frequency / SR
        val body = sin(phase) + 0.15 * sin(2 * phase)
        val click = if (i < 40) (1 - i / 40.0) * 0.3 else 0.0
        val envelope = min(1.0, i / 30.0) * exp(-t * decay) * (if (i > held) exp(-(i - held) / SR * 60) else 1.0)
        out.add(start + i, dirt(body * 1.2 + click, grit) * envelope * gain)
    }
}

/** A plucked string (the Karplus-Strong method): a burst of noise fed round a short tuned delay. */
private fun MusicSynth.pluckString(out: FloatArray, step: Double, midi: Int, gain: Double, seconds: Double = 1.2, brightness: Double = 0.5) {
    val start = at(step)
    val period = max(2, (SR / hz(midi)).roundToInt())
    val buffer = DoubleArray(period)
    val random = Random(midi * 31 + step.toInt())
    for (i in buffer.indices) buffer[i] = random.nextDouble() * 2 - 1
    var index = 0
    for (i in 0 until (seconds * SR).toInt()) {
        val current = buffer[index]
        val next = buffer[(index + 1) % period]
        // Averaging neighbours softens the string as it rings; brightness keeps more of the top end.
        val filtered = (current * (0.5 + brightness * 0.5) + next * (0.5 - brightness * 0.5)) * 0.996
        buffer[index] = filtered
        index = (index + 1) % period
        out.add(start + i, current * gain * min(1.0, (seconds * SR - i) / 800))
    }
}

/** A breathy flute: a soft sine with a touch of air and a vibrato that grows as the note is held. */
private fun MusicSynth.flute(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double, random: Random) {
    val start = at(step)
    val held = len(lengthSteps)
    val total = held + (0.12 * SR).toInt()
    val frequency = hz(midi)
    val breath = Svf()
    var phase = 0.0
    for (i in 0 until total) {
        val t = i / SR
        val vibrato = 1 + 0.006 * min(1.0, t * 3) * sin(2 * PI * 5.2 * t)
        phase += frequency * vibrato / SR
        val tone = sin(2 * PI * phase) + 0.12 * sin(4 * PI * phase)
        val air = breath.process(random.nextDouble() * 2 - 1, frequency * 2, 0.6, FilterMode.BAND) * 0.25
        out.add(start + i, (tone + air) * envelope(i, held, 0.05, 0.12) * gain)
    }
}

/** A sung "ah" or "oh": a buzzy saw shaped by two vowel filters. */
private fun MusicSynth.voxNote(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double, ah: Boolean = true) {
    val start = at(step)
    val held = len(lengthSteps)
    val total = held + (0.08 * SR).toInt()
    val frequency = hz(midi)
    val first = Svf()
    val second = Svf()
    var phase = 0.0
    for (i in 0 until total) {
        val t = i / SR
        phase += frequency * (1 + 0.004 * sin(2 * PI * 5.5 * t)) / SR
        val saw = 2 * (phase % 1.0) - 1
        val vowel = first.process(saw, if (ah) 800.0 else 480.0, 0.25, FilterMode.BAND) +
            0.7 * second.process(saw, if (ah) 1250.0 else 850.0, 0.25, FilterMode.BAND)
        out.add(start + i, vowel * envelope(i, held, 0.02, 0.08) * gain)
    }
}

/** Soft brass: detuned saws that brighten as each note swells in. */
private fun MusicSynth.brass(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double) {
    voice(out, at(step), len(lengthSteps), gain, { hz(midi) }, MusicSynth.Wave.SAW, doubleArrayOf(0.997, 1.0, 1.003),
        cutoff = { t -> 500 + 2500 * min(1.0, t * 12) * exp(-t * 2) }, damping = 1.0, attack = 0.03, release = 0.1)
}

/** Vibraphone: a mellow sine bar with a shimmering tremolo. */
private fun MusicSynth.vibes(out: FloatArray, step: Double, midi: Int, gain: Double) {
    val start = at(step)
    val frequency = hz(midi)
    for (i in 0 until (1.4 * SR).toInt()) {
        val t = i / SR
        val tone = sin(2 * PI * frequency * t) + 0.25 * sin(2 * PI * frequency * 4 * t) * exp(-t * 8)
        out.add(start + i, tone * exp(-t * 2.4) * (1 + 0.35 * sin(2 * PI * 5.5 * t)) * gain)
    }
}

/** A record scratch: a tone and noise pushed back and forth, faster then slower, like a hand on vinyl. */
private fun MusicSynth.scratch(out: FloatArray, step: Double, lengthSteps: Double, gain: Double, random: Random, strokes: Double = 2.0) {
    val start = at(step)
    val length = len(lengthSteps)
    val filter = Svf()
    var phase = 0.0
    for (i in 0 until length) {
        val progress = i.toDouble() / length
        val motion = sin(PI * strokes * progress)
        val speed = abs(motion)
        phase += (120 + 900 * speed) / SR
        val voice = (2 * (phase % 1.0) - 1) * 0.6 + filter.process(random.nextDouble() * 2 - 1, 400 + 2500 * speed, 0.5, FilterMode.BAND)
        out.add(start + i, voice * speed.pow(0.7) * gain)
    }
}

/** Vinyl: soft hiss with random dust crackles. Seeded, so it loops the same way every time. */
private fun MusicSynth.vinyl(out: FloatArray, random: Random) {
    val hiss = Svf()
    for (i in out.indices) {
        var sample = hiss.process(random.nextDouble() * 2 - 1, 3500.0, 0.8) * 0.06
        if (random.nextDouble() < 0.0006) sample += (random.nextDouble() * 2 - 1) * 0.9
        out[i] += sample.toFloat()
    }
    // A low, slow warble underneath, like an old record.
    for (i in out.indices) out[i] += (sin(2 * PI * 50 * i / SR) * 0.015).toFloat()
}

private fun MusicSynth.snap(out: FloatArray, step: Double, random: Random, gain: Double) {
    noiseHit(out, at(step), 0.05, 70.0, 1800.0, 4500.0, 0.9 * gain, random)
}

private fun MusicSynth.tambourine(out: FloatArray, step: Double, random: Random, gain: Double) {
    val start = at(step)
    for (jingle in 0 until 3) noiseHit(out, start + jingle * 180, 0.12, 30.0, 7500.0, 13000.0, gain * (1 - jingle * 0.25), random)
}

private fun MusicSynth.kickAt(out: FloatArray, step: Double, gain: Double, punch: Double = 160.0, decay: Double = 8.0, grit: Double = 0.0) {
    val start = at(step)
    var phase = 0.0
    for (i in 0 until (0.4 * SR).toInt()) {
        val t = i / SR
        phase += 2 * PI * (48 + (punch - 48) * exp(-t * 30)) / SR
        val click = if (i < 45) (1 - i / 45.0) * 0.45 else 0.0
        out.add(start + i, dirt(sin(phase) * exp(-t * decay) + click, grit) * gain)
    }
}

private fun MusicSynth.snareAt(out: FloatArray, step: Double, random: Random, gain: Double, tone: Double = 200.0, tail: Double = 20.0, lowPass: Double = 9000.0) {
    val start = at(step)
    noiseHit(out, start, 0.3, tail, 1400.0, lowPass, 0.9 * gain, random)
    for (i in 0 until (0.12 * SR).toInt()) {
        val t = i / SR
        out.add(start + i, sin(2 * PI * tone * t) * exp(-t * 30) * 0.6 * gain)
    }
}

private fun MusicSynth.clapAt(out: FloatArray, step: Double, random: Random, gain: Double) {
    val start = at(step)
    for (burst in 0 until 3) noiseHit(out, start + burst * 260, 0.02, 120.0, 1000.0, 6000.0, 0.6 * gain, random)
    noiseHit(out, start + 780, 0.25, 18.0, 1000.0, 6000.0, 0.9 * gain, random)
}

private fun MusicSynth.hat(out: FloatArray, step: Double, random: Random, gain: Double, open: Boolean = false, lowPass: Double = 14000.0) {
    noiseHit(out, at(step), if (open) 0.3 else 0.045, if (open) 11.0 else 95.0, 7000.0, lowPass, gain, random)
}

private fun bar(step: Int) = (step / 16) % 4

// ---------------------------------------------------------------------------------------------
// Trap: 140 BPM (half-time feel), C minor, sliding 808s and rolling hi-hats.
// ---------------------------------------------------------------------------------------------

/** Minor: C minor, A flat, F minor, G. Major: C, G, A minor, F. */
private val TRAP_ROOTS = intArrayOf(36, 32, 41, 31)
private val TRAP_CHORDS = arrayOf(intArrayOf(60, 63, 67), intArrayOf(56, 60, 63), intArrayOf(53, 56, 60), intArrayOf(55, 59, 62))
private val TRAP_ROOTS_MAJOR = intArrayOf(36, 31, 33, 41)
private val TRAP_CHORDS_MAJOR = arrayOf(intArrayOf(60, 64, 67), intArrayOf(55, 59, 62), intArrayOf(57, 60, 64), intArrayOf(53, 57, 60))

internal fun MusicSynth.renderTrap(slot: Int, out: FloatArray, random: Random) {
    val roots = if (major) TRAP_ROOTS_MAJOR else TRAP_ROOTS
    val chords = if (major) TRAP_CHORDS_MAJOR else TRAP_CHORDS
    when (slot) {
        0 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            val kicks = if (bar(step) % 2 == 0) intArrayOf(0, 10) else intArrayOf(0, 7, 10)
            if (inBar in kicks) kickAt(out, step.toDouble(), 1.0, decay = 7.0, grit = 1.2)
            if (inBar == 8) { clapAt(out, step.toDouble(), random, 0.9); snareAt(out, step.toDouble(), random, 0.6, 210.0, 25.0) }
            if (step % 2 == 0) hat(out, step.toDouble(), random, 0.3)
        }
        1 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || inBar == 3 || inBar == 11) kickAt(out, step.toDouble(), 1.0, punch = 190.0, decay = 6.0, grit = 3.0)
            if (inBar == 8) { clapAt(out, step.toDouble(), random, 1.0); snareAt(out, step.toDouble(), random, 0.8, 180.0, 14.0) }
            if (inBar == 14) hat(out, step.toDouble(), random, 0.4, open = true)
            if (step % 2 == 0 && inBar != 14) hat(out, step.toDouble(), random, 0.25)
        }
        2 -> for (step in 0 until STEPS) {
            // UK drill: the snare moves to the "and" of beat four every other bar, and the kicks slide around it.
            val inBar = step % 16
            val second = bar(step) % 2 == 1
            if (inBar == 0 || inBar == 6 || (second && inBar == 11)) kickAt(out, step.toDouble(), 0.9, decay = 8.0, grit = 1.0)
            if (inBar == 8 || (second && inBar == 14) || (!second && inBar == 13)) snareAt(out, step.toDouble(), random, if (inBar == 8) 1.0 else 0.8, 230.0, 22.0)
            val tripletBeat = (step / 4) % 2 == 1
            if (tripletBeat && step % 4 == 0) for (third in 0 until 3) hat(out, step + third * 4.0 / 3, random, 0.25)
            else if (!tripletBeat && step % 2 == 0) hat(out, step.toDouble(), random, 0.28)
        }
        3 -> {
            val spacing = doubleArrayOf(4.0, 2.0, 1.0, 0.5)
            for (barIndex in 0 until 4) {
                var step = barIndex * 16.0
                while (step < barIndex * 16 + 16) {
                    val progress = step / 64
                    snareAt(out, step, random, 0.35 + progress * 0.65, 200 + progress * 150, 30.0)
                    step += spacing[barIndex]
                }
            }
            for (step in 0 until STEPS step 4) hat(out, step.toDouble(), random, 0.2)
        }
        4 -> for (barIndex in 0 until 4) {
            // Long 808 notes that slide into each other.
            val previous = roots[(barIndex + 3) % 4]
            eightOhEight(out, barIndex * 16.0, 9.0, roots[barIndex], 0.95, glideFrom = previous, grit = 1.6)
            eightOhEight(out, barIndex * 16 + 10.0, 5.5, roots[barIndex] + if (barIndex % 2 == 0) 12 else 7, 0.85,
                glideFrom = roots[barIndex], grit = 1.6)
        }
        5 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 3.0, 7.0, 10.0)) {
            eightOhEight(out, barIndex * 16 + offset, 2.5, roots[barIndex], 0.9, grit = 4.0, decay = 2.0)
        }
        6 -> for (barIndex in 0 until 4) {
            val root = roots[barIndex]
            val pattern = doubleArrayOf(0.0, 3.0, 6.0, 8.0, 11.0, 14.0)
            val notes = intArrayOf(root, root + 12, root, root + 12, root + 7, root)
            pattern.forEachIndexed { index, offset ->
                eightOhEight(out, barIndex * 16 + offset, 2.0, notes[index], 0.85,
                    glideFrom = if (index > 0) notes[index - 1] else null, grit = 2.0, decay = 2.5)
            }
        }
        7 -> for (barIndex in 0 until 4 step 2) {
            eightOhEight(out, barIndex * 16.0, 30.0, roots[barIndex], 1.0, grit = 2.5, decay = 0.25)
        }
        8 -> {
            // Rolling hats: 8ths, broken up with 16th-note runs, 32nd-note rolls and triplet flutters.
            val rolls = listOf(intArrayOf(6, 14), intArrayOf(12), intArrayOf(6, 10, 14), intArrayOf(11, 12, 13, 14, 15))
            for (step in 0 until STEPS) {
                val inBar = step % 16
                when {
                    inBar in rolls[bar(step)] && bar(step) == 3 -> for (part in 0 until 2) hat(out, step + part * 0.5, random, 0.2 + (inBar - 11) * 0.05)
                    inBar in rolls[bar(step)] -> for (third in 0 until 3) hat(out, step + third * 2.0 / 3, random, 0.22)
                    step % 2 == 0 -> hat(out, step.toDouble(), random, if (step % 4 == 0) 0.38 else 0.3)
                }
            }
        }
        9 -> {
            var step = 0.0
            while (step < STEPS) {
                hat(out, step, random, if (step % 4 < 0.01) 0.42 else 0.25)
                step += 4.0 / 3
            }
        }
        10 -> for (step in 2 until STEPS step 4) hat(out, step.toDouble(), random, 0.45, open = true, lowPass = 11000.0)
        11 -> for (step in 0 until STEPS) {
            when (step % 16) {
                4, 12 -> snap(out, step.toDouble(), random, 0.8)
                7, 15 -> rim(out, step, 0.55f)
                10 -> snap(out, step + 0.5, random, 0.5)
            }
        }
        12 -> for (barIndex in 0 until 4) for (midi in chords[barIndex]) {
            voxNote(out, barIndex * 16.0, 16.0, midi, 0.35, ah = barIndex % 2 == 0)
        }
        13 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 6.0)) {
            for (midi in chords[barIndex]) blipBell(out, barIndex * 16 + offset, midi + 12, 0.25)
        }
        14 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 3.0, 8.0)) {
            for (midi in chords[barIndex]) pianoNote(out, barIndex * 16 + offset, midi, 0.25, dark = true)
        }
        15 -> for (step in 0 until STEPS) {
            val chord = chords[bar(step)]
            val midi = chord[intArrayOf(0, 2, 1, 2)[step % 4]] + 12
            pluckString(out, step.toDouble(), midi, 0.35, 0.6, 0.3)
        }
        16 -> k(intArrayOf(72, -1, 75, 74, 72, -1, 70, 67, 68, -1, 67, 65, 67, -1, -1, -1)).forEachIndexed { index, midi ->
            if (midi >= 0) flute(out, index * 4.0, 3.2, midi, 0.5, random)
        }
        17 -> k(intArrayOf(84, 79, 82, 79, 80, 79, 75, 79)).forEachIndexed { index, midi ->
            blipBell(out, index * 8.0, midi, 0.45)
            blipBell(out, index * 8.0 + 3, midi - 5, 0.25)
        }
        18 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 3.0, 6.0)) {
            for (midi in chords[barIndex]) brass(out, barIndex * 16 + offset, 2.2, midi, 0.22)
        }
        19 -> {
            val chops = k(intArrayOf(72, 72, 75, 70))
            for (barIndex in 0 until 4) for ((index, offset) in doubleArrayOf(0.0, 2.0, 3.0, 6.0, 10.0).withIndex()) {
                voxNote(out, barIndex * 16 + offset, 1.0, chops[(barIndex + index) % 4], 0.5, ah = index % 2 == 0)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Hip hop: 90 BPM, D minor, swung drums, jazzy keys and dusty texture.
// ---------------------------------------------------------------------------------------------

/** Minor: D minor 7, G minor 7, B flat major 7, A7. Major: D major 7, B minor 7, E minor 7, A7. */
private val HIPHOP_ROOTS = intArrayOf(38, 43, 34, 33)
private val HIPHOP_CHORDS = arrayOf(intArrayOf(50, 53, 57, 60), intArrayOf(55, 58, 62, 65), intArrayOf(50, 53, 57, 58), intArrayOf(49, 52, 55, 57))
private val HIPHOP_ROOTS_MAJOR = intArrayOf(38, 35, 40, 33)
private val HIPHOP_CHORDS_MAJOR = arrayOf(intArrayOf(50, 54, 57, 61), intArrayOf(50, 54, 57, 59), intArrayOf(50, 52, 55, 59), intArrayOf(49, 52, 55, 57))

/** The laid-back push on off-beat eighths that makes hip hop drums nod. */
private const val EIGHTH_SWING = 0.35

internal fun MusicSynth.renderHipHop(slot: Int, out: FloatArray, random: Random) {
    val roots = if (major) HIPHOP_ROOTS_MAJOR else HIPHOP_ROOTS
    val chords = if (major) HIPHOP_CHORDS_MAJOR else HIPHOP_CHORDS
    fun swung(step: Int) = step + if (step % 4 == 2) EIGHTH_SWING else 0.0
    when (slot) {
        0 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || inBar == 7 || inBar == 10) kickAt(out, swung(step), if (inBar == 7) 0.7 else 1.0, punch = 140.0, decay = 9.0, grit = 1.3)
            if (inBar == 4 || inBar == 12) snareAt(out, step.toDouble(), random, 1.0, 190.0, 16.0, 7000.0)
            if (step % 2 == 0) hat(out, swung(step), random, if (step % 4 == 0) 0.35 else 0.22, lowPass = 10000.0)
        }
        1 -> {
            for (step in 0 until STEPS) {
                val inBar = step % 16
                if (inBar == 0 || inBar == 10 || (inBar == 11 && bar(step) % 2 == 1)) kickAt(out, swung(step), 0.8, punch = 110.0, decay = 10.0)
                if (inBar == 4 || inBar == 12) rim(out, step, 0.9f)
                if (step % 2 == 0) hat(out, swung(step), random, 0.18, lowPass = 6000.0)
            }
            vinyl(out, random)
        }
        2 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || inBar == 3 || inBar == 8 || inBar == 11) kickAt(out, swung(step), 1.0, punch = 150.0, decay = 8.0, grit = 1.0)
            if (inBar == 4 || inBar == 12) { snareAt(out, step.toDouble(), random, 0.9, 200.0, 18.0, 8000.0); clapAt(out, step.toDouble(), random, 0.4) }
            if (inBar == 7 || inBar == 15) snareAt(out, step.toDouble(), random, 0.2, 230.0, 35.0, 6000.0)
            if (step % 2 == 0) hat(out, swung(step), random, 0.25, lowPass = 9000.0)
        }
        3 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar in intArrayOf(0, 2, 7, 10)) kickAt(out, swung(step), 0.9, punch = 150.0, decay = 9.0, grit = 0.8)
            if (inBar == 4 || inBar == 12) snareAt(out, step.toDouble(), random, 1.0, 210.0, 15.0, 9000.0)
            if (inBar == 9 || (bar(step) == 3 && inBar == 14)) snareAt(out, step.toDouble(), random, 0.45, 220.0, 25.0, 8000.0)
            hat(out, swung(step), random, if (step % 2 == 0) 0.3 else 0.14, open = inBar == 14, lowPass = 11000.0)
        }
        4 -> for (barIndex in 0 until 4) {
            // A walking upright bass: root, up through the chord, and a step leading into the next bar.
            val root = roots[barIndex]
            val next = roots[(barIndex + 1) % 4]
            val walk = intArrayOf(root, root + 7, root + 12, if (next > root) next - 1 else next + 1)
            walk.forEachIndexed { index, midi -> pluckString(out, barIndex * 16 + index * 4.0, midi, 0.8, 0.9, 0.15) }
        }
        5 -> for (barIndex in 0 until 4) {
            note808(out, barIndex * 16.0, 10.0, roots[barIndex] - 12)
            note808(out, barIndex * 16 + 10.0, 5.0, roots[barIndex] - 12)
        }
        6 -> for (barIndex in 0 until 4) {
            val root = roots[barIndex]
            val notes = intArrayOf(root, root, root + 12, root + 10, root + 12, root + 7)
            val offsets = doubleArrayOf(0.0, 3.0, 4.0, 7.0, 8.0, 11.0)
            notes.forEachIndexed { index, midi ->
                voice(out, at(barIndex * 16 + offsets[index] + if (offsets[index] % 4 == 2.0) EIGHTH_SWING else 0.0), len(1.2), 0.7, { hz(k(midi)) },
                    MusicSynth.Wave.SQUARE, cutoff = { t -> 300 + 1800 * exp(-t * 20) }, damping = 0.8, sub = 0.4, release = 0.05)
            }
        }
        7 -> for (barIndex in 0 until 4) eightOhEight(out, barIndex * 16.0, 12.0, roots[barIndex], 1.0, grit = 1.4, decay = 0.6)
        8 -> for (step in 0 until STEPS) {
            hat(out, swung(step), random, when { step % 4 == 0 -> 0.32; step % 2 == 0 -> 0.42; else -> 0.12 }, lowPass = 9500.0)
            if (step % 16 == 14) hat(out, swung(step), random, 0.3, open = true, lowPass = 9000.0)
        }
        9 -> for (step in 0 until STEPS) shaker(out, step, random, if (step % 4 == 2) 0.5f else if (step % 2 == 0) 0.3f else 0.18f)
        10 -> vinyl(out, random)
        11 -> for (step in 0 until STEPS) {
            if (step % 16 == 4 || step % 16 == 12) tambourine(out, step.toDouble(), random, 0.7)
            if (step % 4 == 2) tambourine(out, swung(step), random, 0.3)
        }
        12 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 6.0 + EIGHTH_SWING, 10.0 + EIGHTH_SWING)) {
            for (midi in chords[barIndex]) rhodes(out, barIndex * 16 + offset, if (offset == 0.0) 5.0 else 3.0, midi + 12, 0.2)
        }
        13 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 3.0 + EIGHTH_SWING, 8.0)) {
            for (midi in chords[barIndex]) pianoNote(out, barIndex * 16 + offset, midi + 12, 0.22, dark = true)
        }
        14 -> for (barIndex in 0 until 4) for (midi in chords[barIndex].map { it + 12 }) {
            voice(out, stepStart(barIndex * 16), len(16.0), 0.13, { t -> hz(midi) * (1 + 0.004 * sin(2 * PI * 5 * t)) },
                MusicSynth.Wave.SAW, doubleArrayOf(0.995, 1.0, 1.005), cutoff = { 2200.0 }, attack = 0.4, release = 0.5)
        }
        15 -> for (step in 0 until STEPS step 2) {
            val chord = chords[bar(step)]
            pluckString(out, swung(step), chord[(step / 2) % chord.size] + 12, 0.4, 1.0, 0.25)
        }
        16 -> k(intArrayOf(74, 77, 79, 77, 74, -1, 72, 74, 69, -1, 72, 74, 77, 74, -1, -1)).forEachIndexed { index, midi ->
            if (midi >= 0) flute(out, index * 4.0 + if (index % 2 == 1) EIGHTH_SWING else 0.0, 2.6, midi, 0.45, random)
        }
        17 -> k(intArrayOf(81, 77, 74, 77, 79, 76, 72, 76)).forEachIndexed { index, midi ->
            vibes(out, index * 8.0, midi, 0.45)
            vibes(out, index * 8.0 + 3 + EIGHTH_SWING, midi - 5, 0.25)
        }
        18 -> for (barIndex in 0 until 4) {
            scratch(out, barIndex * 16 + 6.0, 2.0, 0.6, random, 2.0)
            if (barIndex % 2 == 1) scratch(out, barIndex * 16 + 13.0, 3.0, 0.6, random, 4.0)
        }
        19 -> k(intArrayOf(74, 72, 70, 69)).forEachIndexed { index, midi ->
            voxNote(out, index * 16.0, 12.0, midi, 0.45, ah = false)
        }
    }
}

/** A deep, clean sub note for hip hop: a sine with a gentle start and fade. */
private fun MusicSynth.note808(out: FloatArray, step: Double, lengthSteps: Double, midi: Int) {
    voice(out, at(step), len(lengthSteps), 0.95, { hz(midi + 12) }, MusicSynth.Wave.SINE, driveAmount = 1.3, attack = 0.01, release = 0.1)
}

/** Electric piano for the jazz keys: soft tone, bell attack, gentle wobble. */
private fun MusicSynth.rhodes(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double) {
    val frequency = hz(midi)
    val start = at(step)
    val held = len(lengthSteps)
    for (i in 0 until held + (0.4 * SR).toInt()) {
        val t = i / SR
        val tone = sin(2 * PI * frequency * t) + 0.3 * sin(2 * PI * frequency * 2 * t) * exp(-t * 5) +
            0.15 * sin(2 * PI * frequency * 7.1 * t) * exp(-t * 35)
        out.add(start + i, tone * (1 + 0.1 * sin(2 * PI * 4.8 * t)) * envelope(i, held, 0.004, 0.4) * exp(-t * 0.9) * gain)
    }
}

/** A piano note; [dark] rolls off the top for a dusty, late-night sound. */
private fun MusicSynth.pianoNote(out: FloatArray, step: Double, midi: Int, gain: Double, dark: Boolean = false) {
    val frequency = hz(midi)
    val start = at(step)
    val tone = Svf()
    for (i in 0 until (1.6 * SR).toInt()) {
        val t = i / SR
        var sample = 0.0
        for (h in 1..6) sample += sin(2 * PI * frequency * h * 1.0005.pow(h) * t) * exp(-t * (1.8 + h * 1.6)) / h
        if (dark) sample = tone.process(sample, 1800.0, 1.2)
        out.add(start + i, sample * min(1.0, i / 60.0) * gain)
    }
}

/** A glassy bell: a sine plus a bright, quickly fading overtone. */
private fun MusicSynth.blipBell(out: FloatArray, step: Double, midi: Int, gain: Double) {
    val frequency = hz(midi)
    val start = at(step)
    for (i in 0 until (1.2 * SR).toInt()) {
        val t = i / SR
        out.add(start + i, (sin(2 * PI * frequency * t) + 0.4 * sin(2 * PI * frequency * 2.76 * t) * exp(-t * 6)) * exp(-t * 3) * gain)
    }
}
