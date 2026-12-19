package com.example.weanit

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class MusicMakerTest {
    @Test fun everyLoopIsTheSameLengthAndLoudness() {
        val synth = MusicSynth()
        MusicPad.entries.forEach { pad ->
            val loop = synth.render(pad)
            assertEquals(pad.name, synth.loopSamples, loop.size)
            val rms = sqrt(loop.sumOf { (it * it).toDouble() } / loop.size)
            // Matched to the target unless a big peak forced it lower (drum hits).
            assertTrue("${pad.name} rms $rms", rms in 0.02..0.3)
            assertTrue("${pad.name} peaks", loop.all { abs(it) <= 0.951f })
        }
    }

    @Test fun loopLengthFollowsTheTempo() {
        assertEquals(318_316.0, MusicSynth(133.0).loopSamples.toDouble(), 1.0)
        assertEquals(MusicSynth.loopSamplesAt(120.0), MusicSynth(120.0).loopSamples)
        assertTrue(MusicSynth(90.0).loopSamples > MusicSynth(150.0).loopSamples)
    }

    @Test fun keyChangeMovesNotesButNotDrums() {
        assertEquals(440.0, MusicSynth().hz(69), 0.001)
        assertEquals(880.0, MusicSynth(transpose = 12).hz(69), 0.01)
        assertArrayEquals(MusicSynth(transpose = 3).render(MusicPad.DRUMS_FOUR), MusicSynth().render(MusicPad.DRUMS_FOUR), 0f)
    }

    @Test fun swingPushesEverySecondSixteenthLater() {
        val straight = MusicSynth(swing = 0.0)
        val swung = MusicSynth(swing = 0.3)
        assertEquals(straight.stepStart(2), swung.stepStart(2))
        assertTrue(swung.stepStart(3) > straight.stepStart(3))
    }

    @Test fun theWholeBankMakesQuickly() {
        val started = System.currentTimeMillis()
        val bank = renderBank(133.0, 0, 0.0)
        val took = System.currentTimeMillis() - started
        println("Rendered 20 loops in $took ms")
        assertEquals(20, bank.loops.size)
        assertTrue(bank.loops.all { it.size == bank.length })
    }

    @Test fun wavHeaderDescribesTheAudio() {
        val header = wavHeader(1000)
        assertEquals("RIFF", String(header, 0, 4))
        assertEquals("WAVE", String(header, 8, 4))
        assertEquals(44, header.size)
    }

    @Test fun everyPackMakesTwentyGoodLoops() {
        MusicPack.entries.forEach { pack ->
            assertEquals(pack.name, 20, pack.padLabels.size)
            val started = System.currentTimeMillis()
            for (major in listOf(false, true)) {
            val synth = MusicSynth(pack.bpm.toDouble(), pack = pack, major = major)
            MusicPad.entries.forEach { pad ->
                val loop = synth.render(pad)
                assertEquals("${pack.name} ${pad.name}", synth.loopSamples, loop.size)
                assertTrue("${pack.name} ${pad.name} has sound", loop.any { abs(it) > 0.01f })
                assertTrue("${pack.name} ${pad.name} is a number", loop.none { it.isNaN() || it.isInfinite() })
                assertTrue("${pack.name} ${pad.name} peaks", loop.all { abs(it) <= 0.951f })
            }
            }
            println("${pack.label} (minor and major): ${System.currentTimeMillis() - started} ms")
        }
    }

    @Test fun packsAllowDrumAndBassTempo() {
        assertTrue(MusicPack.DNB.bpm <= MusicSynth.MAX_BPM)
        MusicPack.entries.forEach { assertTrue(it.bpm in MusicSynth.MIN_BPM..MusicSynth.MAX_BPM) }
    }

    @Test fun majorKeyRaisesTheMinorThirdSixthAndSeventh() {
        val minor = MusicSynth(pack = MusicPack.HOUSE, major = false)
        val major = MusicSynth(pack = MusicPack.HOUSE, major = true)
        // A minor to A major: C, F and G go up to C sharp, F sharp and G sharp; A, B, D and E stay.
        assertArrayEquals(intArrayOf(57, 59, 60, 62, 64, 65, 67), minor.k(intArrayOf(57, 59, 60, 62, 64, 65, 67)))
        assertArrayEquals(intArrayOf(57, 59, 61, 62, 64, 66, 68), major.k(intArrayOf(57, 59, 60, 62, 64, 65, 67)))
        assertEquals(-1, major.k(-1))
    }

    @Test fun majorAndMinorSoundDifferent() {
        MusicPack.entries.forEach { pack ->
            val minor = MusicSynth(pack.bpm.toDouble(), pack = pack, major = false).render(MusicPad.CHORD_PAD)
            val major = MusicSynth(pack.bpm.toDouble(), pack = pack, major = true).render(MusicPad.CHORD_PAD)
            assertFalse(pack.name, minor.contentEquals(major))
        }
    }

    @Test fun everyPadHasAName() {
        MusicPack.entries.forEach { pack ->
            assertEquals(20, pack.padLabels.toSet().size)
            pack.padLabels.forEach { assertTrue("$it is short enough for a pad", it.length <= 14) }
        }
    }

    @Test fun brightCymbalsAreNotLeftLouderThanBass() {
        fun rms(loop: FloatArray) = sqrt(loop.sumOf { (it * it).toDouble() } / loop.size)
        val dnb = MusicSynth(174.0, pack = MusicPack.DNB)
        // Ears hear bright sounds as louder, so the shaker loop ends up quieter on the meter than the sub bass.
        assertTrue(rms(dnb.render(MusicPad.PERC_SIXTEENTHS)) < rms(dnb.render(MusicPad.BASS_OFFBEAT)))
    }

    @Test fun trapAndHipHopHaveTheirOwnSwingAndKeys() {
        assertEquals(20, MusicPack.HIPHOP.defaultSwing)
        assertEquals(0, MusicPack.TRAP.defaultSwing)
        assertEquals(90, MusicPack.HIPHOP.bpm)
        assertTrue(MusicPack.HIPHOP.bpm >= MusicSynth.MIN_BPM)
    }

    @Test fun perfectSyncWaitsToStartButStopsAtOnce() {
        val engine = MusicEngine().apply { perfectSync = true }
        engine.request(MusicPad.DRUMS_FOUR, true)
        // Nothing was playing, so the first loop starts at once.
        assertTrue(engine.isOn(MusicPad.DRUMS_FOUR))
        engine.request(MusicPad.BASS_HELD, true)
        assertFalse(engine.isOn(MusicPad.BASS_HELD))
        assertTrue(engine.isWaiting(MusicPad.BASS_HELD) && engine.waitingToStart(MusicPad.BASS_HELD))
        // With nothing lined up, turning off never waits.
        engine.cancelWaiting(MusicPad.BASS_HELD)
        engine.request(MusicPad.DRUMS_FOUR, false)
        assertFalse(engine.isOn(MusicPad.DRUMS_FOUR))
        assertFalse(engine.isWaiting(MusicPad.DRUMS_FOUR))
    }

    @Test fun swappingInARowHandsOverAtTheLoopEnd() {
        val engine = MusicEngine().apply { perfectSync = true }
        engine.request(MusicPad.DRUMS_FOUR, true)
        engine.stopAtLoopEnd(MusicPad.DRUMS_FOUR)
        // Still the only loop on, so "silent" is false and the stop waits for the end of the loop.
        assertTrue(engine.isOn(MusicPad.DRUMS_FOUR))
        assertTrue(engine.isWaiting(MusicPad.DRUMS_FOUR) && !engine.waitingToStart(MusicPad.DRUMS_FOUR))
    }

    @Test fun stoppingLinesUpWhileAnotherLoopIsLinedUp() {
        val engine = MusicEngine().apply { perfectSync = true }
        engine.request(MusicPad.DRUMS_FOUR, true)
        engine.request(MusicPad.DRUMS_BREAK, true)
        // The break is lined up, so stopping the current drums lines up too: they swap on the same downbeat.
        engine.request(MusicPad.DRUMS_FOUR, false)
        assertTrue(engine.isOn(MusicPad.DRUMS_FOUR))
        assertTrue(engine.isWaiting(MusicPad.DRUMS_FOUR) && !engine.waitingToStart(MusicPad.DRUMS_FOUR))
        // Tapping the lined-up stop again stops it now.
        engine.stopNow(MusicPad.DRUMS_FOUR)
        assertFalse(engine.isOn(MusicPad.DRUMS_FOUR))
        assertFalse(engine.isWaiting(MusicPad.DRUMS_FOUR))
    }
}
