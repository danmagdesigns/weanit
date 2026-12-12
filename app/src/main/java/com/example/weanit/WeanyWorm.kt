package com.example.weanit

import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.random.Random

internal const val WORM_GRID = 20
internal enum class WormSpeed(val label: String, val stepMillis: Long, val points: Int) {
    SLOW("Slow", 295L, 1),
    MEDIUM("Med", 220L, 2),
    FAST("Fast", 155L, 3)
}

internal data class WormCell(val x: Int, val y: Int)
internal enum class WormDirection(val dx: Int, val dy: Int, val arrow: String, val angle: Float) {
    UP(0, -1, "\u2191", -90f),
    DOWN(0, 1, "\u2193", 90f),
    LEFT(-1, 0, "\u2190", 180f),
    RIGHT(1, 0, "\u2192", 0f)
}

internal enum class WormStep { MOVED, ATE, CRASHED, COMPLETE }

internal class WormGarden(
    private val random: Random = Random.Default,
    initialBody: List<WormCell> = listOf(WormCell(8, 10), WormCell(7, 10), WormCell(6, 10)),
    initialFood: WormCell? = null,
    val speed: WormSpeed = WormSpeed.MEDIUM
) {
    private val segments = ArrayDeque(initialBody)
    val body: List<WormCell> get() = segments
    var direction = WormDirection.RIGHT
        private set
    private val turns = ArrayDeque<WormDirection>(2)
    var food = initialFood ?: placeFood()
        private set
    var foodEaten = 0
        private set
    val score get() = foodEaten * speed.points
    var over = false
        private set

    fun turn(next: WormDirection): Boolean {
        val last = turns.lastOrNull() ?: direction
        if (over || turns.size >= 2 || next == last || next.dx == -last.dx && next.dy == -last.dy) return false
        turns.addLast(next)
        return true
    }

    fun step(): WormStep {
        if (over) return if (food == null) WormStep.COMPLETE else WormStep.CRASHED
        direction = turns.removeFirstOrNull() ?: direction
        val head = segments.first()
        val next = WormCell(head.x + direction.dx, head.y + direction.dy)
        val eating = next == food
        if (next.x !in 0 until WORM_GRID || next.y !in 0 until WORM_GRID ||
            (next in segments && (eating || next != segments.last()))
        ) {
            over = true
            return WormStep.CRASHED
        }
        if (!eating) segments.removeLast()
        segments.addFirst(next)
        if (!eating) return WormStep.MOVED
        foodEaten++
        food = placeFood()
        if (food != null) return WormStep.ATE
        over = true
        return WormStep.COMPLETE
    }

    private fun placeFood(): WormCell? {
        val occupied = segments.toHashSet()
        val empty = (0 until WORM_GRID * WORM_GRID).map { WormCell(it % WORM_GRID, it / WORM_GRID) }
            .filterNot { it in occupied }
        return empty.randomOrNull(random)
    }
}

private enum class WormPhase { READY, RUNNING, PAUSED, CRASHED, COMPLETE }

