package com.example.weanit

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlin.math.*
import kotlin.random.Random

internal const val NIGHT_SHIFT_VIEW_DISTANCE = 120f
internal const val NIGHT_SHIFT_PLAYER_DEPTH = -3.25f
private const val INITIAL_SPEED = 17f
private const val SPEED_STEP = 7f
private const val MAX_SPEED_STEPS = 6

internal fun nightShiftSpeed(seconds: Float): Float {
    val steps = (seconds.coerceAtLeast(0f) / 30f).toInt().coerceAtMost(MAX_SPEED_STEPS)
    return INITIAL_SPEED + steps * SPEED_STEP
}

internal data class NightTraffic(
    val lane: Int,
    var depth: Float,
    val paint: Int,
    var passed: Boolean = false
)

internal class NightDrive(private val random: Random = Random.Default) {
    val traffic = mutableListOf<NightTraffic>()
    var targetLane = 1
        private set
    var playerLane = 1f
        private set
    var metres = 0f
        private set
    var score = 0
        private set
    var multiplier = 1
        private set
    var crashed = false
        private set
    var nearMissSeconds = 0f
        private set
    private var sinceWave = 0f
    private var time = 0f
    private var streak = 0
    private var nextWave = 12f
    val speed get() = nightShiftSpeed(time)
    val speedProgress get() = (speed - INITIAL_SPEED) / (SPEED_STEP * MAX_SPEED_STEPS)

    fun steer(direction: Int): Boolean {
        if (crashed || abs(direction) != 1) return false
        val next = (targetLane + direction).coerceIn(0, 2)
        if (next == targetLane) return false
        targetLane = next
        return true
    }

    fun update(dt: Float) {
        if (crashed || dt <= 0f) return
        time += dt
        val advance = speed * dt
        metres += advance
        sinceWave += advance
        nearMissSeconds = (nearMissSeconds - dt).coerceAtLeast(0f)
        val oldLane = playerLane
        val delta = targetLane - playerLane
        playerLane += delta.coerceIn(-dt * 4.6f, dt * 4.6f)

        for (car in traffic) {
            val oldDepth = car.depth
            car.depth -= advance
            if (car.passed || car.depth > NIGHT_SHIFT_PLAYER_DEPTH) continue
            val atBumper = ((oldDepth - NIGHT_SHIFT_PLAYER_DEPTH) / advance).coerceIn(0f, 1f)
            val gap = abs(oldLane + (playerLane - oldLane) * atBumper - car.lane)
            if (gap < .63f) {
                car.depth = NIGHT_SHIFT_PLAYER_DEPTH
                crashed = true
                return
            }
            car.passed = true
            if (gap <= .91f) {
                streak++
                multiplier = (1 + streak).coerceAtMost(5)
                score += 40 * multiplier
                nearMissSeconds = .85f
            } else if (nearMissSeconds == 0f) {
                streak = 0
                multiplier = 1
            }
            score += 10
        }
        traffic.removeAll { it.depth < -10f }
        if (sinceWave >= nextWave) {
            sinceWave -= nextWave
            val occupied = if (time > 10f && random.nextFloat() < .42f) 2 else 1
            (0..2).shuffled(random).take(occupied).forEach { lane ->
                traffic.add(NightTraffic(lane, NIGHT_SHIFT_VIEW_DISTANCE, random.nextInt(4)))
            }
            nextWave = maxOf(36f, speed * 1.55f) + random.nextFloat() * 9f
        }
    }
}

private enum class DrivePhase { READY, RUNNING, PAUSED, CRASHED }

