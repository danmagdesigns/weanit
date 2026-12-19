package com.example.weanit

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import java.io.File

private val MUSIC_BACKGROUND = Color(0xFF14112B)
private val MUSIC_PANEL = Color(0xFF221D45)
private val MUSIC_TEXT = Color(0xFFF4F1FF)
private val RECORD_RED = Color(0xFFFF4D5E)
private val NOTE_NAMES = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private const val MIN_LOGGED_MUSIC_MILLIS = 10_000L
/** How long to hold a pad before sliding changes its volume instead of tapping it. */
private const val HOLD_FOR_VOLUME_MILLIS = 350L
/** Six down and five up gives each of the 12 keys exactly once. */
private const val MIN_TRANSPOSE = -6
private const val MAX_TRANSPOSE = 5

/** Step-by-step grooves to try in each pack, using its pad names. */
private val BEAT_RECIPES: Map<MusicPack, List<Pair<String, List<String>>>> = mapOf(
    MusicPack.HOUSE to listOf(
        "Garage starter" to listOf(
            "Skippy Kick and Open Hats.",
            "Add Offbeat Bass on the next bar.",
            "Bring in Offbeat Stabs.",
            "On the last beat of every 4 bars, tap FX B for an echo throw."
        ),
        "Deep house" to listOf(
            "Four to Floor and 16th Shaker.",
            "Add Warm Pad and Long Sub.",
            "Hold Mute for one bar, then let go for a drop.",
            "Add Saw Melody once the groove settles."
        ),
        "Breakbeat" to listOf(
            "Garage Break and Hat Rolls.",
            "Add Sub Punches.",
            "Add Chord Arp.",
            "Tap FX A on the snares for single echoes."
        ),
        "The big drop" to listOf(
            "Start with 16th Shaker, Chord Arp and Warm Pad.",
            "Add Hat Rolls and slide the filter pad left to darken it.",
            "Hold Mute for a bar, then let go and add Heavy Thump, Octave Call and Call & Reply.",
            "Swap Call & Reply for Offbeat Pluck after 8 bars."
        ),
        "Chilled bells" to listOf(
            "Set the tempo to 110 BPM and Swing to 25%.",
            "Conga Groove, Warm Pad and Long Sub.",
            "Add Glass Bells.",
            "Hold FX B now and then for drifting echoes."
        )
    ),
    MusicPack.DUBSTEP to listOf(
        "The drop" to listOf(
            "Start with Dark Pad and 8th Hats.",
            "Add Snare Build and Siren Rise for the build.",
            "As the loop restarts, turn off the build, siren and pad, then add Halftime Beat and Quarter Wobble.",
            "Swap Quarter Wobble for Talking Wob or Yoi Growl every 4 bars to keep it moving."
        ),
        "Heavy halftime" to listOf(
            "Stomper and Triplet Hats.",
            "Yoi Growl, then hold Mute for a bar and let go.",
            "Add Screech on top.",
            "Tap FX B on the last beat for an echo throw."
        )
    ),
    MusicPack.DNB to listOf(
        "Liquid roller" to listOf(
            "Two Step and 16th Shaker.",
            "Add Liquid Pad and Rolling Sub.",
            "Bring in Liquid Melody, then Rhodes Keys.",
            "Slide the filter pad left for a breakdown, then let go."
        ),
        "Neuro tear-out" to listOf(
            "Amen Break and Ride Cymbal.",
            "Neuro Stabs, then swap to Reese Wobble after 8 bars.",
            "Add Reverse Swell for the swells.",
            "Hold FX A on the snares."
        )
    ),
    MusicPack.DANCE to listOf(
        "Festival anthem" to listOf(
            "Pumping Pad and Pluck Arp.",
            "Add Drop Build and Big Riser.",
            "Turn the build off as the loop restarts, then add Big Room Kick, Trance Bass, Supersaw Pump and Anthem Lead.",
            "Hold Mute for one beat before each new 4 bars."
        ),
        "Piano house" to listOf(
            "Disco Groove and Shaker.",
            "Piano Stabs and Octave Bass.",
            "Add Ride & Crash.",
            "Tap FX B at the end of every 4 bars."
        )
    ),
    MusicPack.TRAP to listOf(
        "Dirty trap" to listOf(
            "Start with Dark Choir and Bell Melody.",
            "Add Snare Rush for the build.",
            "As the loop restarts, swap to Dirty Knock, Dirty 808 and Rolling Hats.",
            "Hold Mute for one beat before the bar comes back in."
        ),
        "Drill night" to listOf(
            "Drill Groove and Snaps & Rims.",
            "Add 808 Slide and Night Piano.",
            "Bring in Dark Flute.",
            "Swap 808 Slide for 808 Bounce every 4 bars."
        )
    ),
    MusicPack.HIPHOP to listOf(
        "Boom bap classic" to listOf(
            "Boom Bap and Swing Hats.",
            "Add Upright Bass and Dusty Piano.",
            "Drop in Scratch FX.",
            "Tap FX B at the end of every 4 bars."
        ),
        "Lofi study beat" to listOf(
            "Set the tempo to 80 BPM.",
            "Lofi Dusty, Vinyl Crackle and Lofi Guitar.",
            "Add Jazz Keys and Deep Sub.",
            "Slide the filter pad left for a warm, muffled feel."
        )
    ),
    MusicPack.TECHNO to listOf(
        "Warehouse acid" to listOf(
            "Rumble Kick and Offbeat Hats.",
            "Add Acid Squelch and Clank Echo.",
            "Swap to Acid Sweep and let the filter open up.",
            "Add Hypnotic Loop and drag the filter pad slowly right."
        ),
        "Dub techno" to listOf(
            "Four Floor and Ride Cymbal.",
            "Dub Stab and Dark Drone.",
            "Add Dark Pulse.",
            "Hold FX B now and then for long echoes."
        )
    )
)

