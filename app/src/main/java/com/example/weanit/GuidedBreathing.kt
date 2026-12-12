package com.example.weanit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner

private const val BREATH_SESSION_MS = 60_000L

private enum class BreathPhase(val durationMs: Long, val title: String, val direction: String = "") {
    INHALE(3_000, "Inhale", "Through your nose"),
    HOLD_FULL(4_000, "Hold"),
    EXHALE(5_000, "Exhale", "Through your mouth");

    companion object {
        private val cycleMs = entries.sumOf { it.durationMs }
        private val starts = entries.runningFold(0L) { start, phase -> start + phase.durationMs }
            .dropLast(1)

        fun at(elapsed: Long): BreathPhase {
            val withinCycle = elapsed % cycleMs
            return entries[starts.indexOfLast { it <= withinCycle }]
        }
    }

    fun elapsedInPhase(elapsed: Long): Long = elapsed % cycleMs - starts[ordinal]
}

@Composable
internal fun GuidedBreathing(saveRating: (Int) -> Unit) {
    var elapsed by rememberSaveable { mutableLongStateOf(0L) }
    var running by remember { mutableStateOf(false) }
    var rating by rememberSaveable { mutableStateOf(false) }
    val view = LocalView.current
    val vibrator = rememberAppVibrator()
    val lifecycle = view.findViewTreeLifecycleOwner()?.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) running = false
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val start = withFrameNanos { it } - elapsed * 1_000_000L
        while (running) {
            val previousPhase = BreathPhase.at(elapsed)
            elapsed = withFrameNanos { ((it - start) / 1_000_000L).coerceIn(0L, BREATH_SESSION_MS) }
            if (BreathPhase.at(elapsed) != previousPhase) {
                vibrator.pulse(90)
            }
            if (elapsed == BREATH_SESSION_MS) {
                running = false
                rating = true
            }
        }
    }

    val completed = elapsed == BREATH_SESSION_MS
    val phase = BreathPhase.at(elapsed)
    val stepElapsed = phase.elapsedInPhase(elapsed)
    val progress = stepElapsed.toFloat() / phase.durationMs
    val fill = if (completed) 0f else when (phase) {
        BreathPhase.INHALE -> progress
        BreathPhase.HOLD_FULL -> 1f
        BreathPhase.EXHALE -> 1f - progress
    }
    val remaining = (BREATH_SESSION_MS - elapsed + 999) / 1000
    val circle = MaterialTheme.colorScheme.primary
    val base = MaterialTheme.colorScheme.primaryContainer
    Box(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        // a11y: decorative, the phase and countdown text inside the circle is read and announced
        Canvas(Modifier.size(232.dp)) {
            val radius = size.minDimension * .48f
            drawCircle(base, radius = radius * .76f)
            drawCircle(circle.copy(alpha = .18f), radius = radius * (.76f + fill * .24f))
            drawCircle(circle.copy(alpha = .60f), radius = radius, style = Stroke(2.dp.toPx()))
        }
        Column(
            Modifier.widthIn(max = 154.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                if (completed) "Complete" else phase.title,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineMedium
            )
            if (!completed) {
                Text(
                    phase.direction.ifEmpty { "${(phase.durationMs - stepElapsed + 999) / 1000}s" },
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            Text("${remaining}s left", style = MaterialTheme.typography.labelLarge)
        }
    }
    Primary(when {
        running -> "Pause"
        completed -> "Start again"
        elapsed > 0 -> "Resume"
        else -> "Start breathing"
    }) {
        if (running) {
            running = false
        } else {
            if (completed) elapsed = 0
            vibrator.pulse(90)
            running = true
        }
    }
    if (rating) GameUrgeRating(
        dismiss = { rating = false },
        skip = { rating = false },
        save = { value -> saveRating(value); rating = false },
        title = "Did the breathing exercise help?"
    )
}
