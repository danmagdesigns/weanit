package com.example.weanit

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.util.Calendar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class CravingGame(val key: String, val title: String) {
    BUTTERFLY("firefly", "Butterfly Run"),
    FOUNDRY("foundry", "Stack & Settle"),
    PENGUIN("penguin", "Penguin Fling"),
    NIGHT("night_shift", "Night Shift"),
    WORM("weany_worm", "Weany Worm"),
    SOLITAIRE("solitaire", "Wean It Solitaire");

    fun scoreLabel(score: Int): String = if (this == PENGUIN) penguinDistance(score) else "$score pts"

    val checkInPrefix get() = "${key}_check_in_"
}

internal data class GameCheckIn(
    val timestamp: Long,
    val habit: String,
    val rating: Int,
    val playedMillis: Long,
    val bestScore: Int,
    val game: CravingGame?,
    val recordedByDate: Boolean = false
)

private const val CRAVING_GAME_PREFS = "craving_games"
private const val GAME_HOUR_EARNED = "game_hour_earned"

/** Game Hour needs this much play in a single day, across every game and habit. */
internal const val GAME_HOUR_MILLIS = 3_600_000L

/** Play time for each date, added up across every game and every habit. */
internal fun dailyPlayTotals(saved: Map<String, *>): Map<String, Long> {
    val dailyPrefixes = CravingGame.entries.flatMap { game ->
        Habit.entries.map { habit -> "${game.key}_daily_${habit.name}_" }
    }
    val totals = mutableMapOf<String, Long>()
    for ((key, millis) in saved) {
        if (millis !is Long || millis <= 0 || dailyPrefixes.none {
                key.length == it.length + 10 && key.startsWith(it)
            }) continue
        val date = key.takeLast(10)
        totals[date] = (totals[date] ?: 0L) + millis
    }
    return totals
}

internal fun gameHourReached(saved: Map<String, *>): Boolean =
    dailyPlayTotals(saved).values.any { it >= GAME_HOUR_MILLIS }

/** Today's play time towards Game Hour. It starts again from zero each day. */
internal fun playedToday(context: Context, today: String = todayDate()): Long =
    dailyPlayTotals(context.applicationContext.getSharedPreferences(CRAVING_GAME_PREFS, Context.MODE_PRIVATE).all)[today] ?: 0L

internal fun unlockGameHour(context: Context): Boolean {
    val prefs = context.applicationContext.getSharedPreferences(CRAVING_GAME_PREFS, Context.MODE_PRIVATE)
    if (prefs.getBoolean(GAME_HOUR_EARNED, false)) return false
    if (!gameHourReached(prefs.all)) return false
    prefs.edit().putBoolean(GAME_HOUR_EARNED, true).apply()
    return true
}

internal fun isGameHourUnlocked(context: Context): Boolean =
    context.applicationContext.getSharedPreferences(CRAVING_GAME_PREFS, Context.MODE_PRIVATE)
        .getBoolean(GAME_HOUR_EARNED, false)