@Composable
internal fun WeanyWorm(store: CravingGameStore, profile: Profile, back: () -> Unit) {
    var garden by remember { mutableStateOf(WormGarden()) }
    var phase by remember { mutableStateOf(WormPhase.READY) }
    var selectedSpeed by rememberSaveable { mutableStateOf(WormSpeed.MEDIUM) }
    val swallow = remember { Animatable(1f) }
    var frame by remember { mutableIntStateOf(0) }
    val bites = remember(garden, frame) { garden.foodEaten }
    LaunchedEffect(garden, bites) {
        if (bites > 0) {
            swallow.snapTo(0f)
            swallow.animateTo(1f, tween(580, easing = FastOutSlowInEasing))
        } else swallow.snapTo(1f)
    }
    var best by remember { mutableIntStateOf(store.highScore) }
    var bestAtStart by remember { mutableStateOf(store.recordToBeat) }
    var sessionBest by rememberSaveable { mutableIntStateOf(0) }
    var sessionMillis by rememberSaveable { mutableLongStateOf(0L) }
    var checkpointAt by remember { mutableLongStateOf(0L) }
    var rating by rememberSaveable { mutableStateOf(false) }
    val sessionId = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var sound by remember(store) { mutableStateOf(store.wormSoundEnabled) }
    var biteTone by remember { mutableStateOf<ToneGenerator?>(null) }

    DisposableEffect(sound) {
        val tone = if (sound) runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 65) }.getOrNull() else null
        biteTone = tone
        onDispose { tone?.release() }
    }

    val context = LocalContext.current
    val vibrator = rememberAppVibrator()
    DisposableEffect(phase) {
        val gameOver = if (phase == WormPhase.CRASHED && sound) {
            MediaPlayer.create(context, R.raw.worm_game_over)?.apply {
                setVolume(.72f, .72f)
                start()
            }
        } else null
        onDispose { gameOver?.release() }
    }

    fun checkpoint(keepRunning: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val millis = if (checkpointAt > 0) now - checkpointAt else 0
        checkpointAt = if (keepRunning) now else 0L
        sessionMillis += millis
        sessionBest = maxOf(sessionBest, garden.score)
        if (millis > 0 || sessionBest > best) store.savePlay(sessionBest, millis, profile.habit)
        best = store.highScore
    }

    fun pause() {
        if (phase != WormPhase.RUNNING) return
        checkpoint()
        phase = WormPhase.PAUSED
    }

    fun leave() {
        pause()
        if (sessionMillis > 0) rating = true else back()
    }

    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) pause()
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            if (checkpointAt > 0) checkpoint()
        }
    }

    LaunchedEffect(phase, garden) {
        if (phase != WormPhase.RUNNING) return@LaunchedEffect
        checkpointAt = SystemClock.elapsedRealtime()
        while (phase == WormPhase.RUNNING) {
            delay(garden.speed.stepMillis)
            if (phase != WormPhase.RUNNING) break
            val step = garden.step()
            frame++
            if (step == WormStep.ATE || step == WormStep.COMPLETE) {
                vibrator.pulse(35)
                biteTone?.startTone(ToneGenerator.TONE_PROP_BEEP, 85)
            }
            if (step == WormStep.CRASHED || step == WormStep.COMPLETE) {
                if (step == WormStep.CRASHED) vibrator.pulse(145)
                checkpoint()
                store.markRunCompleted()
                phase = if (step == WormStep.COMPLETE) WormPhase.COMPLETE else WormPhase.CRASHED
            } else if (garden.score > best || SystemClock.elapsedRealtime() - checkpointAt >= 5000) {
                checkpoint(keepRunning = true)
            }
        }
    }

    BackHandler { leave() }
    val score = remember(garden, frame) { garden.score }
    val running = phase == WormPhase.RUNNING
    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Weany Worm", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { sound = !sound; store.wormSoundEnabled = sound }) {
                Text(if (sound) "Mute" else "Unmute")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Food $bites")
            Text("Score $score")
            Text("Best $best")
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val board = minOf(maxWidth, maxHeight)
            WormBoard(Modifier.size(board).clip(MaterialTheme.shapes.medium), garden, swallow = { swallow.value }) { frame }
            if (!running) Surface(
                Modifier.widthIn(max = 250.dp).padding(8.dp),
                shape = MaterialTheme.shapes.large,
                color = Color(0xF02C382E),
                contentColor = Color(0xFFFFF0D0)
            ) {
                Column(
                    Modifier.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (phase == WormPhase.CRASHED || phase == WormPhase.COMPLETE) {
                        GameRecordCelebration(score, bestAtStart, soundEnabled = sound, soundDelayMillis = 650L)
                    }
                    if (phase == WormPhase.CRASHED) {
                        GameOverHeading()
                        GameResultScore("$score points")
                    } else CenteredHeading(when (phase) {
                        WormPhase.READY -> "Into the garden"
                        WormPhase.PAUSED -> "Paused"
                        WormPhase.COMPLETE -> "Garden cleared!"
                        else -> ""
                    }, MaterialTheme.typography.titleLarge)
                    if (phase == WormPhase.READY) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            WormSpeed.entries.forEach { speed ->
                                FilterChip(
                                    modifier = Modifier.weight(1f),
                                    selected = selectedSpeed == speed,
                                    onClick = { selectedSpeed = speed },
                                    label = { Text(speed.label, maxLines = 1) }
                                )
                            }
                        }
                        Body("${selectedSpeed.points} ${if (selectedSpeed.points == 1) "point" else "points"} per berry")
                        Text("Use the arrows to steer. Avoid the walls and your body.",
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                    Primary(when (phase) {
                        WormPhase.READY -> "Start game"
                        WormPhase.PAUSED -> "Resume"
                        else -> "Play again"
                    }) {
                        if (phase != WormPhase.PAUSED) {
                            bestAtStart = store.recordToBeat
                            garden = WormGarden(speed = selectedSpeed)
                        }
                        phase = WormPhase.RUNNING
                    }
                    if (phase == WormPhase.CRASHED || phase == WormPhase.COMPLETE) {
                        TextButton(onClick = { phase = WormPhase.READY }) { Text("Change speed") }
                    }
                }
            }
        }
        if (running) {
            WormArrow(WormDirection.UP) { garden.turn(WormDirection.UP) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WormArrow(WormDirection.LEFT) { garden.turn(WormDirection.LEFT) }
                WormArrow(WormDirection.DOWN) { garden.turn(WormDirection.DOWN) }
                WormArrow(WormDirection.RIGHT) { garden.turn(WormDirection.RIGHT) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (running) TextButton(onClick = ::pause) { Text("Pause") }
            TextButton(onClick = ::leave) { Text("Back to Craving") }
        }
    }
    if (rating) GameUrgeRating(
        dismiss = { rating = false },
        skip = back,
        save = { value ->
            store.saveCheckIn(sessionId, GameCheckIn(
                System.currentTimeMillis(), profile.habitName, value, sessionMillis, sessionBest, CravingGame.WORM
            ))
            back()
        }
    )
}