/**
 * Wean It Music Maker: a 20-pad loop machine. Every loop shares one 16-beat clock, so pads join in time
 * the instant they're tapped and any number can play together. All sounds are made in code (see
 * [MusicSynth]), so tempo, key and swing changes re-make the loops cleanly instead of stretching them.
 */
@Composable
internal fun MusicMakerTool(profile: Profile, back: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { ActivityStore(context) }
    val engine = remember { MusicEngine() }
    val scope = rememberCoroutineScope()
    val startedAt = rememberSaveable { System.currentTimeMillis() }

    var pack by rememberSaveable { mutableStateOf(store.musicPack) }
    var choosingPack by remember { mutableStateOf(false) }
    var bpm by rememberSaveable { mutableIntStateOf(store.musicBpm) }
    var transpose by rememberSaveable { mutableIntStateOf(store.musicTranspose) }
    var major by rememberSaveable { mutableStateOf(store.musicMajor) }
    var swing by rememberSaveable { mutableIntStateOf(store.musicSwing) }
    var onePerRow by rememberSaveable { mutableStateOf(false) }
    var perfectSync by rememberSaveable { mutableStateOf(store.musicPerfectSync) }
    // The pack whose sounds are loaded now. Different from pack while a new pack is being made.
    var loadedPack by remember { mutableStateOf<MusicPack?>(null) }
    var ready by remember { mutableStateOf(false) }
    var made by remember { mutableIntStateOf(0) }
    var updating by remember { mutableStateOf(false) }
    // Bumped on every pad change so the grid redraws; the engine itself holds the on/off state.
    var padsVersion by remember { mutableIntStateOf(0) }
    var muteHeld by remember { mutableStateOf(false) }
    var fxAHeld by remember { mutableStateOf(false) }
    var fxBHeld by remember { mutableStateOf(false) }
    var recordingSince by remember { mutableStateOf<Long?>(null) }
    var notice by remember { mutableStateOf("") }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var showRecipes by rememberSaveable { mutableStateOf(false) }
    var showMixer by rememberSaveable { mutableStateOf(false) }
    val rowVolumes = remember { mutableStateListOf(*Array(MusicRow.entries.size) { 1f }) }
    val padVolumes = remember { mutableStateListOf(*Array(MusicPad.entries.size) { 1f }) }
    var adjustingPad by remember { mutableStateOf<MusicPad?>(null) }
    fun setPadVolume(pad: MusicPad, value: Float) {
        // Snaps to 100% near the middle, so it's easy to get back to normal.
        val volume = value.coerceIn(0f, MusicEngine.MAX_PAD_VOLUME).let { if (abs(it - 1f) < 0.05f) 1f else it }
        padVolumes[pad.ordinal] = volume
        engine.padVolumes[pad.ordinal] = volume
    }
    var progress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(engine) {
        engine.start()
        // Leaving the app stops the music, so it never keeps playing in a pocket.
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                engine.stopAll()
                padsVersion++
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            engine.release()
        }
    }
    LaunchedEffect(perfectSync) {
        engine.perfectSync = perfectSync
        store.musicPerfectSync = perfectSync
    }
    LaunchedEffect(bpm, transpose, swing, pack, major) {
        if (ready && loadedPack == pack) {
            // Same pack: wait until the slider stops moving, so loops aren't re-made on every tiny change.
            delay(350)
            updating = true
        } else if (ready) updating = true
        val bank = withContext(Dispatchers.Default) {
            renderBank(bpm.toDouble(), transpose, swing / 100.0, pack, major) { count -> if (!ready) made = count }
        }
        engine.load(bank)
        loadedPack = pack
        store.musicBpm = bpm
        store.musicPack = pack
        store.musicMajor = major
        store.musicTranspose = transpose
        store.musicSwing = swing
        ready = true
        updating = false
    }
    LaunchedEffect(Unit) {
        var seenChanges = engine.changes
        while (true) {
            withFrameNanos {
                progress = engine.progress
                // Waiting pads that just started or stopped on the downbeat need redrawing.
                if (engine.changes != seenChanges) {
                    seenChanges = engine.changes
                    padsVersion++
                }
            }
        }
    }
    LaunchedEffect(notice) {
        if (notice.isNotEmpty()) {
            delay(3000)
            notice = ""
        }
    }

    fun saveRecording(file: File) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { saveRecordingToPhone(context, file).also { file.delete() } }
            notice = if (saved) "Saved to your phone's Music > Wean It folder" else "Couldn't save the recording"
        }
    }
    var pendingRecording by remember { mutableStateOf<File?>(null) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val file = pendingRecording ?: return@rememberLauncherForActivityResult
        pendingRecording = null
        if (allowed) saveRecording(file) else {
            file.delete()
            notice = "Wean It needs storage permission to save recordings"
        }
    }
    fun finishRecording() {
        val file = engine.stopRecording() ?: return
        recordingSince = null
        if (needsGalleryPermission(context)) {
            pendingRecording = file
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else saveRecording(file)
    }
    fun leave() {
        finishRecording()
        engine.stopAll()
        if (System.currentTimeMillis() - startedAt >= MIN_LOGGED_MUSIC_MILLIS) leaving = true else back()
    }
    fun log(rating: Int?) {
        store.save(ActivityLog(
            timestamp = System.currentTimeMillis(), habit = profile.habitName, kind = ActivityKind.MUSIC,
            rating = rating, millis = System.currentTimeMillis() - startedAt
        ))
        back()
    }
    fun toggle(pad: MusicPad) {
        // A new pack is still being made: ignore taps, so the old pack's sound can't slip out.
        if (loadedPack != pack) return
        if (engine.isWaiting(pad) && !engine.waitingToStart(pad)) {
            // Its stop was lined up; tapping again stops it now.
            engine.stopNow(pad)
        } else if (engine.isWaiting(pad)) {
            // Tapping a pad waiting to start changes your mind.
            engine.cancelWaiting(pad)
            if (onePerRow) MusicPad.entries.filter { it.row == pad.row && it != pad }.forEach { engine.cancelWaiting(it) }
        } else {
            val on = !engine.isOn(pad)
            if (on && onePerRow) MusicPad.entries.filter { it.row == pad.row && it != pad && engine.isOn(it) }
                .forEach { engine.stopAtLoopEnd(it) }
            engine.request(pad, on)
        }
        padsVersion++
    }
    BackHandler { leave() }

    Surface(Modifier.fillMaxSize(), color = MUSIC_BACKGROUND, contentColor = MUSIC_TEXT) {
        if (!ready) {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Making your sounds…", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { made / MusicPad.entries.size.toFloat() },
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Making sounds, $made of 20" }
                )
            }
            return@Surface
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { leave() }) { Text("← Back", color = MUSIC_TEXT) }
                Text("Music Maker", Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("$bpm BPM", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.labelLarge)
            }
            // Genre packs: each fills the 20 pads with its own sounds, at its usual tempo.
            Box {
                Button(
                    onClick = { choosingPack = true }, Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MUSIC_PANEL, contentColor = MUSIC_TEXT)
                ) { Text("Pack: ${pack.label}  ▾", fontWeight = FontWeight.Bold) }
                DropdownMenu(choosingPack, { choosingPack = false }) {
                    MusicPack.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text("${if (option == pack) "✓ " else ""}${option.label} · ${option.bpm} BPM") },
                            onClick = {
                                choosingPack = false
                                if (option != pack) {
                                    // A fresh start: everything stops and the old sounds are dropped straight away.
                                    engine.unload()
                                    for (i in padVolumes.indices) padVolumes[i] = 1f
                                    padsVersion++
                                    pack = option
                                    bpm = option.bpm
                                    transpose = 0
                                    swing = option.defaultSwing
                                    major = option.defaultMajor
                                }
                            }
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TransportButton("■ Stop", false, Modifier.weight(1f), tap = {
                    engine.stopAll()
                    padsVersion++
                })
                TransportButton("Mute", muteHeld, Modifier.weight(1f), hold = { held -> muteHeld = held; engine.muted = held })
                TransportButton("FX A", fxAHeld, Modifier.weight(1f), hold = { held -> fxAHeld = held; engine.fxA = held })
                TransportButton("FX B", fxBHeld, Modifier.weight(1f), hold = { held -> fxBHeld = held; engine.fxB = held })
                TransportButton(if (recordingSince != null) "● Stop rec" else "● Rec", recordingSince != null, Modifier.weight(1.3f),
                    activeColour = RECORD_RED, tap = {
                        if (recordingSince != null) finishRecording() else {
                            engine.startRecording(File(context.cacheDir, "jam-${System.currentTimeMillis()}.wav"))
                            recordingSince = System.currentTimeMillis()
                        }
                    })
            }
            recordingSince?.let { since ->
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(since) {
                    while (true) {
                        now = System.currentTimeMillis()
                        delay(500)
                    }
                }
                Text("Recording · ${clockLabel(now - since)}", color = RECORD_RED, fontWeight = FontWeight.Bold)
            }
            if (notice.isNotEmpty()) Text(notice, fontWeight = FontWeight.Bold)

            // The 20 pads: five rows of four.
            padsVersion
            MusicRow.entries.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MusicPad.entries.filter { it.row == row }.forEach { pad ->
                        val waiting = engine.isWaiting(pad)
                        LoopPad(
                            pad, pack.label(pad), engine.isOn(pad), waiting, waiting && engine.waitingToStart(pad),
                            loadedPack == pack, { progress }, Modifier.weight(1f),
                            volume = padVolumes[pad.ordinal], adjusting = adjustingPad == pad,
                            setVolume = { setPadVolume(pad, it) }, adjust = { adjustingPad = if (it) pad else null }
                        ) { toggle(pad) }
                    }
                }
            }
            if (loadedPack != pack) Text("Loading ${pack.label}…", style = MaterialTheme.typography.labelLarge)
            else if (updating) Text("Updating sounds…", style = MaterialTheme.typography.labelLarge)

            FilterPad(engine)

            Surface(color = MUSIC_PANEL, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Stepper("Tempo", "$bpm BPM", { bpm = (bpm - 1).coerceAtLeast(MusicSynth.MIN_BPM) }) {
                        bpm = (bpm + 1).coerceAtMost(MusicSynth.MAX_BPM)
                    }
                    Slider(
                        value = bpm.toFloat(), onValueChange = { bpm = it.toInt() },
                        valueRange = MusicSynth.MIN_BPM.toFloat()..MusicSynth.MAX_BPM.toFloat(),
                        modifier = Modifier.semantics { contentDescription = "Tempo $bpm BPM" }
                    )
                    // All 12 keys, each major or minor: the arrows go round every note once.
                    Stepper("Key", "${NOTE_NAMES[(pack.keyRoot + transpose + 12) % 12]} ${if (major) "major" else "minor"}",
                        { transpose = if (transpose <= MIN_TRANSPOSE) MAX_TRANSPOSE else transpose - 1 }) {
                        transpose = if (transpose >= MAX_TRANSPOSE) MIN_TRANSPOSE else transpose + 1
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !major, onClick = { major = false }, label = { Text("Minor") },
                            modifier = Modifier.semantics { stateDescription = if (!major) "Selected" else "Not selected" }
                        )
                        FilterChip(
                            selected = major, onClick = { major = true }, label = { Text("Major") },
                            modifier = Modifier.semantics { stateDescription = if (major) "Selected" else "Not selected" }
                        )
                    }
                    Text(
                        "${pack.label} sounds best in ${if (pack.defaultMajor) "major" else "minor"}. Minor is darker, major is brighter and happier.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Swing · $swing%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = swing.toFloat(), onValueChange = { swing = it.toInt() }, valueRange = 0f..50f,
                        modifier = Modifier.semantics { contentDescription = "Swing $swing percent" }
                    )
                    FilterChip(
                        selected = onePerRow, onClick = { onePerRow = !onePerRow },
                        label = { Text("One loop per row") },
                        modifier = Modifier.semantics { stateDescription = if (onePerRow) "On" else "Off" }
                    )
                    Text(
                        if (onePerRow) "Tapping a pad swaps out the other loop in its row." else "Stack as many loops as you like.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    FilterChip(
                        selected = perfectSync, onClick = { perfectSync = !perfectSync },
                        label = { Text("Perfect sync") },
                        modifier = Modifier.semantics { stateDescription = if (perfectSync) "On" else "Off" }
                    )
                    Text(
                        if (perfectSync) "New loops wait for the next loop to start, then come in from the top, right on the beat. " +
                            "Tap early to line them up. A waiting pad has a white outline; tap it again to cancel. " +
                            "Stopping is instant, but while a loop is lined up, stopping lines up too, so the swap lands together. " +
                            "Tap a lined-up stop again to stop it now."
                        else "Loops start the moment you tap, joining in wherever the beat is.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { showMixer = !showMixer }, Modifier.weight(1f)) { Text(if (showMixer) "Hide mixer" else "Mixer") }
                FilledTonalButton(onClick = { showRecipes = !showRecipes }, Modifier.weight(1f)) { Text(if (showRecipes) "Hide recipes" else "Beat recipes") }
            }
            if (showMixer) Surface(color = MUSIC_PANEL, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(12.dp)) {
                    MusicRow.entries.forEach { row ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(row.label, Modifier.width(64.dp), color = Color(row.colour))
                            Slider(
                                value = rowVolumes[row.ordinal],
                                onValueChange = { value ->
                                    rowVolumes[row.ordinal] = value
                                    engine.rowVolumes[row.ordinal] = value
                                },
                                valueRange = 0f..1f,
                                modifier = Modifier.weight(1f).semantics { contentDescription = "${row.label} volume ${(rowVolumes[row.ordinal] * 100).toInt()} percent" }
                            )
                        }
                    }
                }
            }
            if (showRecipes) BEAT_RECIPES.getValue(pack).forEach { (title, steps) ->
                Surface(color = MUSIC_PANEL, shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        steps.forEachIndexed { index, step -> Text("${index + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            Text(
                "Tap pads to turn loops on and off. Hold a pad and slide up or down to change its volume. " +
                    "Hold Mute for a drop, and hold FX A or FX B for echoes. " +
                    "Record saves your jam to your phone's Music folder.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    if (leaving) GameUrgeRating(dismiss = { leaving = false }, skip = { log(null) }, save = { log(it) })
}

@Composable
private fun LoopPad(
    pad: MusicPad, label: String, on: Boolean, waiting: Boolean, waitingToStart: Boolean, enabled: Boolean,
    progress: () -> Float, modifier: Modifier, volume: Float, adjusting: Boolean,
    setVolume: (Float) -> Unit, adjust: (Boolean) -> Unit, toggle: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val currentVolume by rememberUpdatedState(volume)
    val colour = Color(pad.row.colour)
    val shape = RoundedCornerShape(12.dp)
    // A pad waiting to start glows half-lit and pulses with the beat; one waiting to stop keeps playing until the loop ends.
    val fill = when {
        on -> colour
        waitingToStart -> colour.copy(alpha = 0.45f + 0.25f * kotlin.math.sin(progress() * 2 * Math.PI.toFloat() * 16).coerceAtLeast(0f))
        else -> colour.copy(alpha = 0.18f)
    }
    Box(
        modifier.aspectRatio(1f).clip(shape)
            .background(if (enabled) fill else colour.copy(alpha = 0.08f))
            .border(if (waiting) 3.dp else 1.dp, if (waiting) Color.White else colour.copy(alpha = if (on) 1f else 0.4f), shape)
            .semantics {
                role = Role.Button
                contentDescription = "${pad.row.label} $label"
                stateDescription = when {
                    !enabled -> "Loading"
                    waiting && waitingToStart -> "Starts at the next loop"
                    waiting -> "Stops at the end of this loop"
                    on -> "Playing"
                    else -> "Off"
                } + if (volume != 1f) ", volume ${(volume * 100).roundToInt()} percent" else ""
                customActions = listOf(
                    CustomAccessibilityAction("Louder") { setVolume(volume + 0.1f); true },
                    CustomAccessibilityAction("Quieter") { setVolume(volume - 0.1f); true }
                )
                onClick(label = if (on) "Stop loop" else "Play loop") { toggle(); true }
            }
            // Reacts on touch-down for a tight, instant feel; each pad handles its own finger, so several can be tapped at once.
            // a11y: TalkBack uses the onClick in the semantics block above instead of this touch handler.
            .pointerInput(pad) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    // A quick tap turns the loop on or off. Holding switches to volume: slide up for louder, down for quieter.
                    var released = false
                    withTimeoutOrNull(HOLD_FOR_VOLUME_MILLIS) {
                        while (!released) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) {
                                change?.consume()
                                released = true
                            }
                        }
                    }
                    if (released) {
                        toggle()
                        return@awaitEachGesture
                    }
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    adjust(true)
                    val startY = down.position.y
                    val startVolume = currentVolume
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        // Sliding one and a half pad-heights covers the whole range.
                        setVolume(startVolume - (change.position.y - startY) / (size.height * 1.5f) * MusicEngine.MAX_PAD_VOLUME)
                    }
                    adjust(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (on) {
            // a11y: the loop's position ring is decoration; the pad says "Playing".
            Canvas(Modifier.fillMaxSize(0.55f)) {
                val width = size.minDimension * 0.16f
                drawCircle(Color.Black.copy(alpha = 0.25f), style = Stroke(width))
                drawArc(Color(0xFF14112B), -90f, 360f * progress(), false, style = Stroke(width, cap = StrokeCap.Round))
            }
        }
        if (adjusting || volume != 1f) {
            // The pad's volume: a bar up the side, and the percentage while you're adjusting it.
            Box(
                Modifier.align(Alignment.CenterStart).padding(start = 3.dp).width(4.dp).fillMaxHeight(0.8f)
                    .background(Color.Black.copy(alpha = 0.25f), RoundedCornerShape(2.dp))
            ) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .fillMaxHeight((volume / MusicEngine.MAX_PAD_VOLUME).coerceIn(0f, 1f))
                        .background(if (on) Color(0xFF14112B) else Color.White, RoundedCornerShape(2.dp))
                )
            }
        }
        if (adjusting) Text(
            "${(volume * 100).roundToInt()}%", Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
            color = if (on) Color(0xFF14112B) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold
        )
        Text(
            label, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp, start = 2.dp, end = 2.dp),
            color = if (on) Color(0xFF14112B) else colour, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, maxLines = 2
        )
    }
}