internal class CravingGameStore(
    context: Context,
    private val game: CravingGame,
    private val onRunCompleted: () -> Unit = {}
) {
    private val prefs = context.applicationContext.getSharedPreferences(CRAVING_GAME_PREFS, Context.MODE_PRIVATE)

    var foundrySoundEnabled: Boolean
        get() = prefs.getBoolean("foundry_sound_enabled", true)
        set(enabled) { prefs.edit().putBoolean("foundry_sound_enabled", enabled).apply() }

    var penguinSoundEnabled: Boolean
        get() = prefs.getBoolean("penguin_sound_enabled", true)
        set(enabled) { prefs.edit().putBoolean("penguin_sound_enabled", enabled).apply() }

    var nightSoundEnabled: Boolean
        get() = prefs.getBoolean("night_shift_sound_enabled", true)
        set(enabled) { prefs.edit().putBoolean("night_shift_sound_enabled", enabled).apply() }

    var wormSoundEnabled: Boolean
        get() = prefs.getBoolean("weany_worm_sound_enabled", true)
        set(enabled) { prefs.edit().putBoolean("weany_worm_sound_enabled", enabled).apply() }

    var solitaireSoundEnabled: Boolean
        get() = prefs.getBoolean("solitaire_sound_enabled", true)
        set(enabled) { prefs.edit().putBoolean("solitaire_sound_enabled", enabled).apply() }

    val highScore get() = prefs.getInt("${game.key}_best", 0)

    private val completedRunKey get() = "${game.key}_completed_run"

    val recordToBeat: Int?
        get() = highScore.takeIf { it > 0 || prefs.getBoolean(completedRunKey, false) }

    fun markRunCompleted() {
        if (!prefs.getBoolean(completedRunKey, false)) prefs.edit().putBoolean(completedRunKey, true).apply()
        onRunCompleted()
    }

    fun resetHighScore() {
        prefs.edit().remove("${game.key}_best").remove(completedRunKey).apply()
    }
    val playedMillis get() = prefs.getLong("${game.key}_millis", 0L)

    private fun dailyKey(habit: Habit, date: String) = "${game.key}_daily_${habit.name}_$date"

    fun playedOn(habit: Habit, date: String): Long = prefs.getLong(dailyKey(habit, date), 0L)

    fun reviewedPlayOn(habit: Habit, date: String, labels: Set<String>): Long {
        val tracked = playedOn(habit, date)
        if (tracked > 0) return tracked

        // Older versions kept session durations only when an urge rating was saved.
        val saved = prefs.all
        val dailyPrefix = "${game.key}_daily_"
        val trackedDays = saved.keys.filter { it.startsWith(dailyPrefix) }.map { it.takeLast(10) }.toSet()
        val trackedTotal = saved.entries.sumOf { (key, value) ->
            if (key.startsWith(dailyPrefix) && value is Long) value else 0L
        }
        val unassigned = (playedMillis - trackedTotal).coerceAtLeast(0L)
        if (unassigned == 0L) return 0L

        val formatter = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
        var remaining = unassigned
        var recovered = 0L
        for (entry in history().asReversed()) {
            if (entry.game != game || entry.recordedByDate || entry.playedMillis <= 0L) continue
            val loggedDate = formatter.format(java.util.Date(entry.timestamp))
            if (loggedDate in trackedDays) continue
            if (entry.playedMillis > remaining) continue
            remaining -= entry.playedMillis
            if (loggedDate == date && entry.habit in labels) recovered += entry.playedMillis
        }
        return recovered
    }

    fun savePlay(score: Int, millis: Long, habit: Habit, endedAt: Long = System.currentTimeMillis()) {
        val editor = prefs.edit()
            .putInt("${game.key}_best", maxOf(highScore, score))
            .putLong("${game.key}_millis", playedMillis + millis)
        playTimeByDate(endedAt, millis).forEach { (date, part) ->
            editor.putLong(dailyKey(habit, date), playedOn(habit, date) + part)
        }
        editor.apply()
    }

    fun saveCheckIn(id: String, entry: GameCheckIn) {
        val record = JSONObject()
            .put("timestamp", entry.timestamp)
            .put("habit", entry.habit)
            .put("rating", entry.rating)
            .put("playedMillis", entry.playedMillis)
            .put("bestScore", entry.bestScore)
            .put("recordedByDate", true)
        prefs.edit().putString(game.checkInPrefix + id, record.toString()).apply()
    }

    fun saveBreathingRating(habit: String, rating: Int) {
        val record = JSONObject()
            .put("timestamp", System.currentTimeMillis())
            .put("habit", habit)
            .put("rating", rating)
            .put("playedMillis", 0)
            .put("bestScore", 0)
        prefs.edit().putString("breathing_check_in_" + java.util.UUID.randomUUID(), record.toString()).apply()
    }

    fun history(): List<GameCheckIn> = prefs.all.mapNotNull { (key, value) ->
        val source = CravingGame.entries.firstOrNull { key.startsWith(it.checkInPrefix) }
        if ((source == null && !key.startsWith("breathing_check_in_")) || value !is String) return@mapNotNull null
        runCatching {
            val record = JSONObject(value)
            GameCheckIn(
                record.getLong("timestamp"),
                record.getString("habit"),
                record.getInt("rating"),
                record.getLong("playedMillis"),
                record.getInt("bestScore"),
                source,
                record.optBoolean("recordedByDate")
            )
        }.getOrNull()
    }.sortedByDescending { it.timestamp }
}

