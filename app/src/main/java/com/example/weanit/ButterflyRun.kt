package com.example.weanit

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

private const val WORLD_WIDTH = 320f
private const val WORLD_HEIGHT = 480f
private const val FLY_X = 78f
private const val FLY_RADIUS = 8f
private const val GATE_WIDTH = 40f
private enum class FlightPhase { READY, PLAYING, PAUSED, ENDED }

private data class Brambles(
    var x: Float,
    val centre: Float,
    val gap: Float,
    val seed: Int,
    var passed: Boolean = false,
    var sparkTaken: Boolean = false
)

private class Flight {
    var y = 200f
        private set
    private var velocity = 0f
    private var seconds = 0f
    private var combo = 0
    private var lastCentre = 200f
    private var spawnCount = 0
    var distance = 0f
        private set
    var sparksCollected = 0
        private set
    var score = 0
        private set
    val gates = mutableListOf(newGate(330f))

    fun lift() { velocity = -220f }

    private fun newGate(x: Float): Brambles {
        val gap = (174f - seconds * 0.65f).coerceAtLeast(128f)
        lastCentre = (lastCentre + Random.nextFloat() * 132f - 66f).coerceIn(134f, 346f)
        return Brambles(x, lastCentre, gap, spawnCount++)
    }

    // Returns false on a collision. All coordinates are independent of device size.
    fun step(dt: Float): Boolean {
        seconds += dt
        velocity += 650f * dt
        y += velocity * dt
        if (y !in FLY_RADIUS..(WORLD_HEIGHT - FLY_RADIUS)) return false
        val advance = (119f + seconds * 0.75f).coerceAtMost(198f) * dt
        distance += advance
        for (gate in gates) {
            gate.x -= advance
            val overlaps = FLY_X + FLY_RADIUS > gate.x && FLY_X - FLY_RADIUS < gate.x + GATE_WIDTH
            if (overlaps && abs(y - gate.centre) + FLY_RADIUS > gate.gap / 2) return false
            if (!gate.sparkTaken && abs(gate.x + GATE_WIDTH / 2 - FLY_X) < 15f &&
                abs(y - gate.centre) < 17f
            ) {
                gate.sparkTaken = true
                sparksCollected++
                combo++
                score += if (combo % 3 == 0) 5 else 2
            }
            if (!gate.passed && gate.x + GATE_WIDTH < FLY_X - FLY_RADIUS) {
                gate.passed = true
                if (!gate.sparkTaken) combo = 0
                score++
            }
        }
        if (gates.last().x < 147f) gates.add(newGate(gates.last().x + 183f))
        gates.removeAll { it.x + GATE_WIDTH < 0 }
        return true
    }
}

