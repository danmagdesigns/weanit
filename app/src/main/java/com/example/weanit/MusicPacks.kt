package com.example.weanit

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh
import kotlin.random.Random
import com.example.weanit.MusicSynth.Companion.STEPS

/**
 * Genre packs for Music Maker. Each pack fills the same 20 pads (Drums, Bass, Perc, Chords, Leads)
 * with sounds made in code for that genre, at its usual tempo.
 */
internal enum class MusicPack(
    val label: String,
    val bpm: Int,
    /** The pack's home key, as a note number from 0 (C) to 11 (B). */
    val keyRoot: Int,
    /** Whether the pack sounds best in a major key by default. Every pack can play in either. */
    val defaultMajor: Boolean,
    val padLabels: List<String>,
    /** The swing the pack starts with, as a percentage. */
    val defaultSwing: Int = 0
) {
    HOUSE("House", 133, 9, false, listOf(
        "Four to Floor", "Skippy Kick", "Garage Break", "Heavy Thump",
        "Long Sub", "Sub Punches", "Offbeat Bass", "Octave Call",
        "Open Hats", "16th Shaker", "Hat Rolls", "Conga Groove",
        "Offbeat Stabs", "Warm Pad", "Skank Chords", "Chord Arp",
        "Saw Melody", "Offbeat Pluck", "Call & Reply", "Glass Bells"
    )),
    DUBSTEP("Dubstep", 140, 5, false, listOf(
        "Halftime Beat", "Stomper", "Ghost Snares", "Snare Build",
        "Quarter Wobble", "Talking Wob", "Yoi Growl", "Laser Sub",
        "8th Hats", "Triplet Hats", "Big Clap Verb", "Metal Hits",
        "Dark Pad", "Gritty Stabs", "Ghost Choir", "Dark Arp",
        "Screech", "Siren Rise", "Dark Bells", "Hoover Lead"
    )),
    DNB("Drum n Bass", 174, 2, false, listOf(
        "Two Step", "Amen Break", "Roller Beat", "Jungle Fills",
        "Reese Bass", "Rolling Sub", "Neuro Stabs", "Reese Wobble",
        "Wood Clicks", "16th Shaker", "Bongo Tops", "Reverse Swell",
        "Liquid Pad", "Rhodes Keys", "Rave Stabs", "Square Arp",
        "Liquid Melody", "Vocal Ahh", "Pluck Riff", "Siren Rise"
    )),
    DANCE("Dance", 128, 6, true, listOf(
        "Big Room Kick", "Disco Groove", "Rolling Hats", "Drop Build",
        "Trance Bass", "Gallop Bass", "Sub Boom", "Octave Bass",
        "Open Hats", "Clap Fills", "Shaker", "Ride & Crash",
        "Supersaw Pump", "Piano Stabs", "Pluck Chords", "Pumping Pad",
        "Anthem Lead", "Pluck Arp", "Drop Lead", "Big Riser"
    )),
    TECHNO("Techno", 130, 9, false, listOf(
        "Rumble Kick", "Four Floor", "Broken Kick", "Tribal Toms",
        "Acid Squelch", "Acid Sweep", "Rolling Bass", "Dark Pulse",
        "Offbeat Hats", "16th Hats", "Ride Cymbal", "Clank Echo",
        "Dub Stab", "Dark Drone", "Offbeat Stab", "Stab Sequence",
        "Hypnotic Loop", "Acid Lead", "Sci-fi Blips", "Noise Sweep"
    )),
    TRAP("Trap", 140, 0, false, listOf(
        "Trap Bounce", "Dirty Knock", "Drill Groove", "Snare Rush",
        "808 Slide", "Dirty 808", "808 Bounce", "Long 808",
        "Rolling Hats", "Triplet Hats", "Open Hat Bop", "Snaps & Rims",
        "Dark Choir", "Bell Chords", "Night Piano", "Pluck Arp",
        "Dark Flute", "Bell Melody", "Synth Brass", "Vocal Chop"
    )),
    HIPHOP("Hip Hop", 90, 2, false, listOf(
        "Boom Bap", "Lofi Dusty", "Head Nod", "Old School",
        "Upright Bass", "Deep Sub", "Funky Bass", "808 Boom",
        "Swing Hats", "Shaker Groove", "Vinyl Crackle", "Tambourine",
        "Jazz Keys", "Dusty Piano", "Soul Strings", "Lofi Guitar",
        "Flute Line", "Vibraphone", "Scratch FX", "Vocal Hum"
    ), defaultSwing = 20);

    fun label(pad: MusicPad): String = padLabels[pad.ordinal]
}

// ---------------------------------------------------------------------------------------------
// Building blocks shared by the packs.
// ---------------------------------------------------------------------------------------------

/** A resonant state-variable filter (low-pass, band-pass or high-pass). Stable at any setting. */
internal class Svf {
    private var ic1 = 0.0
    private var ic2 = 0.0

    /** [k] is damping: 1.4 is smooth, near 0.1 rings. */
    fun process(input: Double, cutoff: Double, k: Double, mode: FilterMode = FilterMode.LOW): Double {
        val g = tan(PI * cutoff.coerceIn(20.0, 18_000.0) / MusicSynth.SAMPLE_RATE)
        val a1 = 1 / (1 + g * (g + k))
        val a2 = g * a1
        val a3 = g * a2
        val v3 = input - ic2
        val v1 = a1 * ic1 + a2 * v3
        val v2 = ic2 + a2 * ic1 + a3 * v3
        ic1 = 2 * v1 - ic1
        ic2 = 2 * v2 - ic2
        return when (mode) {
            FilterMode.LOW -> v2
            FilterMode.BAND -> v1
            FilterMode.HIGH -> input - k * v1 - v2
        }
    }
}

internal enum class FilterMode { LOW, BAND, HIGH }

private fun drive(value: Double, amount: Double): Double = if (amount <= 0) value else tanh(value * amount) / tanh(amount)

private fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
    return t * t * (3 - 2 * t)
}

/** One oscillator sample: saw, square or sine, with polyBLEP smoothing on the edges. */
private fun MusicSynth.osc(wave: MusicSynth.Wave, phase: Double, increment: Double): Double = when (wave) {
    MusicSynth.Wave.SINE -> sin(2 * PI * phase)
    MusicSynth.Wave.SAW -> 2 * phase - 1 - polyBlep(phase, increment)
    MusicSynth.Wave.SQUARE -> (if (phase < 0.5) 1.0 else -1.0) + polyBlep(phase, increment) - polyBlep((phase + 0.5) % 1.0, increment)
}

/**
 * A flexible synth note: several detuned oscillators, a pitch that can move over time, a filter whose
 * cutoff can move over time, drive for grit, and an optional sub an octave down.
 * [pitch] and [cutoff] take the time since the note began, in seconds.
 */