internal fun playTimeByDate(
    endedAt: Long, millis: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()
): Map<String, Long> = buildMap {
    val day = Calendar.getInstance(zone)
    val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { timeZone = zone }
    var start = endedAt - millis
    while (start < endedAt) {
        day.timeInMillis = start
        day.add(Calendar.DATE, 1)
        day.set(Calendar.HOUR_OF_DAY, 0)
        day.set(Calendar.MINUTE, 0)
        day.set(Calendar.SECOND, 0)
        day.set(Calendar.MILLISECOND, 0)
        val stop = minOf(endedAt, day.timeInMillis)
        put(date.format(java.util.Date(start)), stop - start)
        start = stop
    }
}

internal fun playTimeLabel(millis: Long): String {
    val seconds = millis / 1000
    return when {
        millis in 1..999 -> "<1s"
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${seconds / 60 % 60}m"
    }
}

@Composable
internal fun CravingHistory(store: CravingGameStore, clock: ClockFormat, back: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activities = remember(context) { ActivityStore(context) }
    val unit = remember(activities) { activities.distanceUnit ?: DistanceUnit.KILOMETRES }
    // Games and breathing ratings, plus walks, stretches, drawing, water and gum, newest first.
    val entries: List<Any> = remember(store, activities) {
        (store.history().map { it.timestamp to it } + activities.logs().map { it.timestamp to it })
            .sortedByDescending { it.first }.map { it.second }
    }
    BackHandler(onBack = back)
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 22.dp),
        contentPadding = PaddingValues(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Header("Craving history") }
        item { Secondary("Back to Craving", back) }
        if (entries.isEmpty()) item { Body("Your saved urge ratings will appear here.") }
        items(entries) { item ->
            if (item is ActivityLog) {
                ActivityHistoryRow(item, clock, unit, activities.waterUnit, activities.bottleMl)
                return@items
            }
            val entry = item as GameCheckIn
            val date = Calendar.getInstance().apply { timeInMillis = entry.timestamp }
            val day = "%04d-%02d-%02d".format(
                java.util.Locale.ROOT,
                date.get(Calendar.YEAR), date.get(Calendar.MONTH) + 1, date.get(Calendar.DAY_OF_MONTH)
            )
            val minute = date.get(Calendar.HOUR_OF_DAY) * 60 + date.get(Calendar.MINUTE)
            Panel {
                Text("${dateLabel(day)} · ${timeLabel(minute, clock)}")
                Body("${entry.habit} · ${entry.game?.title ?: "Breathing"}")
                Text("Urge relief ${entry.rating}/5", style = MaterialTheme.typography.titleMedium)
                entry.game?.let { game ->
                    Body("${playTimeLabel(entry.playedMillis)} played · Best run ${game.scoreLabel(entry.bestScore)}")
                }
            }
        }
    }
}

@Composable
private fun ActivityHistoryRow(
    entry: ActivityLog, clock: ClockFormat, unit: DistanceUnit,
    waterUnit: WaterUnit = WaterUnit.MILLILITRES, bottleMl: Int = 500
) {
    val date = Calendar.getInstance().apply { timeInMillis = entry.timestamp }
    val day = "%04d-%02d-%02d".format(
        java.util.Locale.ROOT, date.get(Calendar.YEAR), date.get(Calendar.MONTH) + 1, date.get(Calendar.DAY_OF_MONTH)
    )
    val minute = date.get(Calendar.HOUR_OF_DAY) * 60 + date.get(Calendar.MINUTE)
    val details = when (entry.kind) {
        ActivityKind.WALK -> buildList {
            add(distanceLabel(entry.distanceMetres, unit))
            if (entry.steps > 0) add("${entry.steps} steps")
            add(playTimeLabel(entry.millis))
            if (entry.treadmill) add("Treadmill")
        }
        ActivityKind.STRETCH -> listOf(
            "${entry.stretches} ${if (entry.stretches == 1) "stretch" else "stretches"}", playTimeLabel(entry.millis)
        )
        ActivityKind.DRAW -> listOf("${playTimeLabel(entry.millis)} drawing")
        ActivityKind.MUSIC -> listOf("${playTimeLabel(entry.millis)} making music")
        ActivityKind.WATER -> listOf("Drank ${waterLabel(entry.waterMl, waterUnit, bottleMl)}")
        ActivityKind.GUM -> listOf(gumLabel(entry.gumPieces))
    }
    Panel {
        Text("${dateLabel(day)} · ${timeLabel(minute, clock)}")
        Body("${entry.habit} · ${entry.kind.title}")
        entry.rating?.let { Text("Urge relief $it/5", style = MaterialTheme.typography.titleMedium) }
        Body(details.joinToString(" · "))
    }
}