@Composable
private fun WormArrow(direction: WormDirection, action: () -> Unit) {
    FilledTonalButton(
        onClick = action, modifier = Modifier.size(width = 58.dp, height = 48.dp)
            .semantics { contentDescription = "Move " + direction.name.lowercase() },
        contentPadding = PaddingValues(0.dp)
    ) { Text(direction.arrow, style = MaterialTheme.typography.titleLarge) }
}

@Composable
internal fun WeanyWormPreview(modifier: Modifier) {
    val garden = remember {
        WormGarden(initialBody = listOf(WormCell(12, 9), WormCell(11, 9), WormCell(10, 9),
            WormCell(9, 9), WormCell(8, 9), WormCell(8, 10), WormCell(8, 11), WormCell(7, 11)),
            initialFood = WormCell(14, 10))
    }
    WormBoard(modifier.clip(MaterialTheme.shapes.medium), garden, preview = true) { 0 }
}

@Composable
private fun WormBoard(
    modifier: Modifier, garden: WormGarden, preview: Boolean = false,
    swallow: () -> Float = { 1f }, frame: () -> Int
) {
    // a11y: game play area, the direction buttons have spoken names
    Canvas(modifier) {
        val tick = frame()
        val cell = if (preview) size.width / WORM_GRID else size.minDimension / WORM_GRID
        if (cell <= 0f) return@Canvas
        val extent = cell * WORM_GRID
        val origin = Offset((size.width - extent) * .5f, (size.height - extent) * .5f)
        fun centre(point: WormCell) = origin + Offset((point.x + .5f) * cell, (point.y + .5f) * cell)
        val moss = Color(0xFF3D583F)
        val lightMoss = Color(0xFF475F43)
        for (y in 0 until WORM_GRID) for (x in 0 until WORM_GRID) {
            val dirt = if ((x + y) % 2 == 0) moss else lightMoss
            val corner = origin + Offset(x * cell, y * cell)
            drawRect(dirt, corner, Size(cell, cell))
            if ((x * 17 + y * 23) % 13 == 0) {
                drawCircle(Color(0xFF809365).copy(alpha = .35f), cell * .085f, corner + Offset(cell * .27f, cell * .30f))
            }
        }
        val rim = Color(0xFFD5BD8C)
        drawRect(rim, origin, Size(extent, extent), style = androidx.compose.ui.graphics.drawscope.Stroke(cell * .12f))
        garden.food?.let { berry(centre(it), cell) }
        val centres = garden.body.map(::centre)
        val spine = Path().apply {
            moveTo(centres.first().x, centres.first().y)
            for (index in 1 until centres.lastIndex) {
                val joint = centres[index]
                val midpoint = (joint + centres[index + 1]) / 2f
                quadraticTo(joint.x, joint.y, midpoint.x, midpoint.y)
            }
            lineTo(centres.last().x, centres.last().y)
        }
        val skin = Color(0xFFE99982)
        val outline = Color(0xFFAD6258)
        val length = PathMeasure().apply { setPath(spine, false) }
        val progress = swallow()
        val travel = (length.length / cell - .8f).coerceIn(0f, 2.6f)
        val bulgeDistance = cell * (.60f + progress * travel)
        val bulgeAmount = if (bulgeDistance < length.length) {
            kotlin.math.sin(progress * Math.PI).toFloat().coerceAtLeast(0f) * cell * .16f
        } else 0f
        val bulge = if (bulgeAmount > 0f) length.getPosition(bulgeDistance) else Offset.Zero
        drawPath(spine, outline, style = androidx.compose.ui.graphics.drawscope.Stroke(
            cell * .83f, cap = StrokeCap.Round, join = StrokeJoin.Round
        ))
        if (bulgeAmount > 0f) drawCircle(outline, cell * .415f + bulgeAmount, bulge)
        drawPath(spine, skin, style = androidx.compose.ui.graphics.drawscope.Stroke(
            cell * .70f, cap = StrokeCap.Round, join = StrokeJoin.Round
        ))
        if (bulgeAmount > 0f) drawCircle(skin, cell * .35f + bulgeAmount, bulge)
        var band = cell * .75f
        while (band < length.length - cell * .20f) {
            val at = length.getPosition(band)
            val tangent = length.getTangent(band)
            val normal = Offset(-tangent.y, tangent.x)
            val width = cell * .34f + bulgeAmount *
                (1f - kotlin.math.abs(band - bulgeDistance) / (cell * .41f)).coerceIn(0f, 1f)
            drawPath(Path().apply {
                val from = at - normal * width
                val to = at + normal * width
                val bend = at + tangent * (cell * .16f)
                moveTo(from.x, from.y)
                quadraticTo(bend.x, bend.y, to.x, to.y)
            }, outline.copy(alpha = .76f), style = androidx.compose.ui.graphics.drawscope.Stroke(cell * .045f))
            band += cell * .82f
        }
        val head = centres.first()
        val left = garden.direction == WormDirection.LEFT
        val angle = if (left) 0f else garden.direction.angle
        rotate(angle, pivot = head) {
            scale(if (left) -1f else 1f, 1f, pivot = head) {
                drawOval(Color(0xFFFFAA8A), head - Offset(cell * .46f, cell * .43f), Size(cell * .92f, cell * .86f))
                val eye = head + Offset(cell * .17f, -cell * .13f)
                drawCircle(Color(0xFFFFEDCC), cell * .12f, eye)
                drawCircle(Color(0xFF372C31), cell * .063f, eye + Offset(cell * .033f, 0f))
                val grin = head + Offset(cell * .12f, cell * .10f)
                drawArc(Color(0xFF874F48), 6f, 132f, false, grin, Size(cell * .22f, cell * .12f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(cell * .045f))
            }
        }
        if (tick > 0 && garden.over && garden.food != null) {
            drawCircle(Color(0x12000000), cell * .46f, head)
        }
    }
}

private fun DrawScope.berry(centre: Offset, cell: Float) {
    drawCircle(Color(0xFF732F4D), cell * .35f, centre + Offset(cell * .04f, cell * .10f))
    drawCircle(Color(0xFFEF5773), cell * .34f, centre + Offset(0f, cell * .05f))
    drawCircle(Color(0xFFFFA0A7), cell * .09f, centre - Offset(cell * .11f, cell * .02f))
    drawOval(Color(0xFFCAE09A), centre - Offset(cell * .10f, cell * .36f), Size(cell * .29f, cell * .14f))
}

