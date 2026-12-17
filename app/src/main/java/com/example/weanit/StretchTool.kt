package com.example.weanit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay

/** A gentle stretch: what to do, and how long to hold it (each side, where there are two). */
internal data class Stretch(val name: String, val area: String, val steps: List<String>, val holdSeconds: Int, val bothSides: Boolean = false)

internal val STRETCHES = listOf(
    Stretch("Neck tilt", "Neck", listOf(
        "Sit or stand tall with your shoulders relaxed.",
        "Slowly tilt your ear towards your shoulder.",
        "Breathe out and let your shoulder drop away."
    ), 20, bothSides = true),
    Stretch("Shoulder rolls", "Shoulders", listOf(
        "Let your arms hang loosely.",
        "Roll your shoulders up, back and down in big slow circles.",
        "Then roll them forwards."
    ), 30),
    Stretch("Chest opener", "Chest", listOf(
        "Link your fingers behind your back.",
        "Gently straighten your arms and lift your chest.",
        "Keep your chin level and breathe slowly."
    ), 20),
    Stretch("Overhead reach", "Back and sides", listOf(
        "Stand with your feet hip-width apart.",
        "Reach both arms up high, fingers linked, palms to the ceiling.",
        "Stretch tall without arching your lower back."
    ), 20),
    Stretch("Side bend", "Sides", listOf(
        "Stand tall and lift one arm over your head.",
        "Lean gently to the opposite side.",
        "Keep both feet flat on the floor."
    ), 15, bothSides = true),
    Stretch("Seated twist", "Back", listOf(
        "Sit on a chair with your feet flat.",
        "Turn your upper body to one side, holding the back of the chair.",
        "Sit tall and turn a little more each time you breathe out."
    ), 20, bothSides = true),
    Stretch("Hamstring stretch", "Back of legs", listOf(
        "Sit on the edge of a chair with one leg straight out, heel on the floor.",
        "Keep your back straight and lean forwards from your hips.",
        "Stop when you feel a gentle pull behind your knee."
    ), 20, bothSides = true),
    Stretch("Calf stretch", "Calves", listOf(
        "Face a wall with your hands on it.",
        "Step one foot back and press that heel into the floor.",
        "Bend your front knee until you feel the stretch in your back leg."
    ), 20, bothSides = true),
    Stretch("Thigh stretch", "Front of legs", listOf(
        "Hold a wall or chair for balance.",
        "Bend one knee and hold your ankle behind you.",
        "Keep your knees together and stand tall."
    ), 20, bothSides = true),
    Stretch("Wrist and forearm", "Arms", listOf(
        "Hold one arm straight out, palm up.",
        "With your other hand, gently pull your fingers back towards you.",
        "Then turn your palm down and repeat."
    ), 15, bothSides = true),
    Stretch("Hip flexor lunge", "Hips", listOf(
        "Step one foot forwards into a small lunge.",
        "Lower your back knee towards the floor, or onto a cushion.",
        "Gently push your hips forwards, keeping your body upright."
    ), 20, bothSides = true),
    Stretch("Child's pose", "Lower back", listOf(
        "Kneel on the floor and sit back towards your heels.",
        "Walk your hands forwards and rest your forehead down.",
        "Let your back relax and breathe slowly."
    ), 30)
)

/**
 * A list of gentle stretches. Each opens with how to do it and a hold timer; ticking it off counts it.
 * Finishing logs the session (stretches done and time taken) with an urge rating, like the games.
 */
@Composable
internal fun StretchTool(profile: Profile, back: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ActivityStore(context) }
    val startedAt = rememberSaveable { System.currentTimeMillis() }
    var done by rememberSaveable { mutableStateOf(listOf<Int>()) }
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    var rating by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    val records = remember(store, finished) { store.records() }

    fun save(value: Int?) {
        store.save(ActivityLog(
            timestamp = System.currentTimeMillis(), habit = profile.habitName, kind = ActivityKind.STRETCH,
            rating = value, millis = System.currentTimeMillis() - startedAt, stretches = done.size
        ))
        rating = false
        finished = true
    }

    BackHandler {
        if (open != null) open = null else back()
    }
    val current = open?.let(STRETCHES::getOrNull)
    if (current != null) {
        StretchDetail(current, open in done) {
            if (open !in done) done = done + requireNotNull(open)
            open = null
        }
        return
    }
    Screen {
        Header("Stretching", "Go gently. Stop if anything hurts.")
        if (finished) {
            Panel {
                CenteredHeading("Nice work!", MaterialTheme.typography.titleLarge)
                Body("${done.size} ${if (done.size == 1) "stretch" else "stretches"} saved to your craving history.")
                StatBoxes(listOf(
                    Stat("Sessions", "${records.stretchSessions}"),
                    Stat("Total stretches", "${records.totalStretches}")
                ))
            }
            Primary("Back to Craving", back)
            return@Screen
        }
        Panel {
            Text("${done.size} done", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (records.stretchSessions > 0) Body("All time · ${records.totalStretches} stretches over ${records.stretchSessions} sessions")
        }
        Panel {
            STRETCHES.forEachIndexed { index, stretch ->
                Choice("${if (index in done) "✓ " else ""}${stretch.name} · ${stretch.area}", index in done) { open = index }
            }
        }
        if (done.isNotEmpty()) Primary("Finish and save") { rating = true }
        Secondary("Back to Craving", back)
    }
    if (rating) GameUrgeRating(dismiss = { rating = false }, skip = { save(null) }, save = { save(it) })
}

@Composable
private fun StretchDetail(stretch: Stretch, alreadyDone: Boolean, markDone: () -> Unit) {
    val hold = stretch.holdSeconds
    var remaining by rememberSaveable(stretch.name) { mutableIntStateOf(hold) }
    var running by rememberSaveable(stretch.name) { mutableStateOf(false) }
    var side by rememberSaveable(stretch.name) { mutableIntStateOf(1) }
    val vibrator = rememberAppVibrator()
    LaunchedEffect(running) {
        while (running && remaining > 0) {
            delay(1000)
            remaining--
        }
        if (running && remaining == 0) vibrator.pulse(300)
        running = false
    }
    Screen {
        Header(stretch.name, stretch.area)
        Panel {
            stretch.steps.forEachIndexed { index, step -> Body("${index + 1}. $step") }
            if (stretch.bothSides) Body("Then swap and do the other side.")
        }
        Panel {
            if (stretch.bothSides) CenteredHeading(if (side == 1) "First side" else "Second side", MaterialTheme.typography.titleMedium)
            Text(
                if (remaining == 0) "Done" else "${remaining}s",
                Modifier.fillMaxWidth().semantics { contentDescription = if (remaining == 0) "Hold finished" else "$remaining seconds left" },
                style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
            when {
                running -> Primary("Pause") { running = false }
                remaining == 0 && stretch.bothSides && side == 1 -> Primary("Start second side") {
                    side = 2
                    remaining = hold
                    running = true
                }
                remaining == 0 -> Primary("Hold again") { remaining = hold; running = true }
                else -> Primary("Start ${hold}s hold") { running = true }
            }
        }
        Primary(if (alreadyDone) "Back to stretches" else "I've done this stretch", markDone)
    }
}