internal fun MusicSynth.voice(
    out: FloatArray, start: Int, heldSamples: Int, gain: Double,
    pitch: (Double) -> Double,
    wave: MusicSynth.Wave = MusicSynth.Wave.SAW,
    detune: DoubleArray = doubleArrayOf(1.0),
    cutoff: ((Double) -> Double)? = null,
    damping: Double = 1.2,
    mode: FilterMode = FilterMode.LOW,
    driveAmount: Double = 0.0,
    sub: Double = 0.0,
    attack: Double = 0.003,
    release: Double = 0.08
) {
    val total = heldSamples + (release * MusicSynth.SAMPLE_RATE).toInt()
    val phases = DoubleArray(detune.size) { (it * 0.381966) % 1.0 }
    var subPhase = 0.0
    val filter = Svf()
    val spread = 1.0 / kotlin.math.sqrt(detune.size.toDouble())
    for (i in 0 until total) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        val frequency = pitch(t)
        var sample = 0.0
        for (v in detune.indices) {
            val increment = frequency * detune[v] / MusicSynth.SAMPLE_RATE
            sample += osc(wave, phases[v], increment)
            phases[v] += increment
            if (phases[v] >= 1) phases[v] -= 1
        }
        sample *= spread
        if (cutoff != null) sample = filter.process(sample, cutoff(t), damping, mode)
        if (sub > 0) {
            sample += sin(2 * PI * subPhase) * sub
            subPhase += frequency / 2 / MusicSynth.SAMPLE_RATE
            if (subPhase >= 1) subPhase -= 1
        }
        sample = drive(sample, driveAmount)
        out.add(start + i, sample * envelope(i, heldSamples, attack, release) * gain)
    }
}

private fun MusicSynth.held(lengthSteps: Double): Int = (lengthSteps * stepSamples).roundToInt()

/** A note in the usual case: a fixed pitch, held for [lengthSteps] sixteenths. */
private fun MusicSynth.note(
    out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double,
    wave: MusicSynth.Wave = MusicSynth.Wave.SAW, detune: DoubleArray = doubleArrayOf(1.0),
    cutoff: ((Double) -> Double)? = null, damping: Double = 1.2, driveAmount: Double = 0.0, sub: Double = 0.0,
    attack: Double = 0.003, release: Double = 0.08, glideFrom: Int? = null
) {
    val target = hz(midi)
    val from = glideFrom?.let { hz(it) }
    val pitch: (Double) -> Double = if (from == null) { _ -> target } else { t -> target + (from - target) * exp(-t * 40) }
    voice(out, sampleAt(step), held(lengthSteps), gain, pitch, wave, detune, cutoff, damping, FilterMode.LOW,
        driveAmount, sub, attack, release)
}

/** The sample where a (possibly fractional) step begins, with swing applied to whole steps. */
private fun MusicSynth.sampleAt(step: Double): Int {
    val whole = floor(step).toInt()
    return stepStart(whole) + ((step - whole) * stepSamples).roundToInt()
}

private val SUPERSAW = doubleArrayOf(0.988, 0.993, 0.997, 1.0, 1.003, 1.007, 1.012)
private val REESE = doubleArrayOf(0.994, 1.0, 1.006)
private val DETUNE3 = doubleArrayOf(0.996, 1.0, 1.004)

/** Ducks the whole loop on every beat, like a kick drum pushing it out of the way: the classic dance pump. */
private fun MusicSynth.pump(out: FloatArray, depth: Double) {
    val beat = stepSamples * 4
    for (i in out.indices) {
        val position = (i % beat) / beat
        out[i] *= (1 - depth * (1 - smoothstep(0.0, 0.5, position))).toFloat()
    }
}

/** Adds decaying echoes of the whole loop (wrapping round), for dub-style stabs. */
private fun echoes(out: FloatArray, delaySamples: Int, feedback: Double, repeats: Int) {
    val dry = out.copyOf()
    var level = feedback
    for (repeat in 1..repeats) {
        val offset = delaySamples * repeat
        for (i in dry.indices) out[(i + offset) % out.size] += (dry[i] * level).toFloat()
        level *= feedback
    }
}

/** A kick drum with adjustable pitch drop, length and grit. */
private fun MusicSynth.bigKick(out: FloatArray, step: Double, gain: Double = 1.0, topHz: Double = 160.0, bottomHz: Double = 46.0,
                               drop: Double = 30.0, decay: Double = 8.0, length: Double = 0.4, grit: Double = 0.0) {
    val start = sampleAt(step)
    var phase = 0.0
    for (i in 0 until (length * MusicSynth.SAMPLE_RATE).toInt()) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        phase += 2 * PI * (bottomHz + (topHz - bottomHz) * exp(-t * drop)) / MusicSynth.SAMPLE_RATE
        val click = if (i < 50) (1 - i / 50.0) * 0.5 else 0.0
        out.add(start + i, drive(sin(phase) * exp(-t * decay) + click, grit) * gain)
    }
}

/** A punchy snare with a body tone and a noisy tail. [tail] makes it ring longer, like a big room. */
private fun MusicSynth.bigSnare(out: FloatArray, step: Double, random: Random, gain: Double = 1.0, pitchHz: Double = 200.0, tail: Double = 18.0) {
    val start = sampleAt(step)
    noiseHit(out, start, 0.35, tail, 1500.0, 9000.0, 0.9 * gain, random)
    for (i in 0 until (0.12 * MusicSynth.SAMPLE_RATE).toInt()) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        out.add(start + i, sin(2 * PI * pitchHz * (1 + 0.5 * exp(-t * 60)) * t) * exp(-t * 28) * 0.6 * gain)
    }
}

private fun MusicSynth.hatAt(out: FloatArray, step: Double, random: Random, gain: Double, open: Boolean = false) {
    noiseHit(out, sampleAt(step), if (open) 0.3 else 0.05, if (open) 12.0 else 85.0, 7000.0, 14000.0, gain, random)
}

/** A ride cymbal: bright noise plus a little metallic ping. */
private fun MusicSynth.ride(out: FloatArray, step: Double, random: Random, gain: Double) {
    val start = sampleAt(step)
    noiseHit(out, start, 0.4, 7.0, 5500.0, 13000.0, 0.35 * gain, random)
    for (i in 0 until (0.4 * MusicSynth.SAMPLE_RATE).toInt()) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        out.add(start + i, (sin(2 * PI * 3150 * t) + 0.6 * sin(2 * PI * 4870 * t)) * exp(-t * 9) * 0.12 * gain)
    }
}

/** A crash cymbal, for the start of a loop. */
private fun MusicSynth.crash(out: FloatArray, step: Double, random: Random, gain: Double = 0.6) {
    noiseHit(out, sampleAt(step), 1.6, 2.4, 4000.0, 15000.0, gain, random)
}

/** A sweep of filtered noise, rising in pitch and volume: the sound of a build-up. */
private fun MusicSynth.riser(out: FloatArray, fromStep: Int, lengthSteps: Int, random: Random, gain: Double = 0.6, fromHz: Double = 300.0, toHz: Double = 8000.0) {
    val start = stepStart(fromStep)
    val length = held(lengthSteps.toDouble())
    val filter = Svf()
    for (i in 0 until length) {
        val progress = i.toDouble() / length
        val cutoff = fromHz * (toHz / fromHz).pow(progress)
        val sample = filter.process(random.nextDouble() * 2 - 1, cutoff, 0.5, FilterMode.BAND)
        out.add(start + i, sample * progress.pow(1.5) * gain)
    }
}

/** A snare roll that speeds up bar by bar, getting louder and higher: the classic drop build-up. */
private fun MusicSynth.buildUp(out: FloatArray, random: Random) {
    val spacing = doubleArrayOf(4.0, 2.0, 1.0, 0.5)
    for (bar in 0 until 4) {
        var step = bar * 16.0
        while (step < bar * 16 + 16) {
            val progress = step / 64
            bigSnare(out, step, random, 0.35 + progress * 0.65, 190 + progress * 160, tail = 30.0)
            step += spacing[bar]
        }
    }
    riser(out, 0, 64, random, 0.35)
}

