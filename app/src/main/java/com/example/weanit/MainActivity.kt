package com.example.weanit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.weanit.ui.theme.WeanItTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    /** Goes up each time the walk notification opens the app, so the walk screen is shown. */
    private var openWalkRequest by mutableIntStateOf(0)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(WalkService.OPEN_WALK, false)) openWalkRequest++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.getBooleanExtra(WalkService.OPEN_WALK, false)) openWalkRequest++
        val store = TrackerStore(this)
        // A phone-to-phone copy can bring the reminder switch across without notification permission.
        CheckInReminders.turnOffIfNotAllowed(this)
        // Alarms are wiped by a force stop. Re-arm the streak reminder each launch (no-op when it is off).
        CheckInReminders.schedule(this)
        setContent {
            var tracker by remember { mutableStateOf(store.read()) }
            var savedDataUnreadable by remember { mutableStateOf(store.lastReadFailed) }
            val dark = when (tracker.appearance) {
                Appearance.LIGHT -> false
                Appearance.DARK -> true
                Appearance.DEVICE -> isSystemInDarkTheme()
            }
            SideEffect {
                val bars = if (dark && !tracker.reading.visualAidMode) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            WeanItTheme(dark, tracker.theme, tracker.reading) {
                CompositionLocalProvider(LocalClockFormat provides tracker.clockFormat) {
                    WeanIt(tracker, dark, openWalkRequest) {
                        store.write(it)
                        CheckInReminders.clearIfCheckedIn(this, it)
                        tracker = it
                    }
                    if (savedDataUnreadable) AlertDialog(
                        onDismissRequest = { savedDataUnreadable = false },
                        title = { Text("Your saved data could not be opened") },
                        text = {
                            Text("Wean It kept a copy of it on this phone, so nothing has been deleted. " +
                                "You can start a new plan now. Please don't clear Wean It's storage or uninstall " +
                                "the app, because that would remove the copy.")
                        },
                        confirmButton = { TextButton(onClick = { savedDataUnreadable = false }) { Text("OK") } }
                    )
                }
            }
        }
    }
}

private enum class Tab(val label: String, val icon: Int) {
    TODAY("Today", R.drawable.ic_tab_today),
    PROGRESS("Progress", R.drawable.ic_tab_progress),
    COINS("Achievements", R.drawable.ic_tab_achievements),
    SETTINGS("Settings", R.drawable.ic_tab_settings)
}

