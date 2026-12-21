package com.example.weanit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun Progress(tracker: Tracker, today: String, save: (Tracker) -> Unit, saveDay: (Day) -> Unit) {
    val profile = requireNotNull(tracker.profile)
    val finished = tracker.days.values.filter { it.status != DayStatus.OPEN }
    val known = finished.mapNotNull { it.usageTotal }
    // Weed plans value each use at the real price per gram when purchases are recorded.
    val savings = if (profile.habit == Habit.WEED) profile.weedSavings(tracker.days.values)
        else known.sumOf { profile.dailyBaseline - it } * profile.costPerPouch
    val streak = tracker.streak(today)
    var addingStrengths by rememberSaveable { mutableStateOf(false) }
    var showingPlan by rememberSaveable { mutableStateOf(false) }
    if (showingPlan) {
        ReductionPlanScreen(profile, today, tracker.days, save = { goal, plan ->
            save(tracker.copy(profile = profile.copy(
                goal = goal,
                baseline = if (profile.habit == Habit.VAPING && profile.baseline == 0) plan.startingCap else profile.baseline,
                quitDate = if (goal == Goal.QUIT) plan.end else "",
                reductionPlan = plan
            )))
        }, back = { showingPlan = false })
        return
    }
    var reviewDate by rememberSaveable { mutableStateOf<String?>(null) }
    val review = tracker.days[reviewDate]
    androidx.activity.compose.BackHandler(review != null) { reviewDate = null }
    if (review != null) {
        DayReview(tracker, review, saveDay) { reviewDate = null }
        return
    }
    val existing = profile.reductionPlan
    if (addingStrengths && existing != null) {
        AddStrengthPlanDialog(profile, tracker.days, existing, today, cancel = { addingStrengths = false }) { updated ->
            save(tracker.copy(profile = profile.copy(reductionPlan = updated)))
            addingStrengths = false
            showingPlan = true
        }
    }
    Screen {
        Header("Progress", profile.habitLabel)
        if (today >= profile.trackingSince) {
            WeeklyGoalsPanel(tracker, profile.weekStart(today), today, "This week's goals")
        }
        Panel {
            CenteredHeading("Wean It Streak", MaterialTheme.typography.titleMedium)
            StreakBadge(checkInStreak(tracker.days, today))
        }
        CheckInCalendar(tracker.days, today, minOf(today, profile.trackingSince, tracker.days.keys.minOrNull() ?: today), today)
        if (profile.habit != Habit.ALCOHOL) Panel {
            CenteredHeading("Reduction plan", MaterialTheme.typography.titleMedium)
            profile.reductionPlan?.let { Body("Target · ${it.target} ${profile.units} per day by ${dateLabel(it.end)}") }
            Secondary(if (existing == null) "Set up a plan" else "View plan calendar") { showingPlan = true }
            if (profile.canAddPouchStrengths(today)) {
                Secondary("Add pouch strength steps") { addingStrengths = true }
            }
        }
        Panel {
            CenteredHeading(if (profile.habit == Habit.POUCHES) "Pouch-free streak" else "Days without use", MaterialTheme.typography.titleMedium)
            Surface(color = MaterialTheme.colorScheme.tertiary, contentColor = MaterialTheme.colorScheme.onTertiary,
                shape = MaterialTheme.shapes.small) {
                Text(if (streak == 1) "  1 day  " else "  $streak days  ", style = MaterialTheme.typography.headlineSmall)
            }
        }
        if (profile.habit == Habit.VAPING) {
            val vape = profile.vape
            val spend = vape?.usualSpend
            val purchases = vape?.purchases.orEmpty().filter { it.date in profile.trackingSince..today }
            if (spend != null && purchases.isNotEmpty()) Panel {
                CenteredHeading("Estimated savings", MaterialTheme.typography.titleMedium)
                val elapsedDays = planDaysBetween(profile.trackingSince, today) + 1
                Text(profile.moneyLabel(spend * elapsedDays / 7 - purchases.sumOf { it.price }),
                    style = MaterialTheme.typography.headlineSmall)
                Body("Usual weekly spend compared with recorded purchases since ${dateLabel(profile.trackingSince)}.")
            }
        } else Panel {
            CenteredHeading("Estimated savings", MaterialTheme.typography.titleMedium)
            Text(profile.moneyLabel(savings), style = MaterialTheme.typography.headlineSmall)
            Body("In your usual currency, compared with ${profile.baselineLabel}. Includes completed days with a recorded total.")
            profile.weed?.takeIf { it.spent > 0 }?.let {
                Body("Spent on recorded purchases · ${profile.moneyLabel(it.spent)}")
            }
        }
        WeeklyReports(tracker, today)
        CenteredHeading("Usage history", MaterialTheme.typography.titleLarge)
        if (finished.isEmpty()) Body("Finished days will appear here.")
        finished.sortedByDescending { it.date }.forEach { day ->
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(dateLabel(day.date), style = MaterialTheme.typography.titleMedium)
                    Body(when {
                        day.status == DayStatus.UNLOGGED -> "Unlogged"
                        profile.habit == Habit.ALCOHOL -> alcoholUnitsLabel(day.usageTotal ?: 0.0)
                        day.vaping != null -> if (day.count == null) "Checked in without a count"
                            else if (day.vaping.isEstimated) "${day.count} estimated sessions" else "${day.count} sessions logged"
                        day.status == DayStatus.ROUGH -> "${day.count} ${profile.units} · recorded total"
                        else -> "${day.count} logged"
                    })
                }
                // Every closed day, including unlogged ones, can be reviewed and corrected later.
                Secondary("View daily review") { reviewDate = day.date }
                day.drinks.sortedBy { it.minute }.forEach { drink ->
                    Body("${bedtimeLabel(drink.minute, tracker.clockFormat)} · ${drink.name} · ${alcoholUnitsLabel(drink.units)}")
                }
                if (day.actual.isNotEmpty() && day.status == DayStatus.FINISHED) {
                    Body(day.actual.joinToString(" · ", transform = { bedtimeLabel(it, tracker.clockFormat) }))
                }
            }
        }
    }
}

