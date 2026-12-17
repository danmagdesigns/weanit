package com.example.weanit

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import java.util.Locale
import kotlin.math.*

private const val BOOST_SECONDS = 3f
private const val METRES_PER_BOOST_TAP = 0.5
private const val START_ANGLE = 15f
private const val FLIGHT_TIME_SCALE = 1.25
private const val GRAVITY = 9.81
private const val LAUNCH_HEIGHT = 6.0
private const val MAX_SPEED = 66.0
private const val POWER_RISE = 0.84f
private const val POWER_CREST = 0.10f
private const val POWER_RELEASE_GRACE_MS = 140L
private const val POWER_CYCLE = POWER_RISE * 2 + POWER_CREST

internal class PenguinTrajectory(angle: Double, power: Float, boostTaps: Int = 0) {
    private val radians = Math.toRadians(angle)
    private val speed = MAX_SPEED * power.coerceIn(0.0f, 1.0f)
    private val vertical = speed * sin(radians)
    val airtime = (vertical + sqrt(vertical * vertical + 2 * GRAVITY * LAUNCH_HEIGHT)) / GRAVITY
    val boostDistance = boostTaps.coerceAtLeast(0) * METRES_PER_BOOST_TAP
    val horizontal = speed * cos(radians) + boostDistance / airtime
    val distance = horizontal * airtime
    val apex = vertical / GRAVITY
    val apexSeconds = apex / FLIGHT_TIME_SCALE
    val displayDuration = airtime / FLIGHT_TIME_SCALE

    fun flightTimeAt(seconds: Double): Double =
        (seconds * FLIGHT_TIME_SCALE).coerceIn(0.0, airtime)

    fun animatedPitch(seconds: Double): Float {
        if (seconds < apexSeconds) return pitch(flightTimeAt(seconds))
        val descent = ((seconds - apexSeconds) / (displayDuration - apexSeconds)).coerceIn(0.0, 1.0)
        return (90 * descent.pow(1.5)).toFloat()
    }

    fun height(time: Double): Double = (LAUNCH_HEIGHT + vertical * time - 0.5 * GRAVITY * time * time).coerceAtLeast(0.0)
    private fun pitch(time: Double): Float = Math.toDegrees(atan2(GRAVITY * time - vertical, horizontal)).toFloat()

    companion object {
        val bestAngle = Math.toDegrees(atan2(MAX_SPEED, sqrt(MAX_SPEED * MAX_SPEED + 2 * GRAVITY * LAUNCH_HEIGHT)))
        val maxDistance = PenguinTrajectory(bestAngle, 1f).distance
        val maxScore = (maxDistance * 100).roundToInt()
    }
}

internal fun penguinDragAngle(angle: Float, verticalDragDp: Float): Float =
    (angle - verticalDragDp * 0.15f).coerceIn(START_ANGLE, 75f)

internal fun penguinStepAngle(angle: Float, hundredths: Int): Float =
    ((angle * 100).roundToInt() + hundredths).coerceIn(1500, 7500) / 100f

internal fun penguinPower(seconds: Float): Float {
    val phase = seconds.coerceAtLeast(0f) % POWER_CYCLE
    return when {
        phase < POWER_RISE -> phase / POWER_RISE
        phase <= POWER_RISE + POWER_CREST -> 1f
        else -> ((POWER_CYCLE - phase) / POWER_RISE).coerceIn(0f, 1f)
    }
}

internal fun qualifiesForPenguinBoost(power: Float, lastFullAt: Long?, now: Long): Boolean =
    power == 1f || lastFullAt?.let { now - it in 0..POWER_RELEASE_GRACE_MS } == true

internal fun penguinDistance(centimetres: Int): String =
    String.format(Locale.UK, "%.2fm", centimetres / 100.0)

private enum class FlingStage { AIM, POWER, BOOST, FLIGHT, LANDING, RESULTS }