/** A transport button: either a normal tap, or a hold (pressed = on, released = off). */
@Composable
private fun TransportButton(
    label: String, active: Boolean, modifier: Modifier, activeColour: Color = Color(0xFF8C7CFF),
    tap: (() -> Unit)? = null, hold: ((Boolean) -> Unit)? = null
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.height(52.dp).clip(shape).background(if (active) activeColour else MUSIC_PANEL)
            .semantics {
                role = Role.Button
                contentDescription = label
                if (hold != null) stateDescription = if (active) "On" else "Off"
                // TalkBack can't hold a button, so a double-tap switches hold buttons on and off instead.
                onClick { if (hold != null) hold(!active) else tap?.invoke(); true }
            }
            // a11y: TalkBack uses the onClick in the semantics block above instead of this touch handler.
            .pointerInput(label, hold != null) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    if (hold != null) {
                        hold(true)
                        waitForUpOrCancellation()
                        hold(false)
                    } else {
                        tap?.invoke()
                        waitForUpOrCancellation()
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontWeight = FontWeight.Bold, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Stepper(label: String, value: String, down: () -> Unit, up: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        FilledTonalButton(onClick = down, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)
            .semantics { contentDescription = "Lower $label" }) { Text("−") }
        Text(value, Modifier.width(96.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
        FilledTonalButton(onClick = up, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(40.dp)
            .semantics { contentDescription = "Raise $label" }) { Text("+") }
    }
}

/**
 * The filter pad: drag left to darken the mix (low-pass), right to thin it out (high-pass), and up
 * for a sharper, resonant sound. Letting go springs it back to off.
 */
@Composable
private fun FilterPad(engine: MusicEngine) {
    var touch by remember { mutableStateOf<Offset?>(null) }
    val label = when {
        touch == null -> "Filter · touch and drag"
        engine.filterX < -0.08f -> "Low-pass filter"
        engine.filterX > 0.08f -> "High-pass filter"
        else -> "Filter off"
    }
    Text(label, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
    Box(
        Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp)).background(MUSIC_PANEL)
            // a11y: the filter is a performance effect for dragging; the music works fully without it.
            .semantics { contentDescription = "Filter pad. Drag left to darken, right to thin out, up for a sharper sound." }
            .pointerInput(Unit) {
                awaitEachGesture {
                    fun apply(point: Offset) {
                        val x = (point.x / size.width).coerceIn(0f, 1f)
                        val y = (point.y / size.height).coerceIn(0f, 1f)
                        engine.filterX = x * 2 - 1
                        engine.filterY = 1 - y
                        touch = Offset(x, y)
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    apply(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        apply(change.position)
                    }
                    engine.filterX = 0f
                    engine.filterY = 0f
                    touch = null
                }
            }
    ) {
        // a11y: drawing for the filter pad above, which is described.
        Canvas(Modifier.fillMaxSize()) {
            drawLine(Color.White.copy(alpha = 0.12f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height))
            val point = touch ?: return@Canvas
            val centre = Offset(point.x * size.width, point.y * size.height)
            drawCircle(Brush.radialGradient(listOf(Color(0xFFE040FB), Color.Transparent), centre, 90f), 90f, centre)
            drawCircle(Color(0xFF8C7CFF), 26f, centre)
            drawCircle(Color.White, 26f, centre, style = Stroke(4f))
        }
    }
}