// Games are drawn with GameTextSize: their play areas keep the normal text size whatever the Text size setting.
private enum class CravingPage { TOOLS, GAMES, RUN, FOUNDRY, PENGUIN, NIGHT, WORM, SOLITAIRE, HISTORY, WALK, STRETCH, DRAW, GALLERY, MUSIC }

private enum class CravingTool(val label: String, val prompt: String, val seconds: Int = 0) {
    GAMES("Play a Game", "Pick one of the craving games."),
    DRAW("Drawing", "Sketch, doodle or paint whatever comes to mind."),
    MUSIC("Music Maker", "Tap pads to build a beat from loops."),
    WALK("Walking", "Take a short walk. Notice what you can see and hear as you go."),
    BREATHING("Breathing", "Take easy, slow breaths. Let each breath out gently.", 60),
    MEDITATION("Meditation", "Sit somewhere comfortable. Notice your breath and gently return to it when your attention wanders.", 60),
    STRETCH("Stretching", "Relax your shoulders and try a gentle stretch that feels comfortable."),
    WATER("Water", "Get a glass of water and take a few slow sips."),
    GUM("Gum", "Try a piece of regular sugar-free gum if you have some."),
    DISTRACTION("Quick Distraction", "Name five things you can see, four you can feel and three you can hear.")
}