/** Wobble bass: a fat saw and square through a resonant filter, opened and closed by an LFO. [rates] are LFO periods in sixteenths, one per beat. */
private fun MusicSynth.wobble(out: FloatArray, roots: IntArray, rates: DoubleArray, gain: Double = 1.0, vowel: Boolean = false) {
    val filter = Svf()
    val formant = Svf()
    var phase = 0.0
    var squarePhase = 0.3
    var subPhase = 0.0
    var lfo = 0.0
    for (i in 0 until loopSamples) {
        val step = i / stepSamples
        val beat = (step / 4).toInt()
        val frequency = hz(roots[(step / 16).toInt() % roots.size])
        // Reset the LFO at the start of every beat, so the wobble always locks to the groove.
        if (i > 0 && floor(step / 4) != floor((i - 1) / stepSamples / 4)) lfo = 0.0
        lfo += 1.0 / (rates[beat % rates.size] * stepSamples)
        val shape = ((1 - cos(2 * PI * (lfo % 1.0))) / 2).pow(1.6)
        val increment = frequency / MusicSynth.SAMPLE_RATE
        var sample = osc(MusicSynth.Wave.SAW, phase, increment) + 0.7 * osc(MusicSynth.Wave.SQUARE, squarePhase, increment * 1.005)
        phase = (phase + increment) % 1.0
        squarePhase = (squarePhase + increment * 1.005) % 1.0
        sample = filter.process(sample, 90 + 3800 * shape, 0.35)
        if (vowel) sample = 0.6 * sample + 1.4 * formant.process(sample, 500 + 1100 * shape, 0.5, FilterMode.BAND)
        sample = drive(sample * 1.6, 2.5)
        sample += sin(2 * PI * subPhase) * 0.55
        subPhase = (subPhase + increment / 2) % 1.0
        out[i] += (sample * gain).toFloat()
    }
}

/** Growl bass: FM with a moving "vowel" filter and heavy drive, played as rhythmic hits. */
private fun MusicSynth.growl(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double, sweepUp: Boolean) {
    val start = sampleAt(step)
    val heldSamples = held(lengthSteps)
    val total = heldSamples + (0.05 * MusicSynth.SAMPLE_RATE).toInt()
    val frequency = hz(midi)
    val formant = Svf()
    val body = Svf()
    var carrier = 0.0
    var modulator = 0.0
    for (i in 0 until total) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        val progress = (i.toDouble() / heldSamples).coerceIn(0.0, 1.0)
        val index = 3.0 + 4.0 * sin(PI * progress)
        val mod = sin(2 * PI * modulator) * index
        var sample = sin(2 * PI * carrier + mod) + 0.5 * (2 * ((carrier * 2) % 1.0) - 1)
        carrier = (carrier + frequency / MusicSynth.SAMPLE_RATE) % 1.0
        modulator = (modulator + frequency * 2.001 / MusicSynth.SAMPLE_RATE) % 1.0
        val vowelHz = if (sweepUp) 350 + 1500 * progress else 1850 - 1500 * progress
        sample = 0.5 * body.process(sample, 1800.0, 0.9) + 1.3 * formant.process(sample, vowelHz, 0.35, FilterMode.BAND)
        sample = drive(sample * 2.0, 3.0) + sin(2 * PI * frequency / 2 * t) * 0.5
        out.add(start + i, sample * envelope(i, heldSamples, 0.004, 0.05) * gain)
    }
}

/** A short, bright "laser": a square wave diving down in pitch. */
private fun MusicSynth.laser(out: FloatArray, step: Double, midi: Int, gain: Double) {
    val base = hz(midi)
    voice(out, sampleAt(step), held(1.5), gain, { t -> base * (1 + 5 * exp(-t * 18)) }, MusicSynth.Wave.SQUARE,
        cutoff = { _ -> 4500.0 }, driveAmount = 1.5, release = 0.1)
}

/** Reese bass: detuned saws beating against each other, warm-filtered with slow movement. */
private fun MusicSynth.reese(out: FloatArray, roots: IntArray, gain: Double, lfoSteps: Double? = null) {
    val filter = Svf()
    val phases = doubleArrayOf(0.0, 0.33, 0.71)
    var subPhase = 0.0
    for (i in 0 until loopSamples) {
        val step = i / stepSamples
        val frequency = hz(roots[(step / 16).toInt() % roots.size])
        var sample = 0.0
        for (v in REESE.indices) {
            val increment = frequency * REESE[v] / MusicSynth.SAMPLE_RATE
            sample += osc(MusicSynth.Wave.SAW, phases[v], increment)
            phases[v] = (phases[v] + increment) % 1.0
        }
        val cutoff = if (lfoSteps == null) 500 + 450 * (1 - cos(2 * PI * step / 32)) / 2
            else 120 + 2600 * ((1 - cos(2 * PI * step / lfoSteps)) / 2).pow(1.5)
        sample = filter.process(sample / 1.7, cutoff, if (lfoSteps == null) 1.0 else 0.4)
        sample = drive(sample * 1.5, 1.8) + sin(2 * PI * subPhase) * 0.6
        subPhase = (subPhase + frequency / 2 / MusicSynth.SAMPLE_RATE) % 1.0
        out[i] += (sample * gain).toFloat()
    }
}

/** One step of an acid line: a note (or -1 for a rest), whether it's accented, and whether it slides into the next. */
private data class AcidStep(val note: Int, val accent: Boolean = false, val slide: Boolean = false)

private fun acid(pattern: String, notes: IntArray): List<AcidStep> = pattern.mapIndexed { index, c ->
    // "x" note, "X" accented note, "s" sliding note, "S" accented slide, "." rest.
    if (c == '.') AcidStep(-1) else AcidStep(notes[index % notes.size], c == 'X' || c == 'S', c == 's' || c == 'S')
}

/** A squelchy acid bass line, in the style of the classic silver box: saw, resonant filter, accents and slides. */
private fun MusicSynth.acidLine(out: FloatArray, steps: List<AcidStep>, gain: Double, octave: Int = 0, openUp: Boolean = false) {
    val filter = Svf()
    var phase = 0.0
    var frequency = hz(steps.first { it.note >= 0 }.note + octave * 12)
    var target = frequency
    var gliding = false
    var envelopeTime = 1.0
    var accent = false
    var amp = 0.0
    var lastStep = -1
    for (i in 0 until loopSamples) {
        val position = i / stepSamples
        val stepIndex = position.toInt()
        val inStep = position - stepIndex
        val current = steps[stepIndex % steps.size]
        val previous = steps[(stepIndex - 1 + steps.size) % steps.size]
        if (stepIndex != lastStep) {
            lastStep = stepIndex
            if (current.note >= 0) {
                target = hz(current.note + octave * 12)
                // A slide carries on from the last note with no new pluck; otherwise the filter plucks again.
                gliding = previous.slide && previous.note >= 0 && stepIndex > 0
                if (!gliding) {
                    frequency = target
                    envelopeTime = 0.0
                }
                accent = current.accent
            }
        }
        if (gliding) frequency += (target - frequency) * 0.003
        val gate = current.note >= 0 && (inStep < 0.55 || current.slide)
        envelopeTime += 1.0 / MusicSynth.SAMPLE_RATE
        amp += ((if (gate) 1.0 else 0.0) - amp) * 0.01
        val increment = frequency / MusicSynth.SAMPLE_RATE
        var sample = osc(MusicSynth.Wave.SAW, phase, increment)
        phase = (phase + increment) % 1.0
        val sweep = if (openUp) 0.3 + 0.7 * (i.toDouble() / loopSamples) else 1.0
        val cutoff = 180 + sweep * (if (accent) 3800.0 else 2200.0) * exp(-envelopeTime * if (accent) 9 else 14)
        sample = filter.process(sample, cutoff, if (accent) 0.12 else 0.22)
        out[i] += (drive(sample * 1.3, 1.6) * amp * gain * if (accent) 1.15 else 1.0).toFloat()
    }
}

