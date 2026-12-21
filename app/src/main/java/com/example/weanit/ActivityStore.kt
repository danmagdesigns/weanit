package com.example.weanit

import android.content.Context
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/** The hands-on craving tools that keep their own logs and records, like the games do. */
internal enum class ActivityKind(val key: String, val title: String) {
    WALK("walk", "Walking"),
    STRETCH("stretch", "Stretching"),
    DRAW("draw", "Drawing"),
    MUSIC("music", "Music Maker"),
    WATER("water", "Water"),
    GUM("gum", "Gum")
}

/** One finished walk, stretch session or drawing session. [rating] is null when the urge rating was skipped. */
internal data class ActivityLog(
    val timestamp: Long,
    val habit: String,
    val kind: ActivityKind,
    val rating: Int?,
    val millis: Long,
    val distanceMetres: Double = 0.0,
    val steps: Int = 0,
    val stretches: Int = 0,
    val treadmill: Boolean = false,
    /** Water logged with the Water tool, always stored in ml. */
    val waterMl: Double = 0.0,
    /** Pieces logged with the Gum tool. */
    val gumPieces: Int = 0,
    /** The measurement a water log was typed in, so editing shows it the same way. */
    val waterUnitKey: String? = null,
    /** The bottle size used, for water logged in bottles. */
    val bottleSizeMl: Int? = null,
    /** The saved log's id, filled in when logs are read back. Empty for a log not saved yet. */
    val id: String = ""
)

/** Personal bests and totals, worked out from the saved logs so they can never drift out of step. */
internal data class ActivityRecords(
    val walks: Int = 0,
    val furthestWalkMetres: Double = 0.0,
    val longestWalkMillis: Long = 0L,
    val mostSteps: Int = 0,
    val totalWalkMetres: Double = 0.0,
    val totalSteps: Long = 0L,
    val stretchSessions: Int = 0,
    val totalStretches: Int = 0,
    val drawingSessions: Int = 0,
    val totalDrawingMillis: Long = 0L
)

internal fun activityRecords(logs: List<ActivityLog>): ActivityRecords {
    val walks = logs.filter { it.kind == ActivityKind.WALK }
    val stretches = logs.filter { it.kind == ActivityKind.STRETCH }
    val drawings = logs.filter { it.kind == ActivityKind.DRAW }
    return ActivityRecords(
        walks = walks.size,
        furthestWalkMetres = walks.maxOfOrNull { it.distanceMetres } ?: 0.0,
        longestWalkMillis = walks.maxOfOrNull { it.millis } ?: 0L,
        mostSteps = walks.maxOfOrNull { it.steps } ?: 0,
        totalWalkMetres = walks.sumOf { it.distanceMetres },
        totalSteps = walks.sumOf { it.steps.toLong() },
        stretchSessions = stretches.size,
        totalStretches = stretches.sumOf { it.stretches },
        drawingSessions = drawings.size,
        totalDrawingMillis = drawings.sumOf { it.millis }
    )
}

/** Walk distance units. Kilometres shows short distances in metres. */
internal enum class DistanceUnit(val label: String) { KILOMETRES("Kilometres"), MILES("Miles") }

private const val METRES_PER_MILE = 1609.344

/** "850 m", "2.34 km", "0.53 mi" or "12.4 mi". */
internal fun distanceLabel(metres: Double, unit: DistanceUnit): String = when (unit) {
    DistanceUnit.KILOMETRES ->
        if (metres < 1000) "${metres.roundToInt()} m" else String.format(Locale.UK, "%.2f km", metres / 1000)
    DistanceUnit.MILES -> {
        val miles = metres / METRES_PER_MILE
        String.format(Locale.UK, if (miles < 10) "%.2f mi" else "%.1f mi", miles)
    }
}

/** The UK and US walk in miles; everywhere else in kilometres. Only the starting choice: the user can change it. */
internal fun defaultDistanceUnit(countryCode: String): DistanceUnit =
    if (countryCode.uppercase(Locale.ROOT) in setOf("GB", "US", "LR", "MM")) DistanceUnit.MILES else DistanceUnit.KILOMETRES

/** Treadmill distance from steps and the user's step length. */
internal fun stepDistanceMetres(steps: Int, stepLengthCm: Int): Double = steps * stepLengthCm / 100.0

internal const val DEFAULT_STEP_LENGTH_CM = 75
internal val STEP_LENGTH_RANGE = 30..150

