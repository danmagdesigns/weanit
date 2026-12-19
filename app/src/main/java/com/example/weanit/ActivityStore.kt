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
    MUSIC("music", "Music Maker")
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
    val treadmill: Boolean = false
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

    /** Saves [log] and returns its id, so an urge rating can be added to it afterwards. */
    fun save(log: ActivityLog): String {
        val id = java.util.UUID.randomUUID().toString()
        val record = JSONObject()
            .put("timestamp", log.timestamp)
            .put("habit", log.habit)
            .put("kind", log.kind.key)
            .put("millis", log.millis)
            .put("distance", log.distanceMetres)
            .put("steps", log.steps)
            .put("stretches", log.stretches)
            .put("treadmill", log.treadmill)
        log.rating?.let { record.put("rating", it) }
        prefs.edit().putString(LOG_PREFIX + id, record.toString()).apply()
        return id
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
                treadmill = record.optBoolean("treadmill")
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