@Composable
private fun WeanIt(tracker: Tracker, dark: Boolean, openWalkRequest: Int, save: (Tracker) -> Unit) {
    var showingAbout by rememberSaveable { mutableStateOf(false) }
    var choosingTheme by rememberSaveable { mutableStateOf(false) }
    var choosingReading by rememberSaveable { mutableStateOf(false) }
    var appearanceLocked by rememberSaveable { mutableStateOf(false) }
    var addingHabit by rememberSaveable { mutableStateOf(false) }
    // The habit to preselect when Add a new habit was opened from an offer, e.g. tobacco from weed.
    var addingHabitAs by rememberSaveable { mutableStateOf<Habit?>(null) }
    var selectedCoin by rememberSaveable { mutableStateOf<CoinMilestone?>(null) }
    var unlockQueue by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val queuedAchievement = CoinMilestone.entries.firstOrNull { it.id == unlockQueue.firstOrNull() }
    val dismissUnlock: () -> Unit = { unlockQueue = ArrayList(unlockQueue.drop(1)) }
    var reviewDate by rememberSaveable { mutableStateOf<String?>(null) }
    val reviewDay = tracker.days[reviewDate]
    val saveDay: (Day) -> Unit = { day ->
        if (day.status == DayStatus.OPEN && tracker.days[day.date] == null && day.date == todayDate()) {
            val previous = tracker.days[shiftDate(day.date, -1)]
            if (previous?.status == DayStatus.FINISHED) reviewDate = previous.date
        }
        val updated = tracker.withDay(day)
        val newlyEarned = updated.earnedCoins - tracker.unlockedCoins()
        save(updated)
        unlockQueue = ArrayList(unlockQueue + CoinMilestone.entries.filter { it.id in newlyEarned }.map { it.id })
    }
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    var craving by rememberSaveable { mutableStateOf(false) }
    // A walk notification tap opens Craving on the walk. Cleared on leaving, so Craving opens normally next time.
    var walkRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(openWalkRequest) {
        if (openWalkRequest > 0 && tracker.profile != null) {
            craving = true
            walkRequest = openWalkRequest
        }
    }
    // Coins earned while a craving tool is open wait until it closes, so they never interrupt it.
    // Game Hour is the exception: it has its own pop-up over the craving screen.
    val newAchievement = queuedAchievement?.takeIf { !craving || it == CoinMilestone.GAME_HOUR }
    /** Saves changes made outside a day (such as craving tool use) and celebrates any coin they unlock. */
    val saveWithCoins: (Tracker) -> Unit = { next ->
        val updated = next.copy(earnedCoins = next.unlockedCoins())
        val newlyEarned = updated.earnedCoins - tracker.unlockedCoins()
        save(updated)
        unlockQueue = ArrayList(unlockQueue + CoinMilestone.entries.filter { it.id in newlyEarned }.map { it.id })
    }
    val context = LocalContext.current
    var gameHourEarned by remember(context) { mutableStateOf(isGameHourUnlocked(context)) }
    fun checkGameHour() {
        if (unlockGameHour(context)) {
            gameHourEarned = true
            unlockQueue = ArrayList(unlockQueue + CoinMilestone.GAME_HOUR.id)
        }
    }
    val activityStore = remember(context) { ActivityStore(context) }
    var activityCoinsEarned by remember(context) { mutableStateOf(activityStore.records().walkCoins()) }
    /** Walking coins are earned inside the craving tools, so they're checked when the tools close. */
    fun checkActivityCoins() {
        val earned = activityStore.records().walkCoins()
        activityCoinsEarned = earned
        val fresh = earned - activityStore.celebratedActivityCoins
        if (fresh.isEmpty()) return
        activityStore.celebratedActivityCoins = activityStore.celebratedActivityCoins + fresh
        // Pop-ups show in the same order as the Achievements list.
        unlockQueue = ArrayList(unlockQueue + CoinMilestone.entries.map { it.id }.filter { it in fresh })
    }
    LaunchedEffect(craving) {
        if (!craving) {
            checkGameHour()
            checkActivityCoins()
        }
    }
    val gameHourOverCraving = craving && newAchievement == CoinMilestone.GAME_HOUR
    var today by remember { mutableStateOf(todayDate()) }
    // While the streak pop-up is showing, goal notices wait so the two never overlap.
    var streakShowing by remember { mutableStateOf(false) }
    var minute by remember { mutableIntStateOf(minuteNow()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = todayDate()
            minute = minuteNow()
            delay(1000)
        }
    }
    HabitUpdatePrompt(tracker, today, save)
    BackHandler(reviewDay != null || newAchievement != null || craving || tab != Tab.TODAY) {
        when {
            showingAbout -> showingAbout = false
            choosingTheme -> choosingTheme = false
            choosingReading -> choosingReading = false
            reviewDay != null -> reviewDate = null
            newAchievement != null -> dismissUnlock()
            selectedCoin != null -> selectedCoin = null
            craving -> craving = false
            else -> tab = Tab.TODAY
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (tracker.profile != null && !choosingTheme && !choosingReading && !showingAbout && !craving && selectedCoin == null && !addingHabit && newAchievement == null && reviewDay == null) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    // Large text: only the selected tab shows its label, so labels never get cut off.
                    val largeText = isLargeText()
                    Tab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tab = item },
                            icon = {
                                Icon(painterResource(item.icon), contentDescription = if (largeText) item.label else null,
                                    modifier = Modifier.size(26.dp))
                            },
                            label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            alwaysShowLabel = !largeText,
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primary,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).imePadding()) {
            val profile = tracker.profile
            when {
                profile == null || addingHabit -> Onboarding(
                    cancel = if (addingHabit) ({ addingHabit = false; addingHabitAs = null }) else null,
                    start = addingHabitAs
                ) {
                    save(tracker.addHabit(it))
                    addingHabit = false
                    addingHabitAs = null
                    tab = Tab.TODAY
                }
                reviewDay != null -> DayReview(tracker, reviewDay, saveDay) { reviewDate = null }
                newAchievement != null && !gameHourOverCraving -> key(newAchievement) {
                    AchievementDetail(newAchievement, tracker, newlyUnlocked = true, back = dismissUnlock)
                }
                showingAbout -> AboutWeanIt { showingAbout = false }
                choosingReading -> ReadingSettings(
                    current = tracker.reading,
                    dark = dark,
                    theme = tracker.theme,
                    cancel = { choosingReading = false },
                    apply = {
                        save(tracker.copy(reading = it))
                        choosingReading = false
                    }
                )
                choosingTheme -> ThemePicker(
                    current = tracker.theme,
                    dark = dark,
                    reading = tracker.reading,
                    cancel = { choosingTheme = false },
                    applyTheme = {
                        save(tracker.copy(theme = it))
                        choosingTheme = false
                    }
                )
                craving -> Craving(profile, tracker.clockFormat, ::checkGameHour, usedTool = {
                    saveWithCoins(tracker.copy(profile = profile.withCravingToolUse(todayDate())))
                }, openWalkRequest = walkRequest) { craving = false; walkRequest = 0 }
                tab == Tab.TODAY -> Column(Modifier.fillMaxSize()) {
                    HabitSwitcher(tracker) { save(tracker.switchHabit(it)) }
                    Box(Modifier.weight(1f)) {
                        key(today, when (profile.habit) {
                            Habit.VAPING -> profile.copy(vape = null)
                            Habit.WEED -> profile.copy(weed = null)
                            else -> profile
                        }) {
                            if (profile.habit == Habit.ALCOHOL) {
                                AlcoholToday(tracker, today, saveDay, craving = { craving = true }, review = { reviewDate = it },
                                    setGoals = { save(tracker.copy(profile = profile.copy(alcoholGoals = it))) })
                            } else if (profile.habit == Habit.VAPING) {
                                VapeToday(tracker, today, saveDay, craving = { craving = true }, review = { reviewDate = it }) { setup ->
                                    save(tracker.copy(profile = profile.copy(vape = setup)))
                                }
                            } else {
                                Today(tracker, today, saveDay, { craving = true }, saveTobacco = { setup ->
                                    save(tracker.copy(profile = profile.copy(
                                        tobacco = setup, product = setup.product.name, costPerPouch = setup.costPerUse
                                    )))
                                }, review = { reviewDate = it }, saveWeed = { setup ->
                                    save(tracker.copy(profile = profile.copy(weed = setup)))
                                }, addTobacco = {
                                    addingHabitAs = Habit.CIGARETTES
                                    addingHabit = true
                                })
                            }
                        }
                    }
                }
                tab == Tab.PROGRESS -> Progress(tracker, today, save, saveDay)
                tab == Tab.COINS -> Coins(tracker, selectedCoin, gameHourEarned, activityCoinsEarned) { selectedCoin = it }
                tab == Tab.SETTINGS -> Screen {
                    Header("Settings")
                    HabitSettings(tracker, save) { addingHabit = true }
                    GoalsSettings(tracker, saveWithCoins)
                    Panel {
                        CenteredHeading("Clock format", MaterialTheme.typography.titleMedium)
                        ClockFormat.entries.forEach { format ->
                            Choice(format.label, tracker.clockFormat == format) {
                                save(tracker.copy(clockFormat = format))
                            }
                        }
                    }
                    Panel {
                        CenteredHeading("Appearance", MaterialTheme.typography.titleMedium)
                        // Visual Aid Mode only works in light mode, so Light is locked on while it is enabled.
                        // The saved choice is kept and comes back when Visual Aid Mode is turned off.
                        val visualAid = tracker.reading.visualAidMode
                        Appearance.entries.forEach { appearance ->
                            val selected = if (visualAid) appearance == Appearance.LIGHT else tracker.appearance == appearance
                            Choice(appearance.label, selected) {
                                if (visualAid && appearance != Appearance.LIGHT) appearanceLocked = true
                                else save(tracker.copy(appearance = appearance))
                            }
                        }
                        if (visualAid) Body("Visual Aid Mode always uses Light. Your usual appearance comes back when you turn it off.")
                        Secondary("Choose theme") { choosingTheme = true }
                        Body("Current theme · ${tracker.theme.label}")
                        Secondary("Reading and visual accessibility") { choosingReading = true }
                    }
                    GameHighScoreSettings()
                    CheckInReminderSetting()
                    BackupRestoreSettings()
                    Secondary("About Wean It") { showingAbout = true }
                    DiscordLink()

                }
            }
            if (tracker.profile != null) GoalNoticeHost(
                tracker, today, minute, paused = craving || newAchievement != null || addingHabit || streakShowing,
                modifier = Modifier.align(Alignment.TopCenter)
            )
            if (tracker.profile != null) StreakPopup(
                tracker, today, paused = craving || newAchievement != null || addingHabit,
                onShowingChange = { streakShowing = it },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
    if (tracker.profile != null && !tracker.goalsIntroSeen && tracker.goalsEnabled && tab == Tab.TODAY &&
        !addingHabit && !craving && newAchievement == null && reviewDay == null
    ) GoalsIntro { save(tracker.copy(goalsIntroSeen = true)) }
    if (appearanceLocked) AlertDialog(
        onDismissRequest = { appearanceLocked = false },
        title = { Text("Not available in Visual Aid Mode") },
        text = {
            Text("Dark mode and the device setting can't be used while Visual Aid Mode is on, because the pale " +
                "background colours only work in light mode. To use them, turn off Visual Aid Mode in Reading " +
                "and visual accessibility.")
        },
        confirmButton = { TextButton(onClick = { appearanceLocked = false }) { Text("OK") } }
    )
    if (gameHourOverCraving) {
        Dialog(
            onDismissRequest = dismissUnlock,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(Modifier.fillMaxWidth().padding(16.dp), shape = MaterialTheme.shapes.large) {
                AchievementDetail(CoinMilestone.GAME_HOUR, tracker, newlyUnlocked = true, back = dismissUnlock)
            }
        }
    }
}

@Composable
internal fun Screen(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

@Composable
internal fun Header(title: String, subtitle: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        CenteredHeading(title, MaterialTheme.typography.headlineLarge)
        if (subtitle.isNotEmpty()) Text(
            subtitle,
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun CenteredHeading(text: String, style: TextStyle = LocalTextStyle.current) {
    // Marked as a heading so TalkBack users can jump between sections. No visual change.
    Text(text, modifier = Modifier.fillMaxWidth().spoken(text).semantics { heading() }, style = style, textAlign = TextAlign.Center)
}

/** How TalkBack should say [text]: the " · " separators become pauses instead of being read as "middle dot". */
internal fun spokenText(text: String): String = text.replace(" · ", ", ").replace("·", ",")

/** Gives TalkBack the [spokenText] version of [text] when it contains separators. No visual change. */
internal fun Modifier.spoken(text: String): Modifier =
    if ('·' in text) semantics { contentDescription = spokenText(text) } else this

@Composable
internal fun Body(text: String) {
    Text(text, Modifier.spoken(text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().then(modifier),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        // When panels match the background (Visual Aid Mode), a thin outline keeps them distinct.
        border = if (colors.surface == colors.background) BorderStroke(1.dp, colors.outlineVariant) else null
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun Primary(label: String, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth()) { Text(label, Modifier.spoken(label)) }
}

@Composable
internal fun Secondary(label: String, action: () -> Unit) {
    Primary(label, action)
}

@Composable
internal fun Field(label: String, value: String, prefix: String = "", change: (String) -> Unit) {
    OutlinedTextField(
        value, change, modifier = Modifier.fillMaxWidth(),
        label = { Text(label) }, singleLine = true,
        prefix = if (prefix.isEmpty()) null else ({ Text(prefix) }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.secondary,
            focusedLabelColor = MaterialTheme.colorScheme.secondary,
            cursorColor = MaterialTheme.colorScheme.secondary
        )
    )
}

private const val DISCORD_INVITE = "https://discord.gg/9uepVg5Kb5"

/** A centred Discord logo at the bottom of Settings. Tapping it opens the Wean It Discord server. */
@Composable
private fun DiscordLink() {
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
        IconButton(
            onClick = {
                runCatching {
                    context.startActivity(
                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(DISCORD_INVITE))
                    )
                }
            },
            modifier = Modifier.size(64.dp)
        ) {
            // No visible text, but TalkBack still says where the button goes.
            Image(
                painter = painterResource(R.drawable.ic_discord),
                contentDescription = "Join the Wean It Discord",
                modifier = Modifier.size(44.dp)
            )
        }
    }
}