@Composable
internal fun NightShift(store: CravingGameStore, profile: Profile, back: () -> Unit) {
    var drive by remember { mutableStateOf(NightDrive()) }
    var phase by remember { mutableStateOf(DrivePhase.READY) }
    var frame by remember { mutableIntStateOf(0) }
    var wheelDrag by remember { mutableFloatStateOf(0f) }
    var best by remember { mutableIntStateOf(store.highScore) }
    var sessionMillis by rememberSaveable { mutableLongStateOf(0L) }
    var bestAtStart by remember { mutableStateOf(store.recordToBeat) }
    var sessionBest by rememberSaveable { mutableIntStateOf(0) }
    var checkpointAt by remember { mutableLongStateOf(0L) }
    val context = LocalContext.current
    val vibrator = rememberAppVibrator()
    var sound by remember(store) { mutableStateOf(store.nightSoundEnabled) }
    var audio by remember { mutableStateOf<NightShiftAudio?>(null) }
    DisposableEffect(context, sound) {
        val effects = if (sound) NightShiftAudio(context) else null
        audio = effects
        onDispose { effects?.release() }
    }
    var rating by rememberSaveable { mutableStateOf(false) }
    val sessionId = rememberSaveable { java.util.UUID.randomUUID().toString() }

    fun checkpoint(continueTiming: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val millis = if (checkpointAt > 0) now - checkpointAt else 0L
        sessionMillis += millis
        checkpointAt = if (continueTiming) now else 0L
        sessionBest = maxOf(sessionBest, drive.score)
        if (millis > 0L || sessionBest > best) store.savePlay(sessionBest, millis, profile.habit)
        best = store.highScore
    }

    fun pause() {
        if (phase != DrivePhase.RUNNING) return
        checkpoint()
        wheelDrag = 0f
        phase = DrivePhase.PAUSED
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
    LaunchedEffect(phase) {
        if (phase != DrivePhase.RUNNING) return@LaunchedEffect
        checkpointAt = SystemClock.elapsedRealtime()
        var previous = withFrameNanos { it }
        while (phase == DrivePhase.RUNNING) {
            withFrameNanos { now ->
                val dt = ((now - previous) / 1_000_000_000f).coerceIn(0f, .034f)
                previous = now
                val pastScore = drive.score
                drive.update(dt)
                frame++
                if (drive.crashed) {
                    vibrator.pulse(310, amplitude = 255)
                    audio?.crash()
                    checkpoint()
                    wheelDrag = 0f
                    store.markRunCompleted()
                    phase = DrivePhase.CRASHED
                } else if (SystemClock.elapsedRealtime() - checkpointAt >= 5000 ||
                    drive.score != pastScore && drive.score > best
                ) checkpoint(continueTiming = true)
            }
        }
    }

    BackHandler { leave() }
    val running = phase == DrivePhase.RUNNING
    val score = remember(drive, frame) { drive.score }
    val multiplier = remember(drive, frame) { drive.multiplier }
    val nearMiss = remember(drive, frame) { drive.nearMissSeconds > 0f }
    val automaticTurn = ((drive.targetLane - drive.playerLane) * 32f).coerceIn(-42f, 42f)
    val wheel by animateFloatAsState(if (wheelDrag != 0f) wheelDrag else automaticTurn, label = "Steering wheel")
    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Night Shift", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            Text("$score pts  |  ×$multiplier", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = {
                sound = !sound
                store.nightSoundEnabled = sound
            }, modifier = Modifier.semantics { contentDescription = if (sound) "Mute Night Shift" else "Unmute Night Shift" }) {
                NightSpeaker(sound, MaterialTheme.colorScheme.onSurface)
            }
        }
        Body("Best $best pts")
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(MaterialTheme.shapes.large),
            contentAlignment = Alignment.Center
        ) {
            val steerInput = if (running) Modifier
                .semantics {
                    contentDescription = "Night Shift windscreen and steering wheel"
                    customActions = listOf(
                        CustomAccessibilityAction("Steer left") { drive.steer(-1) },
                        CustomAccessibilityAction("Steer right") { drive.steer(1) }
                    )
                }
                // a11y: steering has spoken left and right actions in the semantics just above
                .pointerInput(drive) {
                    var drag = 0f
                    var wheelGesture = false
                    var swiped = false
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            wheelGesture = start.y >= size.height * .68f
                            swiped = false
                            drag = 0f
                        },
                        onDragEnd = { wheelDrag = 0f },
                        onDragCancel = { wheelDrag = 0f }
                    ) { change, amount ->
                        if (phase == DrivePhase.RUNNING && (wheelGesture || !swiped)) {
                            change.consume()
                            val threshold = (size.width * if (wheelGesture) .047f else .06f)
                                .coerceAtLeast(10f)
                            if (amount * drag < 0f) drag = 0f
                            drag += amount
                            if (wheelGesture) {
                                wheelDrag = (drag / threshold * 27f).coerceIn(-50f, 50f)
                            }
                            while (abs(drag) >= threshold) {
                                val direction = if (drag < 0f) -1 else 1
                                val moved = drive.steer(direction)
                                if (!wheelGesture) swiped = true
                                if (!moved || swiped) {
                                    drag = 0f
                                    break
                                }
                                drag -= direction * threshold
                            }
                        }
                    }
                } else Modifier
            NightRoad(Modifier.fillMaxSize().then(steerInput), drive, { frame }, { wheel })
            if (running && nearMiss) Surface(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
                color = NightPanel, contentColor = NightAmber,
                shape = MaterialTheme.shapes.medium
            ) { Text("Near miss  ×$multiplier", Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) }
            if (!running) Surface(
                modifier = Modifier.padding(20.dp), color = NightPanel,
                contentColor = NightText, shape = MaterialTheme.shapes.large
            ) {
                Column(
                    Modifier.widthIn(max = 245.dp).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (phase == DrivePhase.CRASHED) {
                        GameRecordCelebration(score, bestAtStart, soundEnabled = sound)
                    }
                    if (phase == DrivePhase.CRASHED) GameOverHeading() else CenteredHeading(when (phase) {
                        DrivePhase.READY -> "Take the wheel"
                        DrivePhase.PAUSED -> "Paused"
                        else -> ""
                    }, MaterialTheme.typography.titleLarge)
                    if (phase == DrivePhase.READY) {
                        Text("Tap the arrows, swipe across the windscreen, or drag the steering wheel to change lanes.",
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text("Chain near misses for bonus points.",
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                    if (phase == DrivePhase.CRASHED) GameResultScore("$score points")
                    Primary(when (phase) {
                        DrivePhase.READY -> "Start driving"
                        DrivePhase.PAUSED -> "Resume"
                        else -> "Drive again"
                    }) {
                        if (phase != DrivePhase.PAUSED) {
                            bestAtStart = store.recordToBeat
                            drive = NightDrive()
                            audio?.start()
                        }
                        phase = DrivePhase.RUNNING
                    }
                }
            }
        }
        if (running) Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = { drive.steer(-1) }, modifier = Modifier.weight(1f)
            ) { Text("\u2190", Modifier.semantics { contentDescription = "Steer left" }, style = MaterialTheme.typography.titleLarge) }
            OutlinedButton(onClick = ::pause, modifier = Modifier.weight(1f)) { Text("Pause") }
            FilledTonalButton(
                onClick = { drive.steer(1) }, modifier = Modifier.weight(1f)
            ) { Text("\u2192", Modifier.semantics { contentDescription = "Steer right" }, style = MaterialTheme.typography.titleLarge) }
        }
        Secondary("Back to Craving", ::leave)
    }
    if (rating) GameUrgeRating(
        dismiss = { rating = false },
        skip = back,
        save = { value ->
            store.saveCheckIn(sessionId, GameCheckIn(
                System.currentTimeMillis(), profile.habitName, value, sessionMillis, sessionBest, CravingGame.NIGHT
            ))
            back()
        }
    )
}