@Composable
internal fun ButterflyRun(store: CravingGameStore, profile: Profile, back: () -> Unit) {
    var phase by remember { mutableStateOf(FlightPhase.READY) }
    var flight by remember { mutableStateOf(Flight()) }
    var frame by remember { mutableIntStateOf(0) }
    var runScore by remember { mutableIntStateOf(0) }
    var sessionMillis by rememberSaveable { mutableLongStateOf(0L) }
    var sessionBest by rememberSaveable { mutableIntStateOf(0) }
    var ratingOpen by rememberSaveable { mutableStateOf(false) }
    val sessionId = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var persistedBest by remember { mutableIntStateOf(store.highScore) }
    var bestAtStart by remember { mutableStateOf(store.recordToBeat) }
    var totalMillis by remember { mutableLongStateOf(store.playedMillis) }
    var activeSince by remember { mutableLongStateOf(0L) }
    var displayMillis by remember { mutableLongStateOf(0L) }

    fun checkpoint(keepPlaying: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val elapsed = if (activeSince > 0L) now - activeSince else 0L
        sessionMillis += elapsed
        activeSince = if (keepPlaying) now else 0L
        displayMillis = 0L
        sessionBest = maxOf(sessionBest, flight.score)
        if (elapsed > 0L || sessionBest > persistedBest) store.savePlay(sessionBest, elapsed, profile.habit)
        persistedBest = store.highScore
        totalMillis = store.playedMillis
    }

    fun finish() {
        checkpoint(false)
        if (phase == FlightPhase.PLAYING) phase = FlightPhase.PAUSED
        if (sessionMillis > 0L) ratingOpen = true else back()
    }

    fun start(newRun: Boolean) {
        if (newRun) {
            bestAtStart = store.recordToBeat
            flight = Flight()
            runScore = 0
            flight.lift()
        }
        activeSince = SystemClock.elapsedRealtime()
        phase = FlightPhase.PLAYING
    }

    val vibrator = rememberAppVibrator()
    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && phase == FlightPhase.PLAYING) {
                checkpoint(false)
                phase = FlightPhase.PAUSED
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            if (activeSince > 0L) checkpoint(false)
        }
    }

    LaunchedEffect(phase, flight) {
        if (phase != FlightPhase.PLAYING) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (phase == FlightPhase.PLAYING) {
            withFrameNanos { now ->
                if (phase != FlightPhase.PLAYING) return@withFrameNanos
                val dt = ((now - previous) / 1_000_000_000f).coerceIn(0f, 0.035f)
                previous = now
                val scoreBefore = flight.score
                val sparksBefore = flight.sparksCollected
                val alive = flight.step(dt)
                if (alive && flight.sparksCollected > sparksBefore) vibrator.pulse(35)
                runScore = flight.score
                frame++
                val elapsed = SystemClock.elapsedRealtime() - activeSince
                if (elapsed / 1000 != displayMillis / 1000) displayMillis = elapsed
                if (!alive) {
                    vibrator.pulse(125)
                    checkpoint(false)
                    store.markRunCompleted()
                    phase = FlightPhase.ENDED
                } else if (elapsed >= 5000 || (flight.score != scoreBefore && flight.score > persistedBest)) {
                    checkpoint(true)
                }
            }
        }
    }

    BackHandler { finish() }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CenteredHeading(CravingGame.BUTTERFLY.title, MaterialTheme.typography.headlineSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Score $runScore")
            Text("Best $persistedBest")
        }
        Body("Session ${playTimeLabel(sessionMillis + displayMillis)} · Total ${playTimeLabel(totalMillis + displayMillis)}")
        val playing = phase == FlightPhase.PLAYING
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large),
            contentAlignment = Alignment.Center
        ) {
            ButterflyScene(
                Modifier.fillMaxSize().then(
                    if (playing) Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = "Lift butterfly",
                        onClick = flight::lift
                    )
                    else Modifier
                ),
                flight,
                { frame }
            )
            if (!playing) Surface(
                color = Color(0xEF0B2028),
                contentColor = Color(0xFFF6F5DE),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.padding(16.dp)
            ) {
                Column(
                    Modifier.widthIn(max = 244.dp).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (phase == FlightPhase.ENDED) GameRecordCelebration(flight.score, bestAtStart)
                    val title = when (phase) {
                        FlightPhase.READY -> "Into the woods"
                        FlightPhase.PAUSED -> "Flight paused"
                        FlightPhase.ENDED -> ""
                        FlightPhase.PLAYING -> error("Playing uses the full board")
                    }
                    if (phase == FlightPhase.ENDED) {
                        GameOverHeading()
                        GameResultScore("${flight.score} points")
                    } else CenteredHeading(title, MaterialTheme.typography.titleLarge)
                    if (phase == FlightPhase.READY) Text("Tap to lift. Slip through the brambles and catch three sparks in a row for a bonus.")
                    Primary(when (phase) {
                        FlightPhase.READY -> "Start flight"
                        FlightPhase.PAUSED -> "Resume"
                        else -> "Play again"
                    }) { start(phase != FlightPhase.PAUSED) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (playing) OutlinedButton(
                onClick = { checkpoint(false); phase = FlightPhase.PAUSED },
                modifier = Modifier.weight(1f)
            ) { Text("Pause") }
            OutlinedButton(onClick = ::finish, modifier = Modifier.weight(1f)) {
                Text("Back to Craving")
            }
        }
    }
    if (ratingOpen) GameUrgeRating(
        dismiss = { ratingOpen = false },
        skip = back,
        save = { rating ->
            store.saveCheckIn(sessionId, GameCheckIn(
                System.currentTimeMillis(), profile.habitName, rating, sessionMillis, sessionBest, CravingGame.BUTTERFLY
            ))
            back()
        }
    )
}

private val Moonlight = Color(0xFFFFE5A2)
private val Spark = Color(0xFFFFC660)

@Composable
internal fun ButterflyPreview(modifier: Modifier) {
    ButterflyScene(modifier.clip(MaterialTheme.shapes.large), flight = null)
}

