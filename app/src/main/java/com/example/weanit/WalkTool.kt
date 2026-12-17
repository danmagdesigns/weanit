package com.example.weanit

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/** Little things to look for or do, so a walk has a point beyond the walk itself. */
private val OUTDOOR_MISSIONS = listOf(
    "Spot three red cars.",
    "Find a bird and watch it for ten seconds.",
    "Count front doors until you find five different colours.",
    "Find something that starts with the letter B.",
    "Notice five different sounds around you.",
    "Find a tree and guess how old it is.",
    "Walk a little faster until the next corner.",
    "Look for a number plate with your age in it.",
    "Find three different flowers or plants.",
    "Look up and spot something you've never noticed before.",
    "Count your steps to the next lamppost.",
    "Find a cloud that looks like an animal.",
    "Take ten slow breaths in time with your steps.",
    "Spot a dog and guess its name.",
    "Walk to a spot you can see in the distance."
)

private val TREADMILL_MISSIONS = listOf(
    "Pick up the pace for one minute, then ease off.",
    "Walk for two whole songs without checking the time.",
    "Count down from 100 in threes.",
    "Name a fruit or vegetable for every letter from A to J.",
    "Roll your shoulders back five times as you walk.",
    "Take ten slow breaths in time with your steps.",
    "Think of five things you're looking forward to.",
    "Walk tall: chin up, shoulders relaxed, for one minute.",
    "Plan your next meal in as much detail as you can.",
    "Name ten animals as fast as you can."
)

private val WALK_TARGETS = listOf(null, 10, 20, 30, 45)

@Composable
internal fun WalkTool(profile: Profile, back: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ActivityStore(context) }
    val state by WalkSession.state.collectAsState()
    var unit by remember { mutableStateOf(store.distanceUnit ?: defaultDistanceUnit(profile.countryCode)) }
    val result = state.result
    BackHandler(onBack = back)
    when {
        state.active -> LiveWalk(state, unit, back)
        result != null -> WalkSummary(result, unit, store) { WalkSession.clear() }
        else -> WalkSetup(profile, store, unit, { unit = it; store.distanceUnit = it }, back)
    }
}

@Composable
private fun WalkSetup(profile: Profile, store: ActivityStore, unit: DistanceUnit, setUnit: (DistanceUnit) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val records = remember(store) { store.records() }
    val stepSensor = remember(context) { WalkSession.hasStepSensor(context) }
    var treadmill by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<Int?>(20) }
    var stepLength by rememberSaveable { mutableStateOf(store.stepLengthCm.toString()) }
    var message by rememberSaveable { mutableStateOf("") }

    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun begin() {
        val length = stepLength.trim().toIntOrNull()?.takeIf { it in STEP_LENGTH_RANGE }
        if (length == null) {
            message = "Enter a step length between ${STEP_LENGTH_RANGE.first} and ${STEP_LENGTH_RANGE.last} cm."
            return
        }
        store.stepLengthCm = length
        val activity = Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACTIVITY_RECOGNITION)
        val location = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        message = when {
            treadmill && !stepSensor -> "This phone has no step counter, so treadmill walks can't be measured. Try an outdoor walk."
            treadmill && !activity -> "Treadmill walks need the physical activity permission to count your steps."
            !treadmill && !location -> "Outdoor walks need location to measure your distance. You can use Treadmill instead."
            else -> ""
        }
        if (message.isEmpty()) WalkSession.start(context, treadmill, target, length, profile.habitName)
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { begin() }

    Screen {
        Header("Walking", "Lock your phone and pop it in your pocket or bag. Wean It keeps counting.")
        Panel {
            CenteredHeading("Your bests", MaterialTheme.typography.titleMedium)
            if (records.walks == 0) Body("Your first walk sets your records.")
            else StatBoxes(listOf(
                Stat("Furthest", distanceLabel(records.furthestWalkMetres, unit)),
                Stat("Longest", playTimeLabel(records.longestWalkMillis)),
                Stat("Most steps", "${records.mostSteps}"),
                Stat("Total walked", distanceLabel(records.totalWalkMetres, unit))
            ))
        }
        Panel {
            CenteredHeading("Where are you walking?", MaterialTheme.typography.titleMedium)
            Choice("Outdoors (GPS and steps)", !treadmill) { treadmill = false; message = "" }
            Choice("Treadmill (steps only)", treadmill) { treadmill = true; message = "" }
            Body(if (treadmill) "Distance comes from your steps and step length." else "Distance comes from GPS. Steps are counted too.")
        }
        Panel {
            CenteredHeading("Time target", MaterialTheme.typography.titleMedium)
            WALK_TARGETS.forEach { minutes ->
                Choice(minutes?.let { "$it minutes" } ?: "No target", target == minutes) { target = minutes }
            }
            Body("Your phone buzzes when you reach it.")
        }
        Panel {
            CenteredHeading("Units", MaterialTheme.typography.titleMedium)
            DistanceUnit.entries.forEach { option -> Choice(option.label, unit == option) { setUnit(option) } }
            Field("Step length (cm)", stepLength) { stepLength = it; message = "" }
            Body("Used for treadmill distance. Most adults are between 65 and 80 cm.")
        }
        MissionCard(treadmill)
        if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
        Primary("Start walk") {
            val needed = buildList {
                if (!treadmill) {
                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                    add(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
                if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACTIVITY_RECOGNITION)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }.filterNot(::granted)
            if (needed.isEmpty()) begin() else permissions.launch(needed.toTypedArray())
        }
        Secondary("Back to Craving", back)
    }
}