@Composable
internal fun PenguinFling(store: CravingGameStore, profile: Profile, back: () -> Unit) {
    var stage by remember { mutableStateOf(FlingStage.AIM) }
    var aim by rememberSaveable { mutableFloatStateOf(START_ANGLE) }
    var power by remember { mutableFloatStateOf(0f) }
    var lastFullPowerAt by remember { mutableStateOf<Long?>(null) }
    var elapsed by remember { mutableFloatStateOf(0f) }
    var trajectory by remember { mutableStateOf<PenguinTrajectory?>(null) }
    var boostTaps by remember { mutableIntStateOf(0) }
    var perfect by remember { mutableStateOf(false) }
    var bestAtStart by remember { mutableStateOf(store.recordToBeat) }
    var best by remember { mutableIntStateOf(store.highScore) }
    var sessionMillis by rememberSaveable { mutableLongStateOf(0L) }
    var sessionBest by rememberSaveable { mutableIntStateOf(0) }
    var rating by rememberSaveable { mutableStateOf(false) }
    val sessionId = rememberSaveable { java.util.UUID.randomUUID().toString() }
    var checkpointAt by remember { mutableLongStateOf(0L) }
    var foreground by remember { mutableStateOf(true) }
    var sound by remember { mutableStateOf(store.penguinSoundEnabled) }
    val context = LocalContext.current
    val vibrator = rememberAppVibrator()
    var audio by remember { mutableStateOf<PenguinAudio?>(null) }
    val active = stage == FlingStage.POWER || stage == FlingStage.BOOST ||
        stage == FlingStage.FLIGHT || stage == FlingStage.LANDING

    fun checkpoint(keepTiming: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val millis = if (checkpointAt > 0) now - checkpointAt else 0L
        checkpointAt = if (keepTiming) now else 0L
        sessionMillis += millis
        if (millis > 0 || sessionBest > best) store.savePlay(sessionBest, millis, profile.habit)
        best = store.highScore
    }

    fun leave() {
        checkpoint(false)
        if (sessionMillis > 0) rating = true else back()
    }

    val lifecycle = LocalView.current.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                checkpoint(false)
                foreground = false
            }
            if (event == Lifecycle.Event.ON_RESUME) foreground = true
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            if (checkpointAt > 0) checkpoint(false)
        }
    }
    DisposableEffect(context, sound) {
        val effect = if (sound) PenguinAudio(context) else null
        audio = effect
        onDispose { effect?.release() }
    }

    fun launch() {
        val angle = (aim * 100).roundToInt() / 100.0
        val optimum = round(PenguinTrajectory.bestAngle * 100) / 100
        val onTarget = abs(angle - optimum) < 0.001
        bestAtStart = store.recordToBeat
        perfect = onTarget && power == 1f
        trajectory = PenguinTrajectory(if (onTarget) PenguinTrajectory.bestAngle else angle, power, boostTaps)
        elapsed = 0f
        stage = FlingStage.FLIGHT
        audio?.fling()
    }

    fun acceptPower() {
        if (stage != FlingStage.POWER || rating) return
        if (qualifiesForPenguinBoost(power, lastFullPowerAt, SystemClock.elapsedRealtime())) {
            power = 1f
            elapsed = 0f
            boostTaps = 0
            stage = FlingStage.BOOST
        } else launch()
    }

    fun boost() {
        if (stage == FlingStage.BOOST && !rating && foreground && elapsed < BOOST_SECONDS) {
            boostTaps++
            audio?.boost(boostTaps)
        }
    }

    LaunchedEffect(stage, foreground, rating) {
        if (!active || !foreground || rating) return@LaunchedEffect
        if (checkpointAt == 0L) checkpointAt = SystemClock.elapsedRealtime()
        var previous = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val delta = ((now - previous) / 1_000_000_000f).coerceAtLeast(0f)
                previous = now
                elapsed += if (stage == FlingStage.BOOST) delta else delta.coerceAtMost(.05f)
                when (stage) {
                    FlingStage.POWER -> {
                        power = penguinPower(elapsed)
                        if (power == 1f) lastFullPowerAt = SystemClock.elapsedRealtime()
                    }
                    FlingStage.BOOST -> if (elapsed >= BOOST_SECONDS) launch()
                    FlingStage.FLIGHT -> {
                        val shot = requireNotNull(trajectory)
                        if (elapsed >= shot.displayDuration) {
                            val distanceScore = (shot.distance * 100).roundToInt()
                            sessionBest = maxOf(sessionBest, distanceScore)
                            elapsed = 0f
                            vibrator.pulse(150)
                            audio?.splat()
                            stage = FlingStage.LANDING
                        }
                    }
                    FlingStage.LANDING -> if (elapsed >= 0.7f) {
                        checkpoint(false)
                        store.markRunCompleted()
                        stage = FlingStage.RESULTS
                    }
                    else -> Unit
                }
                if (checkpointAt > 0 && SystemClock.elapsedRealtime() - checkpointAt >= 5000) checkpoint(true)
            }
        }
    }

    BackHandler { leave() }
    val shot = trajectory
    val final = stage == FlingStage.RESULTS || stage == FlingStage.LANDING
    val flightTime = when {
        final -> shot?.airtime ?: 0.0
        stage == FlingStage.FLIGHT -> shot?.flightTimeAt(elapsed.toDouble()) ?: 0.0
        else -> 0.0
    }
    val position = (shot?.horizontal ?: 0.0) * flightTime
    val height = shot?.height(flightTime) ?: LAUNCH_HEIGHT
    val pitch = if (stage == FlingStage.FLIGHT) shot?.animatedPitch(elapsed.toDouble()) ?: -aim else -aim
    Column(
        Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Penguin Fling", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = {
                sound = !sound
                store.penguinSoundEnabled = sound
            }, modifier = Modifier.semantics { contentDescription = if (sound) "Mute Penguin Fling" else "Unmute Penguin Fling" }) {
                PenguinSpeaker(sound, MaterialTheme.colorScheme.onSurface)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FlingStat("DISTANCE", penguinDistance((position * 100).roundToInt()), Modifier.weight(1f))
            FlingStat("BEST", penguinDistance(best), Modifier.weight(1f))
        }
        val launchOnTap = when (stage) {
            FlingStage.POWER -> Modifier.clickable(
                interactionSource = null, indication = null, onClickLabel = "Fling Penny", onClick = ::acceptPower
            )
            FlingStage.BOOST -> Modifier.clickable(
                interactionSource = null, indication = null, onClickLabel = "Add boost", onClick = ::boost
            )
            else -> Modifier
        }
        if (stage == FlingStage.RESULTS) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                GameRecordCelebration(
                    (position * 100).roundToInt(), bestAtStart, soundEnabled = sound, backed = true
                )
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(MaterialTheme.shapes.large).then(launchOnTap)) {
            // a11y: game play area, aiming is drag only
            val aiming = if (stage == FlingStage.AIM) Modifier.pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    aim = penguinDragAngle(aim, dragAmount.y / density)
                    change.consume()
                }
            } else Modifier
            SnowCourse(
                Modifier.fillMaxSize().then(aiming), position.toFloat(), height.toFloat(), pitch,
                if (stage == FlingStage.FLIGHT || stage == FlingStage.LANDING || stage == FlingStage.BOOST) elapsed else 0f,
                final, stage == FlingStage.LANDING, stage == FlingStage.AIM, stage == FlingStage.FLIGHT, aim,
                shot?.let { (it.distance * 100).roundToInt() }, shot?.let { it.height(it.apex).toFloat() } ?: 0f,
                boostWind = boostTaps > 0 && (stage == FlingStage.FLIGHT || stage == FlingStage.BOOST)
            )
            when (stage) {
                FlingStage.POWER -> PowerRing(power, Modifier.align(Alignment.Center).size(130.dp))
                FlingStage.BOOST -> BoostPrompt(
                    secondsLeft = (BOOST_SECONDS - elapsed).coerceAtLeast(0f),
                    modifier = Modifier.align(Alignment.Center).padding(8.dp)
                )
                else -> Unit
            }
        }
        when (stage) {
            FlingStage.AIM -> {
                CenteredHeading("Drag up or down to aim", MaterialTheme.typography.titleMedium)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { aim = penguinStepAngle(aim, -1) }, enabled = aim > START_ANGLE) {
                        Text("−0.01°")
                    }
                    Text(String.format(Locale.UK, "%.2f°", aim))
                    TextButton(onClick = { aim = penguinStepAngle(aim, 1) }, enabled = aim < 75f) {
                        Text("+0.01°")
                    }
                }
                Primary("Set angle") {
                    elapsed = 0f
                    power = 0f
                    lastFullPowerAt = null
                    stage = FlingStage.POWER
                }
            }
            FlingStage.POWER -> {
                CenteredHeading("Tap at full power", MaterialTheme.typography.titleMedium)
                Primary("Fling Penny", ::acceptPower)
            }
            FlingStage.BOOST -> {
                val remaining = (BOOST_SECONDS - elapsed).coerceAtLeast(0f)
                val extra = (boostTaps * METRES_PER_BOOST_TAP * 100).roundToInt()
                CenteredHeading(
                    "Bonus distance +" + penguinDistance(extra),
                    MaterialTheme.typography.titleMedium
                )
                LinearProgressIndicator(progress = { remaining / BOOST_SECONDS }, modifier = Modifier.fillMaxWidth())
                Primary("Fling Penny", ::boost)
            }
            FlingStage.FLIGHT -> CenteredHeading("Go, Penny!", MaterialTheme.typography.titleMedium)
            FlingStage.LANDING -> CenteredHeading("Splat!", MaterialTheme.typography.titleMedium)
            FlingStage.RESULTS -> {
                GameOverHeading()
                if (perfect) Body("Perfect launch!")
                GameResultScore(penguinDistance((position * 100).roundToInt()))
                shot?.boostDistance?.takeIf { it > 0 }?.let {
                    Body("Boost added +" + penguinDistance((it * 100).roundToInt()))
                }
                Primary("Play again") {
                    boostTaps = 0
                    aim = START_ANGLE
                    trajectory = null
                    elapsed = 0f
                    stage = FlingStage.AIM
                }
            }
        }
        Secondary("Back to Craving", ::leave)
    }
    if (rating) GameUrgeRating(
        dismiss = { rating = false },
        skip = back,
        save = { value ->
            store.saveCheckIn(sessionId, GameCheckIn(
                System.currentTimeMillis(), profile.habitName, value, sessionMillis, sessionBest, CravingGame.PENGUIN
            ))
            back()
        }
    )
}