@Composable
private fun ButterflyScene(modifier: Modifier, flight: Flight?, readFrame: () -> Int = { 0 }) {
    // a11y: game play area, tapping is labelled "Lift butterfly" where it is used
    Canvas(modifier) {
        val beat = readFrame()
        scale(size.width / WORLD_WIDTH, size.height / WORLD_HEIGHT, pivot = Offset.Zero) {
            val width = WORLD_WIDTH
            val height = WORLD_HEIGHT
            val distance = flight?.distance ?: 0f
            val moon = Offset(235f, 105f)
            drawRect(
                Brush.verticalGradient(listOf(Color(0xFF101731), Color(0xFF244753), Color(0xFF101D2C)), endY = height),
                size = Size(width, height)
            )
            drawCircle(Brush.radialGradient(listOf(Moonlight.copy(alpha = 0.23f), Color.Transparent), moon, 90f), 90f, moon)
            drawCircle(Moonlight, 27f, moon)
            drawCircle(Color(0xFFF0C98B).copy(alpha = 0.45f), 5f, moon + Offset(-9f, 8f))
            repeat(38) { index ->
                val star = Offset((index * 131 % 317).toFloat(), (index * 53 % 245).toFloat())
                drawCircle(Moonlight.copy(alpha = 0.28f + index % 4 * 0.14f), 0.6f + index % 3 * 0.35f, star)
            }
            forest(distance * 0.12f, 282f, 46f, Color(0xFF25434D))
            drawRect(Brush.verticalGradient(
                listOf(Color.Transparent, Color(0x355BBCB9), Color.Transparent), startY = 237f, endY = 367f
            ), topLeft = Offset(0f, 237f), size = Size(width, 130f))
            forest(distance * 0.25f, 352f, 62f, Color(0xFF18313C))
            forest(distance * 0.42f, 436f, 77f, Color(0xFF10242F))
            repeat(15) { index ->
                val x = ((index * 73f - distance * 0.34f) % width + width) % width
                val y = 292f + index * 41 % 165 + sin(beat * 0.035f + index) * 5f
                glow(Offset(x, y), 7f, Spark, 0.25f)
                drawCircle(Spark.copy(alpha = 0.55f), 1.2f, Offset(x, y))
            }
            flight?.gates?.forEach { gate ->
                bramble(gate.x, 0f, gate.centre - gate.gap / 2, true, gate.seed)
                val end = gate.centre + gate.gap / 2
                bramble(gate.x, end, height - end, false, gate.seed)
                if (!gate.sparkTaken) {
                    val centre = Offset(gate.x + GATE_WIDTH / 2, gate.centre)
                    glow(centre, 18f, Spark, 0.75f)
                    drawPath(Path().apply {
                        moveTo(centre.x, centre.y - 9f)
                        lineTo(centre.x + 5f, centre.y)
                        lineTo(centre.x, centre.y + 9f)
                        lineTo(centre.x - 5f, centre.y)
                        close()
                    }, Moonlight)
                }
            }
            if (flight != null) drawButterfly(Offset(FLY_X, flight.y), beat)
        }
        if (flight == null) {
            val centre = Offset(size.width * (123f / WORLD_WIDTH), size.height * (216f / WORLD_HEIGHT))
            val previewScale = minOf(size.width / WORLD_WIDTH, size.height / 150f) * 1.4f
            scale(previewScale, pivot = centre) {
                drawButterfly(centre, beat = 2)
            }
        }
    }
}

private fun DrawScope.glow(centre: Offset, radius: Float, color: Color, opacity: Float) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = opacity), Color.Transparent), centre, radius), radius, centre)
}

private fun DrawScope.drawButterfly(centre: Offset, beat: Int) {
    val spread = 0.72f + sin(beat * 0.8f) * 0.26f
    val shimmer = Color(0xFF6ECFFF)
    glow(centre, 22f, shimmer, 0.30f)
    for (index in 1..4) {
        drawCircle(shimmer.copy(alpha = 0.42f / index), 2.8f / index + 0.5f,
            centre + Offset(-index * 8f, sin(beat * 0.14f - index) * 4f))
    }
    translate(centre.x, centre.y) {
        scale(1f, spread, pivot = Offset.Zero) {
            val farWing = Path().apply {
                moveTo(0f, 2f)
                cubicTo(4f, -6f, 1f, -14f, -3f, -16f)
                cubicTo(-7f, -18f, -8f, -9f, -5f, -3f)
                close()
            }
            val lowerWing = Path().apply {
                moveTo(0f, 2f)
                cubicTo(-5f, -5f, -15f, -6f, -16f, 1f)
                cubicTo(-19f, 9f, -10f, 12f, -2f, 6f)
                close()
            }
            val upperWing = Path().apply {
                moveTo(0f, 2f)
                cubicTo(-3f, -10f, -12f, -19f, -16f, -16f)
                cubicTo(-18f, -15f, -14f, -9f, -17f, -6f)
                cubicTo(-20f, 0f, -9f, 4f, 0f, 2f)
                close()
            }
            butterflyWing(farWing, Color(0xFF177BAD), listOf(Offset(-3f, -15f), Offset(-6f, -10f)))
            butterflyWing(lowerWing, Color(0xFF219FC9), listOf(Offset(-16f, 2f), Offset(-13f, 8f), Offset(-7f, 9f)))
            butterflyWing(upperWing, Color(0xFF2BB9EC), listOf(Offset(-15f, -15f), Offset(-16f, -8f), Offset(-16f, -3f)))
        }
        val ink = Color(0xFF101F32)
        drawLine(ink, Offset(-4f, 6f), Offset(5f, -2f), 2.8f)
        drawCircle(ink, 1.8f, Offset(5f, -2f))
        drawLine(ink, Offset(5f, -2f), Offset(8f, -8f), 0.8f)
        drawLine(ink, Offset(5f, -2f), Offset(11f, -5f), 0.8f)
    }
}