/** Electric piano: a soft sine with a bell-like attack that fades. */
private fun MusicSynth.keys(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double) {
    val frequency = hz(midi)
    val start = sampleAt(step)
    val heldSamples = held(lengthSteps)
    val total = heldSamples + (0.4 * MusicSynth.SAMPLE_RATE).toInt()
    for (i in 0 until total) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        val sample = sin(2 * PI * frequency * t) + 0.35 * sin(2 * PI * frequency * 2 * t) * exp(-t * 6) +
            0.2 * sin(2 * PI * frequency * 7 * t) * exp(-t * 30)
        out.add(start + i, sample * (1 + 0.08 * sin(2 * PI * 5 * t)) * envelope(i, heldSamples, 0.003, 0.4) * exp(-t * 1.2) * gain)
    }
}

/** Piano: several harmonics, each fading at its own speed, for the classic piano-house stab. */
private fun MusicSynth.piano(out: FloatArray, step: Double, lengthSteps: Double, midi: Int, gain: Double) {
    val frequency = hz(midi)
    val start = sampleAt(step)
    val heldSamples = held(lengthSteps)
    val total = heldSamples + (0.25 * MusicSynth.SAMPLE_RATE).toInt()
    for (i in 0 until total) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        var sample = 0.0
        for (h in 1..6) sample += sin(2 * PI * frequency * h * 1.0006.pow(h) * t) * exp(-t * (2.5 + h * 2.2)) / h
        out.add(start + i, sample * envelope(i, heldSamples, 0.002, 0.25) * gain)
    }
}

/** A short sine "blip", for sci-fi sequences and bells. */
private fun MusicSynth.blip(out: FloatArray, step: Double, midi: Int, gain: Double, decay: Double = 18.0) {
    val frequency = hz(midi)
    val start = sampleAt(step)
    for (i in 0 until (0.3 * MusicSynth.SAMPLE_RATE).toInt()) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        out.add(start + i, (sin(2 * PI * frequency * t) + 0.3 * sin(2 * PI * frequency * 3.01 * t)) * exp(-t * decay) * gain)
    }
}

private fun MusicSynth.chordNotes(out: FloatArray, step: Double, lengthSteps: Double, chord: IntArray, gain: Double,
                                  wave: MusicSynth.Wave = MusicSynth.Wave.SAW, detune: DoubleArray = DETUNE3,
                                  cutoff: ((Double) -> Double)? = null, attack: Double = 0.004, release: Double = 0.1, driveAmount: Double = 0.0) {
    for (midi in chord) note(out, step, lengthSteps, midi, gain / chord.size, wave, detune, cutoff,
        driveAmount = driveAmount, attack = attack, release = release)
}

private fun bar(step: Int) = (step / 16) % 4

// ---------------------------------------------------------------------------------------------
// Dubstep: 140 BPM, F minor, half-time drums and heavy basslines.
// ---------------------------------------------------------------------------------------------

/** Minor: F minor, F minor, D flat, E flat. Major: F, F, D minor, B flat. */
private val DUB_ROOTS = intArrayOf(41, 41, 37, 39)
private val DUB_CHORDS = arrayOf(intArrayOf(53, 56, 60), intArrayOf(53, 56, 60), intArrayOf(49, 53, 56), intArrayOf(51, 55, 58))
private val DUB_ROOTS_MAJOR = intArrayOf(41, 41, 38, 46)
private val DUB_CHORDS_MAJOR = arrayOf(intArrayOf(53, 57, 60), intArrayOf(53, 57, 60), intArrayOf(50, 53, 57), intArrayOf(50, 53, 58))

