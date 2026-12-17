package com.example.weanit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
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

/** How long a goal notice stays before it slides away by itself. */
private const val NOTICE_MILLIS = 3_000L
internal const val NOTICE_EXIT_MILLIS = 350L
/** How far up a notice has to be swiped to dismiss it. */
internal const val NOTICE_SWIPE_DISMISS = -40f

/** One goal with a tick, an empty circle or a grey mark. Shapes and words, not colour alone, show the state. */
@Composable
internal fun GoalRow(label: String, state: GoalState, detail: String? = null, spoken: String = label) {
    val colors = MaterialTheme.colorScheme
    val note = when (state) {
        GoalState.DONE -> "Done"
        GoalState.ON_TRACK -> detail ?: "On track"
        GoalState.MISSED -> "Not this time"
        GoalState.NOT_COUNTED -> detail ?: "Not counted"
    }
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spokenText("$spoken. $note") },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val mark = Modifier.size(34.dp)
        when (state) {
            GoalState.DONE -> Box(mark.background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text("✓", color = colors.onPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            GoalState.ON_TRACK -> Box(mark.border(2.dp, colors.primary, CircleShape))
            GoalState.MISSED -> Box(mark.background(colors.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                Text("–", color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
            }
            GoalState.NOT_COUNTED -> Box(mark.border(2.dp, colors.outlineVariant, CircleShape))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge,
                color = if (state == GoalState.MISSED || state == GoalState.NOT_COUNTED) colors.onSurfaceVariant else colors.onSurface)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

/** Today's three goals, for every habit. Ticks itself from what is logged. */
@Composable
internal fun TodayGoals(
    tracker: Tracker, day: Day, calendarDate: String,
    setAlcoholGoals: ((AlcoholGoals) -> Unit)? = null
) {
    if (!tracker.goalsEnabled) return
    val profile = tracker.profile ?: return
    // The first-use goal ticks when its time passes, so the card checks the clock while it's on screen.
    var minute by remember { mutableIntStateOf(minuteNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            minute = minuteNow()
        }
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing && setAlcoholGoals != null) AlcoholGoalsDialog(profile, dismiss = { editing = false }) {
        setAlcoholGoals(it)
        editing = false
    }
    val goals = tracker.goalsFor(day, goalNow(day, calendarDate, minute))
    Panel {
        if (profile.habit == Habit.ALCOHOL && profile.alcoholGoals == null) {
            CenteredHeading("Today's goals", MaterialTheme.typography.titleLarge)
            Body("Choose a daily limit, a gap between drinks and an earliest time for your first drink. " +
                "Wean It turns them into three goals that tick themselves as you log.")
            if (setAlcoholGoals != null) Primary("Set my drinking goals") { editing = true }
            return@Panel
        }
        if (!day.goalsCounted) {
            CenteredHeading("Today's goals · not counted", MaterialTheme.typography.titleLarge)
            Body("Rough and unlogged days aren't counted, so they never count against you.")
            return@Panel
        }
        CenteredHeading("Today's goals · ${goals.met()}/$DAILY_GOAL_COUNT", MaterialTheme.typography.titleLarge)
        goals.forEach {
            GoalRow(profile.dailyGoalLabel(it, tracker.clockFormat), it.state,
                spoken = profile.dailyGoalSpoken(it, tracker.clockFormat))
        }
        if (goals.allMet()) Surface(
            Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiary,
            contentColor = MaterialTheme.colorScheme.onTertiary, shape = MaterialTheme.shapes.medium
        ) {
            Text("★ All $DAILY_GOAL_COUNT goals met today. Brilliant work!", Modifier.padding(12.dp),
                style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** The weekly goals for the week starting [weekStart], plus the plan step reminder (information only). */
@Composable
internal fun WeeklyGoalsPanel(tracker: Tracker, weekStart: String, today: String, title: String = "Weekly goals") {
    if (!tracker.goalsEnabled) return
    val profile = tracker.profile ?: return
    val goals = tracker.weeklyGoals(weekStart, today)
    Panel {
        CenteredHeading("$title · ${goals.met()}/${goals.size}", MaterialTheme.typography.titleMedium)
        goals.forEach { goal ->
            GoalRow(profile.weeklyGoalLabel(goal), goal.state, weeklyGoalProgress(goal))
        }
        tracker.planReminder(weekStart)?.let { Body(it) }
    }
}

@JvmName("weeklyMet")
internal fun List<WeeklyGoal>.met(): Int = count { it.state == GoalState.DONE }

/** Reads the drinking goals typed in; null if anything can't be used. */
internal fun alcoholGoalsFrom(goal: Goal, limit: String, gap: String, first: String): AlcoholGoals? {
    val units = if (goal == Goal.QUIT) 0.0 else limit.amount()?.takeIf { it > 0 && it <= 100 } ?: return null
    val minutes = gap.trim().toIntOrNull()?.takeIf { it in 15..720 } ?: return null
    val start = parseTimeField(first)?.takeIf { it < 1440 } ?: return null
    return AlcoholGoals(units, minutes, start)
}

/** The three fields alcohol needs for its daily goals. Used in onboarding and in Settings. */
@Composable
internal fun AlcoholGoalFields(goal: Goal, limit: String, gap: String, first: String,
    changeLimit: (String) -> Unit, changeGap: (String) -> Unit, changeFirst: (String) -> Unit
) {
    if (goal == Goal.CUT_DOWN) Field("Daily limit you're aiming for (units)", limit, change = changeLimit)
    else Body("Your goal is to stop, so your daily limit is no alcohol.")
    Field("Time between drinks (minutes)", gap, change = changeGap)
    TimeFields("Earliest time for your first drink", first, onChange = changeFirst)
}

@Composable
internal fun AlcoholGoalsDialog(profile: Profile, dismiss: () -> Unit, save: (AlcoholGoals) -> Unit) {
    val current = profile.alcoholGoals
    var limit by rememberSaveable { mutableStateOf(current?.dailyLimit?.takeIf { it > 0 }?.let(::goalNumber).orEmpty()) }
    var gap by rememberSaveable { mutableStateOf((current?.gapMinutes ?: 60).toString()) }
    var first by rememberSaveable { mutableStateOf(timeLabel(current?.firstMinute ?: 18 * 60)) }
    var error by rememberSaveable { mutableStateOf("") }
    DialogContent("Drinking goals", dismiss) {
        AlcoholGoalFields(profile.goal, limit, gap, first, { limit = it; error = "" }, { gap = it; error = "" }, { first = it; error = "" })
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        DialogSave("Save goals") {
            val goals = alcoholGoalsFrom(profile.goal, limit, gap, first)
            if (goals == null) error = ALCOHOL_GOALS_ERROR else save(goals)
        }
    }
}

internal const val ALCOHOL_GOALS_ERROR =
    "Enter a daily limit above 0 units, between 15 and 720 minutes between drinks, and a valid time."

/** Settings: goals on or off, and drinking goals for alcohol. */
@Composable
internal fun GoalsSettings(tracker: Tracker, save: (Tracker) -> Unit) {
    val profile = tracker.profile ?: return
    var editing by rememberSaveable { mutableStateOf(false) }
    Panel {
        CenteredHeading("Goals", MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Show daily and weekly goals, worked out from your plan.", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = tracker.goalsEnabled,
                modifier = Modifier.semantics { contentDescription = "Daily and weekly goals" },
                onCheckedChange = { save(tracker.copy(goalsEnabled = it)) }
            )
        }
        if (profile.habit == Habit.ALCOHOL) Secondary("Change drinking goals") { editing = true }
    }
    if (editing) AlcoholGoalsDialog(profile, dismiss = { editing = false }) {
        save(tracker.copy(profile = profile.copy(alcoholGoals = it)))
        editing = false
    }
}

/** A one-time note introducing goals. */
@Composable
internal fun GoalsIntro(dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { CenteredHeading("New: daily and weekly goals") },
        text = {
            Body("Each day you'll see three goals made from your own plan: time between uses, staying within " +
                "your cap and a later first use. They tick themselves as you log. Weekly goals and new " +
                "achievements are on the Progress and Achievements tabs. You can turn goals off in Settings.")
        },
        confirmButton = { Button(onClick = dismiss) { Text("Got it") } }
    )
}

/**
 * Slides a notice down from the top when a goal is completed while the app is open. It goes after
 * 3 seconds, or straight away when swiped up or tapped. Goals already complete when the app opens
 * aren't announced again.
 */
@Composable
internal fun GoalNoticeHost(tracker: Tracker, today: String, minute: Int, paused: Boolean, modifier: Modifier = Modifier) {
    val notices = remember(tracker, today, minute) { tracker.completedGoalNotices(today, minute) }
    val owner = tracker.profile?.let { "${it.habit.name}:${it.trackingSince}:${tracker.goalsEnabled}" }
    var seen by remember(owner) { mutableStateOf<Set<String>?>(null) }
    var queue by remember { mutableStateOf(emptyList<GoalNotice>()) }
    LaunchedEffect(notices, owner) {
        val previous = seen
        if (previous != null) {
            val fresh = notices.filterKeys { it !in previous }
            // When every goal for a day is met, one "all goals" notice replaces that day's single notices.
            val allMet = fresh.keys.filter { it.endsWith(":ALL") }.map { it.removeSuffix("ALL") }
            queue = queue + fresh.filterKeys { key -> key.endsWith(":ALL") || allMet.none { key.startsWith(it) } }.values
        }
        seen = (previous ?: emptySet()) + notices.keys
    }
    val current = queue.firstOrNull()
    var shown by remember { mutableStateOf<GoalNotice?>(null) }
    var visible by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(current, paused) {
        if (current == null || paused) return@LaunchedEffect
        shown = current
        drag = 0f
        visible = true
        withTimeoutOrNull(NOTICE_MILLIS) { snapshotFlow { visible }.first { !it } }
        visible = false
        delay(NOTICE_EXIT_MILLIS)
        queue = queue.drop(1)
    }
    AnimatedVisibility(
        visible = visible && !paused,
        modifier = modifier,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut()
    ) {
        val notice = shown ?: return@AnimatedVisibility
        Surface(
            onClick = { visible = false },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                .offset { IntOffset(0, drag.roundToInt()) }
                // a11y: swiping up is a shortcut. TalkBack reads the notice as it appears, a tap closes it,
                // and it closes by itself after 3 seconds.
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { if (drag < NOTICE_SWIPE_DISMISS) visible = false else drag = 0f },
                        onDragCancel = { drag = 0f }
                    ) { change, amount ->
                        change.consume()
                        drag = (drag + amount).coerceAtMost(0f)
                    }
                }
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = MaterialTheme.shapes.large,
            shadowElevation = 6.dp
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.onPrimary, CircleShape)
                    .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    Text("✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f)) {
                    Text(notice.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(notice.message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