internal class ActivityStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(STORE_NAME, Context.MODE_PRIVATE)

    var distanceUnit: DistanceUnit?
        get() = prefs.getString("walk_unit", null)?.let { name -> DistanceUnit.entries.firstOrNull { it.name == name } }
        set(value) { prefs.edit().putString("walk_unit", value?.name).apply() }

    /** Set once the First Steps coin has been shown, so its pop-up only ever appears once. */
    var firstStepsCelebrated: Boolean
        get() = prefs.getBoolean("first_steps_celebrated", false)
        set(value) { prefs.edit().putBoolean("first_steps_celebrated", value).apply() }

    /** Craving tool coins whose pop-up has been shown, so each one only ever appears once. */
    var celebratedActivityCoins: Set<String>
        get() = (prefs.getStringSet("celebrated_activity_coins", null).orEmpty() +
            // Users from 0.6.68 had First Steps recorded with its own flag.
            (if (firstStepsCelebrated) setOf(CoinMilestone.FIRST_STEPS.id) else emptySet()))
        set(value) { prefs.edit().putStringSet("celebrated_activity_coins", HashSet(value)).apply() }

    var musicBpm: Int
        get() = prefs.getInt("music_bpm", MusicSynth.DEFAULT_BPM.toInt())
        set(value) { prefs.edit().putInt("music_bpm", value.coerceIn(MusicSynth.MIN_BPM, MusicSynth.MAX_BPM)).apply() }

    var musicPack: MusicPack
        get() = prefs.getString("music_pack", null)?.let { name -> MusicPack.entries.firstOrNull { it.name == name } } ?: MusicPack.HOUSE
        set(value) { prefs.edit().putString("music_pack", value.name).apply() }

    var musicTranspose: Int
        get() = prefs.getInt("music_transpose", 0).coerceIn(-6, 5)
        set(value) { prefs.edit().putInt("music_transpose", value.coerceIn(-6, 5)).apply() }

    var musicPerfectSync: Boolean
        get() = prefs.getBoolean("music_perfect_sync", true)
        set(value) { prefs.edit().putBoolean("music_perfect_sync", value).apply() }

    var musicMajor: Boolean
        get() = prefs.getBoolean("music_major", musicPack.defaultMajor)
        set(value) { prefs.edit().putBoolean("music_major", value).apply() }

    /** Swing as a whole percentage, 0 to 50. */
    var musicSwing: Int
        get() = prefs.getInt("music_swing", 0)
        set(value) { prefs.edit().putInt("music_swing", value.coerceIn(0, 50)).apply() }

    var stepLengthCm: Int
        get() = prefs.getInt("walk_step_length_cm", DEFAULT_STEP_LENGTH_CM)
        set(value) { prefs.edit().putInt("walk_step_length_cm", value.coerceIn(STEP_LENGTH_RANGE)).apply() }

    /** The unit the Water tool last used, also used for water totals in reports. */
    var waterUnit: WaterUnit
        get() = WaterUnit.entries.firstOrNull { it.key == prefs.getString("water_unit", null) } ?: WaterUnit.MILLILITRES
        set(value) { prefs.edit().putString("water_unit", value.key).apply() }

    /** The size of the user's own water bottle, in ml. */
    var bottleMl: Int
        get() = prefs.getInt("water_bottle_ml", 500)
        set(value) { prefs.edit().putInt("water_bottle_ml", value.coerceIn(BOTTLE_SIZE_RANGE)).apply() }

    /** Saves [log] and returns its id, so an urge rating can be added to it afterwards. */
    fun save(log: ActivityLog): String {
        val id = java.util.UUID.randomUUID().toString()
        prefs.edit().putString(LOG_PREFIX + id, record(log).toString()).apply()
        return id
    }

    /** Replaces the saved log [id] with [log], such as after the user corrects a water amount. */
    fun update(id: String, log: ActivityLog) {
        if (prefs.contains(LOG_PREFIX + id)) prefs.edit().putString(LOG_PREFIX + id, record(log).toString()).apply()
    }

    fun delete(id: String) {
        prefs.edit().remove(LOG_PREFIX + id).apply()
    }

    private fun record(log: ActivityLog): JSONObject {
        val record = JSONObject()
            .put("timestamp", log.timestamp)
            .put("habit", log.habit)
            .put("kind", log.kind.key)
            .put("millis", log.millis)
            .put("distance", log.distanceMetres)
            .put("steps", log.steps)
            .put("stretches", log.stretches)
            .put("treadmill", log.treadmill)
            .put("water_ml", log.waterMl)
            .put("gum", log.gumPieces)
        log.rating?.let { record.put("rating", it) }
        log.waterUnitKey?.let { record.put("water_unit", it) }
        log.bottleSizeMl?.let { record.put("bottle_ml", it) }
        return record
    }

    /** Adds the urge rating to a log saved earlier, such as a walk saved when it finished. */
    fun setRating(id: String, rating: Int) {
        val saved = prefs.getString(LOG_PREFIX + id, null) ?: return
        val record = runCatching { JSONObject(saved) }.getOrNull() ?: return
        prefs.edit().putString(LOG_PREFIX + id, record.put("rating", rating.coerceIn(1, 5)).toString()).apply()
    }

    fun logs(): List<ActivityLog> = prefs.all.mapNotNull { (key, value) ->
        if (!key.startsWith(LOG_PREFIX) || value !is String) return@mapNotNull null
        runCatching {
            val record = JSONObject(value)
            ActivityLog(
                timestamp = record.getLong("timestamp"),
                habit = record.getString("habit"),
                kind = ActivityKind.entries.first { it.key == record.getString("kind") },
                rating = if (record.has("rating")) record.getInt("rating") else null,
                millis = record.getLong("millis"),
                distanceMetres = record.optDouble("distance", 0.0),
                steps = record.optInt("steps"),
                stretches = record.optInt("stretches"),
                treadmill = record.optBoolean("treadmill"),
                waterMl = record.optDouble("water_ml", 0.0),
                gumPieces = record.optInt("gum"),
                waterUnitKey = record.optString("water_unit").ifEmpty { null },
                bottleSizeMl = if (record.has("bottle_ml")) record.getInt("bottle_ml") else null,
                id = key.removePrefix(LOG_PREFIX)
            )
        }.getOrNull()
    }.sortedByDescending { it.timestamp }

    fun records(): ActivityRecords = activityRecords(logs())

    companion object {
        /** Listed in [DataBackup.STORES] so walks, stretches and drawing time are backed up. */
        const val STORE_NAME = "craving_activities"
        private const val LOG_PREFIX = "log_"
    }
}

