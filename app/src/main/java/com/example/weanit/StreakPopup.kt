package com.example.weanit

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

private const val STREAK_PREFS = "wean_it_streak_popup"
private const val STREAK_SHOWN_DATE = "last_shown_date"
private const val STREAK_POPUP_MILLIS = 4000L

/**
 * Slides the Wean It Streak down from the top once a day, the first time the streak goes up
 * (the first thing logged that day). It goes after 4 seconds, or straight away when tapped or
 * swiped up. [onShowingChange] lets goal notices wait so the two never overlap.
 */
@Composable
internal fun StreakPopup(
    tracker: Tracker, today: String, paused: Boolean,
    onShowingChange: (Boolean) -> Unit, modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(STREAK_PREFS, Context.MODE_PRIVATE) }
    val checkedInToday = tracker.days[today]?.isCheckedIn() == true
    var shown by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    val isPaused by rememberUpdatedState(paused)
    LaunchedEffect(checkedInToday, today) {
        if (!checkedInToday || prefs.getString(STREAK_SHOWN_DATE, null) == today) return@LaunchedEffect
        // Waits for a craving tool or a new achievement to close first, so the streak is never missed.
        snapshotFlow { isPaused }.first { !it }
        val streak = checkInStreak(tracker.days, today)
        if (streak < 1) return@LaunchedEffect
        // Saved before showing, so it can never appear twice in one day.
        prefs.edit().putString(STREAK_SHOWN_DATE, today).apply()
        shown = streak
        drag = 0f
        visible = true
        onShowingChange(true)
        try {
            withTimeoutOrNull(STREAK_POPUP_MILLIS) { snapshotFlow { visible }.first { !it } }
            visible = false
            delay(NOTICE_EXIT_MILLIS)
        } finally {
            visible = false
            onShowingChange(false)
        }
    }
    AnimatedVisibility(
        visible = visible && !paused,
        modifier = modifier,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut()
    ) {
        val days = if (shown == 1) "1 day" else "$shown days"
        Surface(
            onClick = { visible = false },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                .offset { IntOffset(0, drag.roundToInt()) }
                // a11y: swiping up is a shortcut. TalkBack reads the streak as it appears, a tap closes it,
                // and it closes by itself after 4 seconds.
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (drag < NOTICE_SWIPE_DISMISS) visible = false else drag = 0f },
                        onDragCancel = { drag = 0f }
                    ) { change, amount ->
                        change.consume()
                        drag = (drag + amount).coerceAtMost(0f)
                    }
                }
                // TalkBack reads "Wean It Streak, 16 days" once as it appears.
                .clearAndSetSemantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = "Wean It Streak, $days"
                },
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = MaterialTheme.shapes.extraLarge,
            shadowElevation = 8.dp
        ) {
            Row(
                Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    Modifier.size(56.dp).background(MaterialTheme.colorScheme.onPrimary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🔥", style = MaterialTheme.typography.headlineMedium)
                }
                Column(Modifier.weight(1f)) {
                    Text("Wean It Streak", style = MaterialTheme.typography.titleMedium)
                    Text(days, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