@Composable
internal fun GameUrgeRating(
    dismiss: () -> Unit, skip: () -> Unit, title: String = "Has the urge eased?", save: (Int) -> Unit
) {
    var rating by rememberSaveable { mutableIntStateOf(0) }
    // Opens from inside games, which use the normal text size; the rating itself uses the chosen Text size.
    AppTextSize { AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Body("1 = not at all · 5 = a lot")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..5).forEach { value ->
                        FilterChip(
                            modifier = Modifier.weight(1f).semantics { contentDescription = "Urge relief $value out of 5" },
                            selected = rating == value,
                            onClick = { rating = value },
                            label = { Text("$value") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = rating in 1..5, onClick = {
                save(rating)
            }) { Text("Save rating") }
        },
        dismissButton = { TextButton(onClick = skip) { Text("Skip") } }
    ) }
}

@Composable
internal fun GameHighScoreSettings() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var pending by rememberSaveable { mutableStateOf<CravingGame?>(null) }
    var resetGame by rememberSaveable { mutableStateOf<CravingGame?>(null) }
    Panel {
        CenteredHeading("Reset high scores", MaterialTheme.typography.titleMedium)
        CravingGame.entries.forEach { game ->
            Secondary("Reset ${game.title} high score") { pending = game }
        }
    }
    pending?.let { game ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Reset ${game.title} high score?") },
            text = { Text("Are you sure you want to reset this high score to zero?") },
            confirmButton = {
                TextButton(onClick = {
                    CravingGameStore(context, game).resetHighScore()
                    pending = null
                    resetGame = game
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("No") } }
        )
    }
    resetGame?.let { game ->
        AlertDialog(
            onDismissRequest = { resetGame = null },
            title = { Text("High score reset") },
            text = { Text("Your ${game.title} high score has been reset to zero.") },
            confirmButton = { TextButton(onClick = { resetGame = null }) { Text("OK") } }
        )
    }
}

internal fun isGameRecord(score: Int, previousBest: Int?): Boolean = previousBest == null || score > previousBest

@Composable
internal fun GameRecordCelebration(
    score: Int,
    bestAtStart: Int?,
    modifier: Modifier = Modifier,
    soundEnabled: Boolean = true,
    soundDelayMillis: Long = 0L,
    backed: Boolean = false
) {
    if (!isGameRecord(score, bestAtStart)) return

    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val canPlay by rememberUpdatedState(soundEnabled)
    DisposableEffect(Unit) {
        var chime: android.media.MediaPlayer? = null
        val playback = scope.launch {
            delay(soundDelayMillis)
            if (canPlay) {
                chime = android.media.MediaPlayer.create(context, R.raw.penguin_record)?.apply {
                    setVolume(.68f, .68f)
                    start()
                }
            }
        }
        onDispose {
            playback.cancel()
            chime?.release()
        }
    }
    val label = @Composable {
        Text(
            "New Record!!",
            modifier = if (backed) Modifier.padding(horizontal = 12.dp, vertical = 4.dp) else Modifier.fillMaxWidth(),
            color = androidx.compose.ui.graphics.Color(0xFFFFD368),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
    }
    if (backed) {
        Surface(modifier, shape = MaterialTheme.shapes.small, color = androidx.compose.ui.graphics.Color(0xF215374F)) {
            label()
        }
    } else Box(modifier.fillMaxWidth()) { label() }
}

@Composable
internal fun GameOverHeading() {
    CenteredHeading("Game Over!", MaterialTheme.typography.titleLarge)
}

@Composable
internal fun GameResultScore(value: String) {
    CenteredHeading(value, MaterialTheme.typography.headlineSmall)
}