private fun DrawScope.butterflyWing(outline: Path, blue: Color, veins: List<Offset>) {
    val rim = Color(0xFF132942)
    drawPath(outline, Brush.radialGradient(listOf(Color(0xFF6ED7FD), blue, rim), Offset(-7f, -2f), 13f))
    clipPath(outline) {
        veins.forEach { tip -> drawLine(rim.copy(alpha = 0.55f), Offset.Zero, tip, 0.65f) }
    }
    drawPath(outline, rim, style = Stroke(1.3f))
}

private fun DrawScope.forest(offset: Float, base: Float, spacing: Float, color: Color) {
    val first = (offset / spacing).toInt()
    for (i in first - 1..first + (WORLD_WIDTH / spacing).toInt() + 2) {
        val x = i * spacing - offset
        val crown = base - 93f - abs(i * 37 % 104)
        drawPath(Path().apply {
            moveTo(x, crown)
            for (tier in 1..3) {
                val y = crown + tier * 34f
                lineTo(x + tier * 9f, y)
                lineTo(x + tier * 5f, y - 5f)
            }
            lineTo(x + 5f, base)
            lineTo(x + 6f, WORLD_HEIGHT)
            lineTo(x - 6f, WORLD_HEIGHT)
            lineTo(x - 5f, base)
            for (tier in 3 downTo 1) {
                val y = crown + tier * 34f
                lineTo(x - tier * 5f, y - 5f)
                lineTo(x - tier * 9f, y)
            }
            close()
        }, color)
    }
}

private fun DrawScope.bramble(x: Float, y: Float, length: Float, hangs: Boolean, seed: Int) {
    val tip = if (hangs) y + length else y
    val root = if (hangs) y else y + length
    val direction = if (hangs) 1f else -1f
    val bark = Path().apply {
        moveTo(x, root)
        lineTo(x, tip - direction * 15)
        lineTo(x + 9f, tip - direction * 7)
        lineTo(x + 17f, tip)
        lineTo(x + 23f, tip - direction * 10)
        lineTo(x + 32f, tip - direction * 3)
        lineTo(x + GATE_WIDTH, tip - direction * 14)
        lineTo(x + GATE_WIDTH, root)
        close()
    }
    drawPath(bark, Brush.horizontalGradient(
        listOf(Color(0xFF211B2C), Color(0xFF513748), Color(0xFF362737), Color(0xFF1D192A)),
        startX = x, endX = x + GATE_WIDTH
    ))
    clipPath(bark) {
        repeat(7) { index ->
            val grooveX = x + 3f + index * 5.6f
            val bend = 2f + (seed + index) % 3
            val groove = Path().apply {
                moveTo(grooveX, root)
                cubicTo(grooveX + bend, root + (tip - root) * 0.38f,
                    grooveX - bend, root + (tip - root) * 0.68f, grooveX + 1f, tip)
            }
            drawPath(groove, Color(0xFF171627).copy(alpha = 0.63f), style = Stroke(if (index % 2 == 0) 1.7f else 0.9f))
        }
        if (length > 56f) {
            val knot = Offset(x + 11f + seed % 4 * 4f, root + (tip - root) * 0.53f)
            drawOval(Color(0xFF272032), knot - Offset(3f, 8f), Size(6f, 16f), style = Stroke(1.1f))
            drawOval(Color(0xFF1C1929), knot - Offset(1.1f, 4f), Size(2.2f, 8f))
        }
    }
}