@Composable
private fun MissionCard(treadmill: Boolean) {
    val missions = if (treadmill) TREADMILL_MISSIONS else OUTDOOR_MISSIONS
    var index by rememberSaveable(treadmill) { mutableIntStateOf(missions.indices.random()) }
    Panel {
        CenteredHeading("Walk mission", MaterialTheme.typography.titleMedium)
        Text(missions[index % missions.size], Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge)
        Secondary("New mission") {
            index = (missions.indices - (index % missions.size)).random()
        }
    }
}

@Composable
private fun LiveWalk(state: WalkState, unit: DistanceUnit, back: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    var confirmFinish by rememberSaveable { mutableStateOf(false) }
    val elapsed = state.elapsed(now)
    Screen {
        Header(if (state.paused) "Walk paused" else "Walking", if (state.treadmill) "Treadmill" else "Outdoors")
        Panel {
            Text(
                clockLabel(elapsed), Modifier.fillMaxWidth().semantics { contentDescription = "Time ${playTimeLabel(elapsed)}" },
                style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
            StatBoxes(buildList {
                add(Stat("Distance", distanceLabel(state.distanceMetres, unit)))
                add(Stat("Steps", if (state.stepSensor) "${state.steps}" else "Not available"))
            })
            if (!state.treadmill && !state.hasGpsFix) Body("Finding GPS… Distance is estimated from your steps until then.")
            state.targetMinutes?.let { minutes ->
                val total = minutes * 60_000L
                LinearProgressIndicator(
                    progress = { (elapsed.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Target progress" }
                )
                Body(if (elapsed >= total) "Target reached. Brilliant!" else "Target · $minutes minutes")
            }
        }
        MissionCard(state.treadmill)
        if (state.paused) Primary("Resume walk") { WalkSession.resume(context) }
        else Primary("Pause walk") { WalkSession.pause(context) }
        Primary("Finish walk") { confirmFinish = true }
        Body("You can lock your phone. The walk keeps going in the background until you finish it.")
        Secondary("Back to Craving (walk keeps going)", back)
    }
    if (confirmFinish) DialogContent("Finish this walk?", { confirmFinish = false }) {
        Body("${clockLabel(elapsed)} · ${distanceLabel(state.distanceMetres, unit)}")
        DialogSave("Finish walk") {
            confirmFinish = false
            WalkSession.finish(context)
        }
    }
}

@Composable
private fun WalkSummary(result: WalkResult, unit: DistanceUnit, store: ActivityStore, done: () -> Unit) {
    fun rated() = WalkSession.update { it.copy(result = it.result?.copy(rated = true)) }
    Screen {
        Header("Walk complete", if (result.treadmill) "Treadmill" else "Outdoors")
        val records = buildList {
            if (result.newFurthest) add("New furthest walk!")
            if (result.newLongest) add("New longest walk!")
            if (result.newMostSteps) add("New most steps!")
        }
        if (records.isNotEmpty()) Surface(
            color = MaterialTheme.colorScheme.tertiary,
            contentColor = MaterialTheme.colorScheme.onTertiary,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                records.forEach { Text("🏆 $it", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
            }
        }
        Panel {
            StatBoxes(buildList {
                add(Stat("Time", playTimeLabel(result.millis)))
                add(Stat("Distance", distanceLabel(result.distanceMetres, unit)))
                if (result.stepSensor) add(Stat("Steps", "${result.steps}"))
                walkPace(result.millis, result.distanceMetres, unit)?.let { add(Stat("Average pace", it)) }
            })
        }
        Primary("Done", done)
    }
    if (!result.rated) GameUrgeRating(
        dismiss = { rated() },
        skip = { rated() },
        save = { value ->
            store.setRating(result.logId, value)
            rated()
        }
    )
}

/** "12:05" or "1:02:05" for the live walk clock. */
internal fun clockLabel(millis: Long): String {
    val seconds = millis / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Minutes per kilometre or mile, e.g. "12:30 /km". Null for walks too short to give a fair pace. */
internal fun walkPace(millis: Long, metres: Double, unit: DistanceUnit): String? {
    if (metres < 50 || millis <= 0) return null
    val perUnit = if (unit == DistanceUnit.KILOMETRES) 1000.0 else 1609.344
    val seconds = (millis / 1000.0) / (metres / perUnit)
    if (seconds > 99 * 60) return null
    return "%d:%02d /%s".format(seconds.toInt() / 60, seconds.toInt() % 60, if (unit == DistanceUnit.KILOMETRES) "km" else "mi")
}