@Composable
private fun NightSpeaker(enabled: Boolean, tint: Color) {
    // a11y: decorative, the button has a spoken name
    Canvas(Modifier.size(22.dp)) {
        val unit = size.width / 24f
        drawPath(Path().apply {
            moveTo(2 * unit, 9 * unit)
            lineTo(6 * unit, 9 * unit)
            lineTo(12 * unit, 4 * unit)
            lineTo(12 * unit, 20 * unit)
            lineTo(6 * unit, 15 * unit)
            lineTo(2 * unit, 15 * unit)
            close()
        }, tint)
        if (enabled) {
            drawArc(tint, -60f, 120f, false, Offset(4 * unit, 4 * unit), Size(16 * unit, 16 * unit), style = Stroke(1.5f * unit))
            drawArc(tint, -55f, 110f, false, Offset(unit, unit), Size(22 * unit, 22 * unit), style = Stroke(1.5f * unit))
        } else {
            drawLine(tint, Offset(15 * unit, 9 * unit), Offset(22 * unit, 16 * unit), 1.7f * unit)
            drawLine(tint, Offset(22 * unit, 9 * unit), Offset(15 * unit, 16 * unit), 1.7f * unit)
        }
    }
}

private class NightShiftAudio(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(2)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private var ignition = 0
    private val impact: Int
    private var ignitionReady = false
    private var waitingForIgnition = false

    init {
        pool.setOnLoadCompleteListener { _, sample, status ->
            if (sample == ignition && status == 0) {
                ignitionReady = true
                if (waitingForIgnition) {
                    waitingForIgnition = false
                    start()
                }
            }
        }
        ignition = pool.load(context, R.raw.night_engine, 1)
        impact = pool.load(context, R.raw.night_crash, 1)
    }

    fun start() {
        if (ignitionReady) pool.play(ignition, .95f, .95f, 1, 0, 1f)
        else waitingForIgnition = true
    }
    fun crash() { pool.play(impact, .75f, .75f, 2, 0, 1f) }
    fun release() {
        waitingForIgnition = false
        pool.setOnLoadCompleteListener(null)
        pool.release()
    }
}