@Composable
internal fun Craving(
    profile: Profile, clock: ClockFormat, onGameStopped: () -> Unit,
    /** Called each time a game or tool is started, for the weekly "use a craving tool" goal. */
    usedTool: () -> Unit = {},
    /** Goes up each time the walk notification is tapped, to open straight onto the walk. */
    openWalkRequest: Int = 0,
    back: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val notifyGameStopped by rememberUpdatedState(onGameStopped)
    val butterfly = remember(context) { CravingGameStore(context, CravingGame.BUTTERFLY) { notifyGameStopped() } }
    val foundry = remember(context) { CravingGameStore(context, CravingGame.FOUNDRY) { notifyGameStopped() } }
    val penguin = remember(context) { CravingGameStore(context, CravingGame.PENGUIN) { notifyGameStopped() } }
    val night = remember(context) { CravingGameStore(context, CravingGame.NIGHT) { notifyGameStopped() } }
    val worm = remember(context) { CravingGameStore(context, CravingGame.WORM) { notifyGameStopped() } }
    val solitaire = remember(context) { CravingGameStore(context, CravingGame.SOLITAIRE) { notifyGameStopped() } }
    var page by rememberSaveable { mutableStateOf(CravingPage.TOOLS) }
    LaunchedEffect(openWalkRequest) { if (openWalkRequest > 0) page = CravingPage.WALK }
    // The saved drawing open in the paint tool, or null for a new one.
    var drawingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val leaveGame = { page = CravingPage.TOOLS; onGameStopped() }
    when (page) {
        CravingPage.RUN -> {
            GameTextSize { ButterflyRun(butterfly, profile, leaveGame) }
            return
        }
        CravingPage.FOUNDRY -> {
            GameTextSize { BlockFoundry(foundry, profile, leaveGame) }
            return
        }
        CravingPage.PENGUIN -> {
            GameTextSize { PenguinFling(penguin, profile, leaveGame) }
            return
        }
        CravingPage.NIGHT -> {
            GameTextSize { NightShift(night, profile, leaveGame) }
            return
        }
        CravingPage.WORM -> {
            GameTextSize { WeanyWorm(worm, profile, leaveGame) }
            return
        }
        CravingPage.SOLITAIRE -> {
            GameTextSize { WeanItSolitaire(solitaire, profile, leaveGame) }
            return
        }
        CravingPage.WALK -> {
            WalkTool(profile) { page = CravingPage.TOOLS }
            return
        }
        CravingPage.STRETCH -> {
            StretchTool(profile) { page = CravingPage.TOOLS }
            return
        }
        CravingPage.DRAW -> {
            key(drawingPath) {
                PaintTool(profile, drawingPath?.let { java.io.File(it) }, showGallery = { page = CravingPage.GALLERY }) { page = CravingPage.TOOLS }
            }
            return
        }
        CravingPage.MUSIC -> {
            MusicMakerTool(profile) { page = CravingPage.TOOLS }
            return
        }
        CravingPage.GALLERY -> {
            DrawingGalleryScreen(
                open = { drawingPath = it.path; page = CravingPage.DRAW },
                newDrawing = { drawingPath = null; page = CravingPage.DRAW }
            ) { page = CravingPage.TOOLS }
            return
        }
        CravingPage.HISTORY -> {
            CravingHistory(butterfly, clock) { page = CravingPage.TOOLS }
            return
        }
        else -> Unit
    }
    androidx.activity.compose.BackHandler(page == CravingPage.GAMES) { page = CravingPage.TOOLS }
    if (page == CravingPage.GAMES) {
        Screen {
            Header("Craving games")
            Panel {
                ButterflyPreview(Modifier.fillMaxWidth().height(150.dp))
                CenteredHeading(CravingGame.BUTTERFLY.title, MaterialTheme.typography.titleLarge)
                Body("Fly through the moonlit woods and collect sparks.")
                Body("Best ${butterfly.highScore} pts · Total played ${playTimeLabel(butterfly.playedMillis)}")
                Primary("Play ${CravingGame.BUTTERFLY.title}") { usedTool(); page = CravingPage.RUN }
            }
            Panel {
                BlockFoundryPreview(Modifier.fillMaxWidth().height(130.dp))
                CenteredHeading(CravingGame.FOUNDRY.title, MaterialTheme.typography.titleLarge)
                Body("Fit falling pieces together and clear rows for bonus points.")
                Body("Best ${foundry.highScore} pts · Total played ${playTimeLabel(foundry.playedMillis)}")
                Primary("Play ${CravingGame.FOUNDRY.title}") { usedTool(); page = CravingPage.FOUNDRY }
            }
            Panel {
                PenguinFlingPreview(Modifier.fillMaxWidth().height(150.dp))
                CenteredHeading(CravingGame.PENGUIN.title, MaterialTheme.typography.titleLarge)
                Body("Fling Penny as far as you can. Pick an angle, time your tap, and see where she splats.")
                Body("Best ${penguinDistance(penguin.highScore)} · Total played ${playTimeLabel(penguin.playedMillis)}")
                Primary("Play ${CravingGame.PENGUIN.title}") { usedTool(); page = CravingPage.PENGUIN }
            }
            Panel {
                NightShiftPreview(Modifier.fillMaxWidth().height(165.dp))
                CenteredHeading(CravingGame.NIGHT.title, MaterialTheme.typography.titleLarge)
                Body("Take the wheel on a rain-soaked city road. Dodge traffic and chain near misses.")
                Body("Best ${night.highScore} pts · Total played ${playTimeLabel(night.playedMillis)}")
                Primary("Play ${CravingGame.NIGHT.title}") { usedTool(); page = CravingPage.NIGHT }
            }
            Panel {
                WeanyWormPreview(Modifier.fillMaxWidth().height(150.dp))
                CenteredHeading(CravingGame.WORM.title, MaterialTheme.typography.titleLarge)
                Body("Guide Weany through the garden, eat berries and see how long you can grow.")
                Body("Best ${worm.highScore} pts · Total played ${playTimeLabel(worm.playedMillis)}")
                Primary("Play ${CravingGame.WORM.title}") { usedTool(); page = CravingPage.WORM }
            }
            Panel {
                SolitairePreview(Modifier.fillMaxWidth().height(140.dp))
                CenteredHeading(CravingGame.SOLITAIRE.title, MaterialTheme.typography.titleLarge)
                Body("Play classic Klondike with draw-one or draw-three deals.")
                Body("Best ${solitaire.highScore} pts · Total played ${playTimeLabel(solitaire.playedMillis)}")
                Primary("Play ${CravingGame.SOLITAIRE.title}") { usedTool(); page = CravingPage.SOLITAIRE }
            }
            Secondary("Back to Craving") { page = CravingPage.TOOLS }
        }
        return
    }
    var tool by rememberSaveable { mutableStateOf<CravingTool?>(null) }
    var remaining by rememberSaveable { mutableIntStateOf(0) }
    var running by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(running, tool) {
        while (running && remaining > 0) {
            delay(1000)
            remaining--
        }
        running = false
    }
    Screen {
        Header("I’ve got a craving", "Pick something to do for the next few minutes.")
        val current = tool
        if (current == null) {
            Secondary("Craving history") { page = CravingPage.HISTORY }
            Panel { CravingTool.entries.forEach { item -> Choice(item.label, false) {
                // Games count towards the craving tool goal when one is played, not when the list opens.
                if (item != CravingTool.GAMES) usedTool()
                when (item) {
                    CravingTool.GAMES -> page = CravingPage.GAMES
                    CravingTool.WALK -> page = CravingPage.WALK
                    CravingTool.STRETCH -> page = CravingPage.STRETCH
                    CravingTool.DRAW -> { drawingPath = null; page = CravingPage.DRAW }
                    CravingTool.MUSIC -> page = CravingPage.MUSIC
                    else -> {
                        tool = item
                        remaining = item.seconds
                    }
                }
            } } }
            if (WalkSession.state.collectAsState().value.active) Primary("Walk in progress · open") { page = CravingPage.WALK }
            Secondary("Back to Today", back)
        } else {
            Panel {
                CenteredHeading(current.label, MaterialTheme.typography.titleLarge)
                if (current == CravingTool.BREATHING) {
                    GuidedBreathing { value -> butterfly.saveBreathingRating(profile.habitName, value) }
                } else {
                    Body(current.prompt)
                }
                // Water and gum can be logged, and show up in the daily review and weekly reports.
                if (current == CravingTool.WATER) WaterTool(profile)
                if (current == CravingTool.GUM) GumTool(profile)
                if (current != CravingTool.BREATHING && current.seconds > 0) {
                    Text(if (remaining == 0) "Time’s up" else "${remaining}s",
                        style = MaterialTheme.typography.headlineSmall)
                    Primary(if (running) "Pause" else if (remaining == 0) "Restart" else "Start timer") {
                        if (remaining == 0) remaining = current.seconds
                        running = !running
                    }
                }
            }
            Secondary("Choose another tool") { running = false; tool = null }
            Secondary("Back to Today", back)
        }
    }
}

/**
 * The logging streak as a big centred badge: the number with "days" underneath.
 * It sizes to its text rather than a fixed circle, so large text settings never clip it.
 */
@Composable
private fun StreakBadge(days: Int) {
    val label = if (days == 1) "day" else "days"
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = MaterialTheme.shapes.extraLarge,
            // TalkBack reads "16 days" once instead of the flame and number separately.
            modifier = Modifier.clearAndSetSemantics { contentDescription = "$days $label" }
        ) {
            Column(
                Modifier.padding(horizontal = 36.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("🔥 $days", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
        }
    }
}