@Composable
private fun FlingStat(label: String, value: String, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = Color(0xFF143750), contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(label, color = Color(0xFFA7D9F4), style = MaterialTheme.typography.labelSmall)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun BoostPrompt(secondsLeft: Float, modifier: Modifier) {
    Box(modifier.clip(MaterialTheme.shapes.large).background(Color(0xF215374F))) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            PowerRing(1f, Modifier.size(108.dp))
            Text("Tap as fast as you can for boost", color = Color.White, style = MaterialTheme.typography.titleMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(String.format(Locale.UK, "%.1fs", secondsLeft), color = Color(0xFFFFD368),
                style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
private fun PowerRing(power: Float, modifier: Modifier) {
    Box(modifier.clip(MaterialTheme.shapes.extraLarge),
        contentAlignment = Alignment.Center) {
        // a11y: decorative
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension * 0.44f
            val origin = center - Offset(radius, radius)
            val diameter = Size(radius * 2, radius * 2)
            drawCircle(Color(0xEF15374F))
            drawCircle(Color(0xFF456A83), radius, style = Stroke(size.width * .072f))
            drawArc(Color(0xFFFFD368), -90f, -360f * power, false, origin, diameter,
                style = Stroke(size.width * .075f, cap = StrokeCap.Round))
        }
        Text("${(power * 100).toInt()}%", color = Color.White, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun PenguinSpeaker(enabled: Boolean, tint: Color) {
    // a11y: decorative, the button has a spoken name
    Canvas(Modifier.size(22.dp)) {
        val s = size.width / 24f
        drawPath(Path().apply {
            moveTo(2*s,9*s); lineTo(6*s,9*s); lineTo(12*s,4*s)
            lineTo(12*s,20*s); lineTo(6*s,15*s); lineTo(2*s,15*s); close()
        }, tint)
        if (enabled) {
            drawArc(tint, -60f, 120f, false, Offset(4*s, 4*s), Size(16*s, 16*s), style = Stroke(1.5f*s))
            drawArc(tint, -55f, 110f, false, Offset(1*s, 1*s), Size(22*s, 22*s), style = Stroke(1.5f*s))
        } else {
            drawLine(tint, Offset(15*s,9*s), Offset(22*s,16*s), 1.7f*s)
            drawLine(tint, Offset(22*s,9*s), Offset(15*s,16*s), 1.7f*s)
        }
    }
}

private class PenguinAudio(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(2)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val launch = pool.load(context, R.raw.penguin_fling, 1)
    private val landing = pool.load(context, R.raw.penguin_splat, 1)
    private val charge = pool.load(context, R.raw.penguin_boost, 1)

    fun boost(taps: Int) {
        val pitch = (.78f + taps * .035f).coerceAtMost(2f)
        pool.play(charge, .56f, .56f, 1, 0, pitch)
    }

    fun fling() { pool.play(launch, .75f, .75f, 1, 0, 1f) }
    fun splat() { pool.play(landing, .75f, .75f, 1, 0, 1f) }
    fun release() = pool.release()
}