internal fun MusicSynth.renderDubstep(slot: Int, out: FloatArray, random: Random) {
    val roots = if (major) DUB_ROOTS_MAJOR else DUB_ROOTS
    val chords = if (major) DUB_CHORDS_MAJOR else DUB_CHORDS
    when (slot) {
        0 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || (inBar == 10 && bar(step) % 2 == 1)) bigKick(out, step.toDouble(), 1.0, decay = 7.0, grit = 1.2)
            if (inBar == 8) bigSnare(out, step.toDouble(), random, 1.0, 185.0, tail = 12.0)
            if (step % 2 == 0) hatAt(out, step.toDouble(), random, if (step % 4 == 2) 0.35 else 0.2)
        }
        1 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || inBar == 6 || inBar == 14) bigKick(out, step.toDouble(), 1.0, topHz = 180.0, decay = 6.5, grit = 1.6)
            if (inBar == 8) bigSnare(out, step.toDouble(), random, 1.0, 175.0, tail = 10.0)
            hatAt(out, step.toDouble(), random, if (step % 2 == 0) 0.25 else 0.12)
            if (bar(step) == 3 && inBar >= 12) hatAt(out, step + 0.5, random, 0.2)
        }
        2 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || inBar == 3) bigKick(out, step.toDouble(), if (inBar == 0) 1.0 else 0.75, decay = 7.0, grit = 1.0)
            if (inBar == 8) bigSnare(out, step.toDouble(), random, 1.0, 190.0, tail = 14.0)
            if (inBar == 11 || inBar == 15) bigSnare(out, step.toDouble(), random, 0.25, 220.0, tail = 40.0)
            hatAt(out, step.toDouble(), random, 0.15)
            if (bar(step) % 2 == 1 && inBar >= 12) for (third in 1..2) hatAt(out, step + third / 3.0, random, 0.12 + (inBar - 12) * 0.04)
        }
        3 -> buildUp(out, random)
        4 -> wobble(out, roots, doubleArrayOf(4.0, 4.0, 2.0, 2.0), 1.0)
        5 -> wobble(out, roots, doubleArrayOf(1.0, 2.0, 4.0 / 3.0, 4.0), 1.0, vowel = true)
        6 -> for (barIndex in 0 until 4) {
            val root = roots[barIndex]
            val hits = doubleArrayOf(0.0, 3.0, 6.0, 10.0, 12.0)
            val lengths = doubleArrayOf(2.5, 2.5, 3.5, 1.5, 3.5)
            hits.forEachIndexed { index, offset ->
                growl(out, barIndex * 16 + offset, lengths[index], root + if (index == 3) 12 else 0, 0.9, sweepUp = index % 2 == 0)
            }
        }
        7 -> {
            for (barIndex in 0 until 4) {
                note(out, barIndex * 16.0, 15.0, roots[barIndex] - 12, 0.9, MusicSynth.Wave.SINE, attack = 0.01, release = 0.05)
                for (offset in doubleArrayOf(0.0, 6.0, 12.0)) laser(out, barIndex * 16 + offset, roots[barIndex] + 24, 0.45)
            }
        }
        8 -> for (step in 0 until STEPS step 2) {
            hatAt(out, step.toDouble(), random, if (step % 4 == 2) 0.5 else 0.3)
            if (step % 16 == 14) hatAt(out, step.toDouble(), random, 0.4, open = true)
        }
        9 -> {
            // Hi-hat triplets: three hits per beat, with a faster roll every second bar.
            var step = 0.0
            while (step < STEPS) {
                val fast = bar(step.toInt()) % 2 == 1 && step % 16 >= 12
                hatAt(out, step, random, if (step % 4 < 0.01) 0.5 else 0.28)
                step += if (fast) 4.0 / 6 else 4.0 / 3
            }
        }
        10 -> for (barIndex in 0 until 4) {
            val start = stepStart(barIndex * 16 + 8)
            for (burst in 0 until 3) noiseHit(out, start + burst * 300, 0.02, 120.0, 900.0, 6000.0, 0.6, random)
            noiseHit(out, start + 900, 0.9, 5.0, 700.0, 5000.0, 0.55, random)
        }
        11 -> for (step in 0 until STEPS) {
            when (step % 16) {
                3, 11 -> rim(out, step, 0.9f)
                7, 13 -> { rim(out, step, 0.6f); noiseHit(out, stepStart(step), 0.08, 40.0, 3000.0, 9000.0, 0.3, random) }
            }
        }
        12 -> for (barIndex in 0 until 4) chordNotes(out, barIndex * 16.0, 16.0, chords[barIndex], 1.2,
            cutoff = { 900.0 }, attack = 0.4, release = 0.6)
        13 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 11.0)) {
            chordNotes(out, barIndex * 16 + offset, 1.5, chords[barIndex], 1.3, cutoff = { t -> 400 + 3500 * exp(-t * 18) },
                driveAmount = 2.0, release = 0.12)
        }
        14 -> for (barIndex in 0 until 4) for (midi in chords[barIndex] + (chords[barIndex][0] + 12)) {
            voice(out, stepStart(barIndex * 16), held(16.0), 0.25, { t -> hz(midi) * (1 + 0.004 * sin(2 * PI * 4.5 * t)) },
                MusicSynth.Wave.SINE, attack = 0.6, release = 0.8)
        }
        15 -> for (step in 0 until STEPS) {
            val chord = chords[bar(step)]
            val midi = chord[intArrayOf(0, 1, 2, 1)[step % 4]] + 12
            val open = 500 + 3000 * (step / STEPS.toDouble())
            note(out, step.toDouble(), 0.8, midi, 0.5, MusicSynth.Wave.SQUARE, cutoff = { t -> open + 1500 * exp(-t * 25) }, release = 0.08)
        }
        16 -> for (barIndex in intArrayOf(1, 3)) for ((index, offset) in doubleArrayOf(0.0, 3.0, 6.0, 10.0).withIndex()) {
            val midi = k(intArrayOf(77, 80, 77, 75)[index] + if (barIndex == 3 && index == 3) 5 else 0)
            voice(out, sampleAt(barIndex * 16 + offset), held(2.0), 0.5, { t -> hz(midi) * (1 + 0.03 * sin(2 * PI * 7 * t)) },
                MusicSynth.Wave.SAW, DETUNE3, cutoff = { 2500.0 }, damping = 0.3, mode = FilterMode.BAND, driveAmount = 2.5)
        }
        17 -> voice(out, 0, loopSamples - (0.1 * MusicSynth.SAMPLE_RATE).toInt(), 0.45,
            { t -> hz(65) * 2.0.pow(min(1.0, t * MusicSynth.SAMPLE_RATE / loopSamples)) * (1 + 0.02 * sin(2 * PI * (2 + t * 1.5) * t)) },
            MusicSynth.Wave.SAW, DETUNE3, cutoff = { t -> 1200 + 3000 * t * MusicSynth.SAMPLE_RATE / loopSamples }, attack = 0.5, release = 0.08)
        18 -> k(intArrayOf(77, 75, 72, 68, 70, 72, 75, 72)).forEachIndexed { index, midi ->
            blip(out, index * 8.0, midi, 0.5, decay = 4.5)
            blip(out, index * 8.0 + 3, midi + 12, 0.2, decay = 9.0)
        }
        19 -> {
            val melody = intArrayOf(65, 68, 63, 67)
            // The note each bar rises to: a third up within the key.
            val answer = intArrayOf(68, 72, 67, 70)
            melody.forEachIndexed { index, midi ->
                note(out, index * 16.0, 7.0, k(midi), 0.6, MusicSynth.Wave.SAW, SUPERSAW, cutoff = { 2800.0 }, attack = 0.01,
                    release = 0.15, glideFrom = k(midi) - 3)
                note(out, index * 16 + 8.0, 6.0, k(answer[index]), 0.5, MusicSynth.Wave.SAW, SUPERSAW, cutoff = { 2800.0 },
                    release = 0.15, glideFrom = k(midi))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Drum and bass: 174 BPM, D minor, liquid chords and rolling basslines.
// ---------------------------------------------------------------------------------------------

/** Minor: D minor 7, B flat major 7, G minor 7, A sus. Major: D major 7, B minor 7, G major 7, A6. */
private val DNB_ROOTS = intArrayOf(38, 34, 31, 33)
private val DNB_CHORDS = arrayOf(intArrayOf(50, 53, 57, 60), intArrayOf(46, 50, 53, 57), intArrayOf(43, 46, 50, 53), intArrayOf(45, 50, 52, 55))
private val DNB_ROOTS_MAJOR = intArrayOf(38, 35, 31, 33)
private val DNB_CHORDS_MAJOR = arrayOf(intArrayOf(50, 54, 57, 61), intArrayOf(47, 50, 54, 57), intArrayOf(43, 47, 50, 54), intArrayOf(45, 49, 52, 54))

internal fun MusicSynth.renderDrumAndBass(slot: Int, out: FloatArray, random: Random) {
    val roots = if (major) DNB_ROOTS_MAJOR else DNB_ROOTS
    val chords = if (major) DNB_CHORDS_MAJOR else DNB_CHORDS
    when (slot) {
        0 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || inBar == 10) bigKick(out, step.toDouble(), 1.0, topHz = 170.0, bottomHz = 52.0, decay = 11.0, length = 0.28)
            if (inBar == 4 || inBar == 12) bigSnare(out, step.toDouble(), random, 1.0, 230.0, tail = 20.0)
            if (step % 2 == 0) hatAt(out, step.toDouble(), random, if (step % 4 == 2) 0.4 else 0.22)
        }
        1 -> {
            val snares = listOf(intArrayOf(4, 7, 9, 12, 15), intArrayOf(4, 7, 12, 14), intArrayOf(4, 9, 12, 15), intArrayOf(4, 6, 9, 11, 12, 14))
            for (step in 0 until STEPS) {
                val inBar = step % 16
                if (inBar == 0 || inBar == 2 || inBar == 10) bigKick(out, step.toDouble(), if (inBar == 2) 0.7 else 1.0, topHz = 170.0, bottomHz = 55.0, decay = 12.0, length = 0.25)
                if (inBar in snares[bar(step)]) bigSnare(out, step.toDouble(), random, if (inBar == 4 || inBar == 12) 1.0 else 0.4, 240.0, tail = 24.0)
                if (step % 2 == 0) ride(out, step.toDouble(), random, 0.5)
            }
        }
        2 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (inBar == 0 || inBar == 10) bigKick(out, step.toDouble(), 1.0, topHz = 160.0, bottomHz = 50.0, decay = 10.0, length = 0.3)
            if (inBar == 4 || inBar == 12) bigSnare(out, step.toDouble(), random, 1.0, 220.0, tail = 20.0)
            hatAt(out, step.toDouble(), random, if (step % 4 == 2) 0.4 else if (step % 2 == 1) 0.25 else 0.15)
        }
        3 -> for (step in 0 until STEPS) {
            val inBar = step % 16
            if (step == 0) crash(out, 0.0, random, 0.5)
            if (inBar == 0 || inBar == 6 || inBar == 10) bigKick(out, step.toDouble(), 0.9, topHz = 170.0, bottomHz = 55.0, decay = 13.0, length = 0.22)
            if (inBar == 4 || inBar == 12) bigSnare(out, step.toDouble(), random, 1.0, 250.0, tail = 26.0)
            if (bar(step) % 2 == 1 && inBar >= 13) {
                bigSnare(out, step.toDouble(), random, 0.5, 260.0, tail = 30.0)
                bigSnare(out, step + 0.5, random, 0.4, 270.0, tail = 30.0)
            }
            if (step % 2 == 1) hatAt(out, step.toDouble(), random, 0.2)
        }
        4 -> reese(out, roots, 0.9)
        5 -> for (barIndex in 0 until 4) {
            val root = roots[barIndex]
            val offsets = doubleArrayOf(0.0, 3.0, 6.0, 8.0, 11.0, 14.0)
            val notes = intArrayOf(root, root, root + 12, root, root + 7, root + 12)
            offsets.forEachIndexed { index, offset ->
                note(out, barIndex * 16 + offset, 2.0, notes[index], 0.9, MusicSynth.Wave.SINE, driveAmount = 1.4, release = 0.04)
            }
        }
        6 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 2.0, 7.0, 10.0, 12.0)) {
            note(out, barIndex * 16 + offset, 1.6, roots[barIndex], 0.8, MusicSynth.Wave.SAW, REESE,
                cutoff = { t -> 200 + 2800 * exp(-t * 14) }, damping = 0.3, driveAmount = 3.0, sub = 0.5, release = 0.05)
        }
        7 -> reese(out, roots, 0.9, lfoSteps = 2.0)
        8 -> for (step in 0 until STEPS) {
            // Woody clicks in a rolling syncopated pattern: mid-range, so they sit inside the mix rather than on top.
            val inBar = step % 16
            if (inBar in intArrayOf(0, 3, 6, 8, 11, 14)) woodblock(out, step.toDouble(), if (inBar % 8 == 0) 0.9 else 0.6, if (inBar % 2 == 0) 1.0 else 1.35)
            if (inBar == 13 && bar(step) % 2 == 1) woodblock(out, step + 0.5, 0.45, 1.6)
        }
        9 -> for (step in 0 until STEPS) shaker(out, step, random, if (step % 4 == 2) 0.55f else if (step % 2 == 1) 0.35f else 0.2f)
        10 -> for (step in 0 until STEPS) {
            val accent = intArrayOf(0, 3, 6, 10, 13)
            if (step % 16 in accent) conga(out, step, 420.0, 0.6f)
            if (step % 2 == 1) noiseHit(out, stepStart(step), 0.03, 140.0, 4000.0, 12000.0, 0.35, random)
        }
        11 -> for (start in intArrayOf(0, 32)) {
            crash(out, start.toDouble(), random, 0.4)
            // A reversed swell into the next two-bar phrase.
            val from = stepStart(start + 24)
            val to = stepStart(start + 32)
            val filter = Svf()
            for (i in from until to) {
                val progress = (i - from).toDouble() / (to - from)
                out.add(i, filter.process(random.nextDouble() * 2 - 1, 2000 + 6000 * progress, 0.9, FilterMode.HIGH) * progress.pow(3) * 0.7)
            }
        }
        12 -> for (barIndex in 0 until 4) chordNotes(out, barIndex * 16.0, 16.0, chords[barIndex], 1.1,
            cutoff = { 1300.0 }, attack = 0.25, release = 0.5)
        13 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 6.0, 10.0)) {
            for (midi in chords[barIndex]) keys(out, barIndex * 16 + offset, 3.0, midi + 12, 0.2)
        }
        14 -> for (barIndex in 0 until 4) if (barIndex % 2 == 0) for (offset in doubleArrayOf(0.0, 3.0)) {
            chordNotes(out, barIndex * 16 + offset, 1.5, chords[barIndex].map { it + 12 }.toIntArray(), 1.3,
                cutoff = { t -> 800 + 4000 * exp(-t * 20) }, release = 0.15)
        }
        15 -> for (step in 0 until STEPS) {
            val chord = chords[bar(step)]
            note(out, step.toDouble(), 0.7, chord[step % 4] + 12, 0.45, MusicSynth.Wave.SQUARE,
                cutoff = { t -> 900 + 2500 * exp(-t * 30) }, release = 0.1)
        }
        16 -> k(intArrayOf(74, -1, 72, 69, -1, 72, 74, 77, 76, -1, 74, 72, 69, -1, 67, 69)).forEachIndexed { index, midi ->
            if (midi >= 0) note(out, index * 4.0, 3.0, midi, 0.5, MusicSynth.Wave.SINE, release = 0.2,
                glideFrom = if (index % 4 == 0) midi - 2 else null)
        }
        17 -> k(intArrayOf(69, 72, 67, 69)).forEachIndexed { index, midi ->
            voice(out, stepStart(index * 16), held(12.0), 0.5, { t -> hz(midi) * (1 + 0.006 * sin(2 * PI * 5 * t)) },
                MusicSynth.Wave.SAW, DETUNE3, cutoff = { t -> 800 + 400 * sin(2 * PI * 0.7 * t) }, damping = 0.5,
                mode = FilterMode.BAND, attack = 0.15, release = 0.3)
        }
        18 -> {
            val riff = k(intArrayOf(74, 77, 81, 77, 74, 79, 77, 74))
            for (step in 0 until STEPS) if (step % 16 !in intArrayOf(5, 13)) {
                note(out, step.toDouble(), 0.8, riff[step % riff.size], 0.4, MusicSynth.Wave.SAW,
                    cutoff = { t -> 600 + 3500 * exp(-t * 35) }, release = 0.07)
            }
        }
        19 -> voice(out, stepStart(32), held(32.0) - (0.1 * MusicSynth.SAMPLE_RATE).toInt(), 0.5,
            { t -> hz(62) * 2.0.pow(min(1.0, t / (32 * stepSamples / MusicSynth.SAMPLE_RATE))) },
            MusicSynth.Wave.SQUARE, DETUNE3, cutoff = { 3000.0 }, attack = 0.3, release = 0.06)
    }
}