/** A walk this long or longer earns the Half Hour Hero coin. */
internal const val HALF_HOUR_MILLIS = 30 * 60_000L

/** A walk this long or longer earns the Power Hour coin. */
internal const val FULL_HOUR_MILLIS = 60 * 60_000L

/** How long one walk must be for each walk-length coin, in minutes. */
internal fun CoinMilestone.walkMinutesNeeded(): Int? = when (this) {
    CoinMilestone.HALF_HOUR_HERO -> 30
    CoinMilestone.POWER_HOUR -> 60
    else -> null
}

/** The walking coins these records have earned. */
internal fun ActivityRecords.walkCoins(): Set<String> = buildSet {
    if (walks > 0) add(CoinMilestone.FIRST_STEPS.id)
    if (longestWalkMillis >= HALF_HOUR_MILLIS) add(CoinMilestone.HALF_HOUR_HERO.id)
    if (longestWalkMillis >= FULL_HOUR_MILLIS) add(CoinMilestone.POWER_HOUR.id)
}

/** The order craving tools appear in on the craving screen, used for the report lists. */
private val toolOrder = listOf(
    ActivityKind.DRAW, ActivityKind.MUSIC, ActivityKind.WALK, ActivityKind.STRETCH, ActivityKind.WATER, ActivityKind.GUM
)

/** How much one craving tool was used over a day or a week. */
internal data class ToolUse(val kind: ActivityKind, val millis: Long = 0L, val waterMl: Double = 0.0, val gumPieces: Int = 0)

/**
 * Craving tool use from [firstDate] to [lastDate] (yyyy-MM-dd, both included, in the phone's own time zone),
 * for the habits named in [habits]. Time is added up for the timed tools, ml for Water and pieces for Gum.
 * Tools that weren't used are left out.
 */
internal fun toolUsage(
    logs: List<ActivityLog>, firstDate: String, lastDate: String, habits: Set<String>,
    zone: java.util.TimeZone = java.util.TimeZone.getDefault()
): List<ToolUse> {
    val format = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { timeZone = zone }
    val byKind = logs.filter { it.habit in habits && format.format(java.util.Date(it.timestamp)) in firstDate..lastDate }
        .groupBy { it.kind }
    return toolOrder.mapNotNull { kind ->
        val group = byKind[kind] ?: return@mapNotNull null
        val use = ToolUse(kind, group.sumOf { it.millis }, group.sumOf { it.waterMl }, group.sumOf { it.gumPieces })
        val used = when (kind) {
            ActivityKind.WATER -> use.waterMl > 0
            ActivityKind.GUM -> use.gumPieces > 0
            else -> use.millis > 0
        }
        if (used) use else null
    }
}

/** Craving tool time in plain words, such as "1 hr 10 mins", "25 mins" or "40 secs". */
internal fun toolTimeLabel(millis: Long): String {
    val totalMinutes = millis / 60_000L
    if (totalMinutes == 0L) {
        val seconds = (millis / 1000L).coerceAtLeast(1L)
        return if (seconds == 1L) "1 sec" else "$seconds secs"
    }
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    val minutePart = if (minutes == 1L) "1 min" else "$minutes mins"
    return when {
        hours == 0L -> minutePart
        minutes == 0L -> if (hours == 1L) "1 hr" else "$hours hrs"
        else -> "${if (hours == 1L) "1 hr" else "$hours hrs"} $minutePart"
    }
}