// ---------------------------------------------------------------------------------------------
// Dance: 128 BPM, F sharp minor, big kicks, supersaws and the pumping sidechain sound.
// ---------------------------------------------------------------------------------------------

/** Minor: F sharp minor, D, A, E. Major: the anthem progression F sharp, C sharp, D sharp minor, B. */
private val DANCE_ROOTS = intArrayOf(42, 38, 45, 40)
private val DANCE_CHORDS = arrayOf(intArrayOf(54, 57, 61), intArrayOf(54, 57, 62), intArrayOf(52, 57, 61), intArrayOf(52, 56, 59))
private val DANCE_ROOTS_MAJOR = intArrayOf(42, 37, 39, 35)
private val DANCE_CHORDS_MAJOR = arrayOf(intArrayOf(54, 58, 61), intArrayOf(53, 56, 61), intArrayOf(51, 54, 58), intArrayOf(51, 54, 59))

internal fun MusicSynth.renderDance(slot: Int, out: FloatArray, random: Random) {
    val roots = if (major) DANCE_ROOTS_MAJOR else DANCE_ROOTS
    val chords = if (major) DANCE_CHORDS_MAJOR else DANCE_CHORDS
    when (slot) {
        0 -> for (step in 0 until STEPS) {
            if (step % 4 == 0) bigKick(out, step.toDouble(), 1.0, topHz = 200.0, bottomHz = 50.0, drop = 26.0, decay = 6.0, length = 0.45, grit = 1.4)
            if (step % 16 == 4 || step % 16 == 12) clap(out, step, random)
        }
        1 -> for (step in 0 until STEPS) {
            if (step % 4 == 0) bigKick(out, step.toDouble(), 1.0, topHz = 180.0, bottomHz = 50.0, decay = 7.0)
            if (step % 16 == 4 || step % 16 == 12) clap(out, step, random)
            if (step % 4 == 2) hatAt(out, step.toDouble(), random, 0.45, open = true)
            if (step % 2 == 1) hatAt(out, step.toDouble(), random, 0.15)
        }
        2 -> for (step in 0 until STEPS) {
            if (step % 4 == 0) bigKick(out, step.toDouble(), 1.0, topHz = 180.0, bottomHz = 50.0, decay = 7.0)
            hatAt(out, step.toDouble(), random, if (step % 4 == 2) 0.4 else 0.18)
            if (step % 16 == 12) clap(out, step, random)
            if (step % 8 == 6) conga(out, step, 300.0, 0.4f)
        }
        3 -> {
            buildUp(out, random)
            for (step in 48 until STEPS step 4) bigKick(out, step.toDouble(), 0.6 + (step - 48) * 0.03, topHz = 180.0, decay = 8.0)
        }
        4 -> {
            for (step in 2 until STEPS step 4) note(out, step.toDouble(), 1.6, roots[bar(step)], 0.9, MusicSynth.Wave.SAW, DETUNE3,
                cutoff = { t -> 300 + 1600 * exp(-t * 12) }, driveAmount = 1.5, sub = 0.6, release = 0.05)
        }
        5 -> {
            for (step in 0 until STEPS) if (step % 4 != 0) note(out, step.toDouble(), 0.8, roots[bar(step)], 0.8,
                MusicSynth.Wave.SAW, cutoff = { t -> 250 + 1800 * exp(-t * 25) }, driveAmount = 1.2, sub = 0.5, release = 0.03)
            pump(out, 0.6)
        }
        6 -> for (step in 0 until STEPS step 4) {
            note(out, step.toDouble(), 3.5, roots[bar(step)] - 12, 1.0, MusicSynth.Wave.SINE, driveAmount = 1.8, attack = 0.01, release = 0.06)
        }
        7 -> for (step in 0 until STEPS step 2) {
            val midi = roots[bar(step)] + if (step % 4 == 2) 12 else 0
            note(out, step.toDouble(), 1.5, midi, 0.8, MusicSynth.Wave.SQUARE, cutoff = { t -> 400 + 2000 * exp(-t * 18) }, sub = 0.4, release = 0.05)
        }
        8 -> for (step in 2 until STEPS step 4) hatAt(out, step.toDouble(), random, 0.6, open = true)
        9 -> for (step in 0 until STEPS) {
            if (step % 16 == 4 || step % 16 == 12) clap(out, step, random)
            if (step % 16 == 15 || (bar(step) == 3 && step % 16 >= 13)) clap(out, step, random)
        }
        10 -> for (step in 0 until STEPS) shaker(out, step, random, if (step % 4 == 2) 0.6f else 0.25f)
        11 -> for (step in 0 until STEPS) {
            if (step == 0) crash(out, 0.0, random, 0.55)
            if (step % 2 == 0) ride(out, step.toDouble(), random, if (step % 4 == 2) 0.9 else 0.5)
            if (step % 16 == 7 || step % 16 == 14) conga(out, step, 360.0, 0.4f)
        }
        12 -> {
            for (barIndex in 0 until 4) chordNotes(out, barIndex * 16.0, 16.0, chords[barIndex] + (chords[barIndex][0] + 12), 1.4,
                detune = SUPERSAW, cutoff = { 5000.0 }, attack = 0.01, release = 0.2)
            pump(out, 0.75)
        }
        13 -> for (barIndex in 0 until 4) for (offset in doubleArrayOf(0.0, 3.0, 6.0, 10.0, 12.0)) {
            for (midi in chords[barIndex]) piano(out, barIndex * 16 + offset, 1.8, midi + 12, 0.3)
        }
        14 -> {
            for (step in 2 until STEPS step 4) chordNotes(out, step.toDouble(), 1.0, chords[bar(step)].map { it + 12 }.toIntArray(), 1.1,
                cutoff = { t -> 700 + 4500 * exp(-t * 22) }, release = 0.2)
        }
        15 -> {
            for (barIndex in 0 until 4) chordNotes(out, barIndex * 16.0, 16.0, chords[barIndex], 1.0,
                wave = MusicSynth.Wave.SQUARE, cutoff = { 1400.0 }, attack = 0.5, release = 0.6)
            pump(out, 0.5)
        }
        16 -> {
            // The anthem has its own major tune, written around the major chords, rather than a shifted minor one.
            val melody = if (major) intArrayOf(70, 73, 78, 73, 77, 73, 80, 77, 78, 75, 82, 78, 75, 71, 78, 80)
                else intArrayOf(73, 73, 76, 73, 74, 74, 73, 71, 73, 73, 76, 78, 76, 74, 73, 71)
            melody.forEachIndexed { index, midi ->
                note(out, index * 4.0 + if (index % 2 == 1) 2 else 0, 1.8, midi, 0.5, MusicSynth.Wave.SAW, SUPERSAW,
                    cutoff = { 6000.0 }, release = 0.12)
            }
            pump(out, 0.5)
        }
        17 -> for (step in 0 until STEPS) {
            val chord = chords[bar(step)]
            val midi = chord[intArrayOf(0, 1, 2, 1)[step % 4]] + if (step % 8 >= 4) 24 else 12
            note(out, step.toDouble(), 0.6, midi, 0.4, MusicSynth.Wave.SAW, DETUNE3, cutoff = { t -> 900 + 5000 * exp(-t * 30) }, release = 0.12)
        }
        18 -> for (barIndex in 0 until 4) for (offset in intArrayOf(0, 2, 3, 6, 8, 10, 11, 14)) {
            val midi = chords[barIndex][if (offset >= 8) 1 else 0] + 12
            note(out, (barIndex * 16 + offset).toDouble(), 1.2, midi, 0.5, MusicSynth.Wave.SQUARE, DETUNE3,
                cutoff = { t -> 1200 + 3000 * exp(-t * 15) }, driveAmount = 1.5, release = 0.05)
        }
        19 -> {
            riser(out, 0, 64, random, 0.55, 200.0, 10_000.0)
            voice(out, 0, loopSamples - (0.1 * MusicSynth.SAMPLE_RATE).toInt(), 0.3,
                { t -> hz(54) * 4.0.pow(min(1.0, t * MusicSynth.SAMPLE_RATE / loopSamples)) }, MusicSynth.Wave.SAW, SUPERSAW,
                cutoff = { t -> 800 + 6000 * t * MusicSynth.SAMPLE_RATE / loopSamples }, attack = 1.0, release = 0.06)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Techno: 130 BPM, A minor, rumbling kicks, acid lines and hypnotic sequences.
// ---------------------------------------------------------------------------------------------

/** Minor: A minor 7. Major: A major 7. */
private val TECHNO_STAB = intArrayOf(57, 60, 64, 67)
private val TECHNO_STAB_MAJOR = intArrayOf(57, 61, 64, 68)

/** A woodblock click: two short, pitched sine tones. [pitch] 1 is the low block, higher is brighter. */
private fun MusicSynth.woodblock(out: FloatArray, step: Double, gain: Double, pitch: Double) {
    val start = sampleAt(step)
    for (i in 0 until (0.06 * MusicSynth.SAMPLE_RATE).toInt()) {
        val t = i.toDouble() / MusicSynth.SAMPLE_RATE
        out.add(start + i, (sin(2 * PI * 900 * pitch * t) + 0.5 * sin(2 * PI * 2350 * pitch * t)) * exp(-t * 70) * 0.7 * gain)
    }
}

internal fun MusicSynth.renderTechno(slot: Int, out: FloatArray, random: Random) {
    val stab = if (major) TECHNO_STAB_MAJOR else TECHNO_STAB
    when (slot) {
        0 -> {
            val rumble = FloatArray(out.size)
            for (step in 0 until STEPS step 4) {
                bigKick(out, step.toDouble(), 1.0, topHz = 150.0, bottomHz = 48.0, decay = 9.0, length = 0.35, grit = 1.0)
                // The rumble: a dark, low tail after each kick, ducked so the kick still punches through.
                val start = stepStart(step) + (0.05 * MusicSynth.SAMPLE_RATE).toInt()
                val filter = Svf()
                for (i in 0 until (stepSamples * 3.6).toInt()) {
                    val t = i.toDouble() / MusicSynth.SAMPLE_RATE
                    val body = sin(2 * PI * 50 * t) * 0.6 + filter.process(random.nextDouble() * 2 - 1, 140.0, 0.6)
                    rumble.add(start + i, drive(body, 2.0) * exp(-t * 3) * 0.6)
                }
            }
            pump(rumble, 0.9)
            for (i in out.indices) out[i] += rumble[i]
        }
        1 -> for (step in 0 until STEPS) {
            if (step % 4 == 0) bigKick(out, step.toDouble(), 1.0, topHz = 150.0, bottomHz = 48.0, decay = 8.0, grit = 0.8)
            if (step % 16 == 4 || step % 16 == 12) clap(out, step, random)
            if (step % 4 == 2) hatAt(out, step.toDouble(), random, 0.35)
        }
        2 -> for (step in 0 until STEPS) {
            if (step % 16 in intArrayOf(0, 3, 8, 11, 14)) bigKick(out, step.toDouble(), if (step % 16 == 0) 1.0 else 0.8, topHz = 150.0, decay = 9.0)
            if (step % 16 == 6 || step % 16 == 12) rim(out, step, 0.8f)
            if (step % 2 == 1) hatAt(out, step.toDouble(), random, 0.2)
        }
        3 -> for (step in 0 until STEPS) {
            if (step % 4 == 0) bigKick(out, step.toDouble(), 1.0, topHz = 150.0, bottomHz = 48.0, decay = 8.0)
            when (step % 16) {
                3 -> conga(out, step, 150.0, 0.7f)
                7 -> conga(out, step, 120.0, 0.7f)
                10 -> conga(out, step, 180.0, 0.6f)
                14 -> conga(out, step, 100.0, 0.8f)
            }
        }
        4 -> acidLine(out, acid("XxsxX.xsx.Xx.sxx", k(intArrayOf(45, 45, 57, 45, 48, 45, 45, 52, 45, 45, 57, 45, 45, 43, 45, 50))), 0.8)
        5 -> acidLine(out, acid("x.xSx.xxX.sxx.Xx", k(intArrayOf(45, 45, 48, 52, 45, 45, 55, 45, 45, 45, 57, 55, 45, 45, 50, 45))), 0.8, openUp = true)
        6 -> {
            for (step in 0 until STEPS) if (step % 4 != 0) note(out, step.toDouble(), 0.7, 33, 0.9, MusicSynth.Wave.SAW,
                cutoff = { t -> 160 + 900 * exp(-t * 30) }, sub = 0.7, driveAmount = 1.2, release = 0.03)
            pump(out, 0.5)
        }
        7 -> for (step in 2 until STEPS step 4) note(out, step.toDouble(), 1.2, if (bar(step) == 3) (if (major) 40 else 43) else 45, 0.8,
            MusicSynth.Wave.SQUARE, cutoff = { 500.0 }, damping = 0.6, sub = 0.5, release = 0.05)
        8 -> for (step in 2 until STEPS step 4) hatAt(out, step.toDouble(), random, 0.6)
        9 -> for (step in 0 until STEPS) {
            hatAt(out, step.toDouble(), random, if (step % 4 == 2) 0.45 else if (step % 2 == 1) 0.28 else 0.18)
            if (step % 16 == 14) hatAt(out, step.toDouble(), random, 0.3, open = true)
        }
        10 -> for (step in 0 until STEPS step 2) ride(out, step.toDouble(), random, if (step % 4 == 0) 0.9 else 0.55)
        11 -> {
            for (step in 0 until STEPS) if (step % 16 in intArrayOf(3, 6, 11)) rim(out, step, 0.9f)
            echoes(out, (stepSamples * 3).toInt(), 0.45, 3)
        }
        12 -> {
            for (barIndex in 0 until 4) chordNotes(out, barIndex * 16.0, 1.0, stab, 1.2,
                cutoff = { t -> 600 + 2500 * exp(-t * 20) }, release = 0.1)
            echoes(out, (stepSamples * 3).toInt(), 0.55, 4)
        }
        13 -> {
            val length = loopSamples - (0.1 * MusicSynth.SAMPLE_RATE).toInt()
            val cutoff = { t: Double -> 300 + 500 * (1 - cos(2 * PI * t * MusicSynth.SAMPLE_RATE / loopSamples)) / 2 }
            voice(out, 0, length, 0.6, { hz(45) }, MusicSynth.Wave.SAW, REESE, cutoff = cutoff, damping = 0.4,
                sub = 0.3, attack = 0.3, release = 0.06)
            // A quiet third on top, so the drone follows the key: darker in minor, brighter in major.
            val third = if (major) 61 else 60
            voice(out, 0, length, 0.25, { hz(third) }, MusicSynth.Wave.SAW, DETUNE3, cutoff = { t -> cutoff(t) + 400 },
                damping = 0.8, attack = 0.6, release = 0.06)
        }
        14 -> for (step in 2 until STEPS step 4) chordNotes(out, step.toDouble(), 0.9, stab, 1.0,
            cutoff = { t -> 500 + (900 + 2200 * step / STEPS.toDouble()) * exp(-t * 25) }, release = 0.08)
        15 -> for (barIndex in 0 until 4) for (offset in intArrayOf(0, 3, 6, 10, 13)) {
            chordNotes(out, (barIndex * 16 + offset).toDouble(), 1.0, stab.map { it - if (barIndex == 3) 2 else 0 }.toIntArray(), 1.0,
                wave = MusicSynth.Wave.SQUARE, cutoff = { t -> 700 + 2000 * exp(-t * 22) }, release = 0.08)
        }
        16 -> {
            val figure = k(intArrayOf(69, 72, 76))
            for (step in 0 until STEPS) {
                val open = 500 + 3500 * (1 - cos(2 * PI * step / STEPS)) / 2
                note(out, step.toDouble(), 0.7, figure[step % 3], 0.45, MusicSynth.Wave.SQUARE,
                    cutoff = { t -> open + 800 * exp(-t * 30) }, damping = 0.5, release = 0.08)
            }
        }
        17 -> acidLine(out, acid("X.xx.sXx.xX.sx.x", k(intArrayOf(57, 57, 60, 64, 57, 62, 57, 60, 57, 64, 57, 57, 60, 62, 57, 55))), 0.55, octave = 1)
        18 -> {
            val blips = Random(77)
            val scale = k(intArrayOf(69, 72, 74, 76, 79, 81, 84))
            for (step in 0 until STEPS) if (blips.nextDouble() < 0.3) blip(out, step.toDouble(), scale[blips.nextInt(scale.size)], 0.45, 25.0)
            echoes(out, (stepSamples * 3).toInt(), 0.4, 3)
        }
        19 -> {
            riser(out, 0, 64, random, 0.5, 150.0, 9000.0)
            val filter = Svf()
            for (i in 0 until loopSamples) {
                val progress = i.toDouble() / loopSamples
                val sample = filter.process(random.nextDouble() * 2 - 1, 200 + 4000 * (1 - cos(2 * PI * progress * 4)) / 2, 0.25, FilterMode.BAND)
                out[i] += (sample * 0.15).toFloat()
            }
        }
    }
}
