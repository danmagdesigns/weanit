package com.example.weanit

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What a finished walk achieved, shown on the summary screen. */
internal data class WalkResult(
    val logId: String,
    val millis: Long,
    val distanceMetres: Double,
    val steps: Int,
    val stepSensor: Boolean,
    val treadmill: Boolean,
    val newFurthest: Boolean,
    val newLongest: Boolean,
    val newMostSteps: Boolean,
    /** Set once the urge rating has been saved or skipped, so it isn't asked twice. */
    val rated: Boolean = false
)

/**
 * The walk in progress. Owned by [WalkService] so it keeps counting with the screen locked; the
 * walk screen only reads it. Time comes from the phone's elapsed clock, so it stays right even if
 * the phone sleeps between updates.
 */
internal data class WalkState(
    val active: Boolean = false,
    val treadmill: Boolean = false,
    val paused: Boolean = false,
    val startedAt: Long = 0L,
    val accumulatedMillis: Long = 0L,
    val resumedAtElapsed: Long = 0L,
    val gpsMetres: Double = 0.0,
    /** Outdoors, the step estimate walked before GPS first found the phone. */
    val metresBeforeFix: Double = 0.0,
    val hasGpsFix: Boolean = false,
    val steps: Int = 0,
    val stepSensor: Boolean = false,
    val stepLengthCm: Int = DEFAULT_STEP_LENGTH_CM,
    val targetMinutes: Int? = null,
    val targetReached: Boolean = false,
    val habit: String = "",
    val result: WalkResult? = null
) {
    fun elapsed(nowElapsed: Long = SystemClock.elapsedRealtime()): Long =
        accumulatedMillis + if (active && !paused) (nowElapsed - resumedAtElapsed).coerceAtLeast(0L) else 0L

    /** Treadmill: from steps. Outdoors: GPS, plus the step estimate from before GPS had a fix. */
    val distanceMetres: Double
        get() = when {
            treadmill || !hasGpsFix -> stepDistanceMetres(steps, stepLengthCm)
            else -> metresBeforeFix + gpsMetres
        }
}

/** A GPS reading, kept free of Android types so the distance rules can be unit tested. */
internal data class GpsFix(val latitude: Double, val longitude: Double, val accuracyMetres: Float, val timeMillis: Long)

internal object WalkDistance {
    /** Readings less accurate than this are skipped; they wander too much to measure a walk. */
    const val MAX_ACCURACY_METRES = 25f
    /** Faster than a sprint means the GPS jumped, not the walker. */
    const val MAX_SPEED_METRES_PER_SECOND = 7.0
    private const val MIN_STEP_METRES = 5.0
    private const val EARTH_RADIUS_METRES = 6_371_000.0

    fun metresBetween(a: GpsFix, b: GpsFix): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_METRES * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /**
     * How far to add when moving from [anchor] to [next]. Null means skip [next] entirely (poor accuracy
     * or a GPS jump). Zero means it's within GPS wobble, so the anchor stays put and slow walking still
     * adds up once it's clearly moved. A positive number is added and [next] becomes the new anchor.
     */
    fun step(anchor: GpsFix, next: GpsFix): Double? {
        if (next.accuracyMetres > MAX_ACCURACY_METRES) return null
        val metres = metresBetween(anchor, next)
        val wobble = maxOf(MIN_STEP_METRES, (anchor.accuracyMetres + next.accuracyMetres) / 2.0 * 0.6)
        if (metres < wobble) return 0.0
        val seconds = (next.timeMillis - anchor.timeMillis) / 1000.0
        if (seconds > 0 && metres / seconds > MAX_SPEED_METRES_PER_SECOND) return null
        return metres
    }
}

internal object WalkSession {
    private val mutableState = MutableStateFlow(WalkState())
    val state: StateFlow<WalkState> = mutableState.asStateFlow()

    internal fun update(change: (WalkState) -> WalkState) = mutableState.update(change)

    fun hasStepSensor(context: Context): Boolean =
        context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun start(context: Context, treadmill: Boolean, targetMinutes: Int?, stepLengthCm: Int, habit: String) {
        mutableState.value = WalkState(
            active = true,
            treadmill = treadmill,
            startedAt = System.currentTimeMillis(),
            resumedAtElapsed = SystemClock.elapsedRealtime(),
            stepLengthCm = stepLengthCm,
            targetMinutes = targetMinutes,
            habit = habit
        )
        ContextCompat.startForegroundService(context, Intent(context, WalkService::class.java).setAction(WalkService.START))
    }

    fun pause(context: Context) = send(context, WalkService.PAUSE)
    fun resume(context: Context) = send(context, WalkService.RESUME)
    fun finish(context: Context) = send(context, WalkService.FINISH)

    /** Called once the summary has been seen, ready for the next walk. */
    fun clear() {
        if (!mutableState.value.active) mutableState.value = WalkState()
    }

    private fun send(context: Context, action: String) {
        if (!mutableState.value.active) return
        context.startService(Intent(context, WalkService::class.java).setAction(action))
    }
}

/**
 * Runs the walk as a foreground service with an ongoing notification, so it keeps counting
 * time, GPS distance and steps while the phone is locked in a pocket, a bag or on a treadmill.
 */
class WalkService : Service(), SensorEventListener, LocationListener {
    private val handler = Handler(Looper.getMainLooper())
    private var anchor: GpsFix? = null
    private var stepBase: Float? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            val state = WalkSession.state.value
            if (!state.active) return
            val target = state.targetMinutes
            if (target != null && !state.targetReached && state.elapsed() >= target * 60_000L) {
                WalkSession.update { it.copy(targetReached = true) }
                buzz()
            }
            notifyProgress()
            handler.postDelayed(this, TICK_MILLIS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> begin()
            PAUSE -> pauseWalk()
            RESUME -> resumeWalk()
            FINISH -> finishWalk()
            // Restarted by the system with no walk to resume: nothing to track.
            else -> if (!WalkSession.state.value.active) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (running) return
        val state = WalkSession.state.value
        if (!state.active) {
            stopSelf()
            return
        }
        createChannel()
        val activity = hasActivityPermission()
        val location = !state.treadmill && hasLocationPermission()
        var types = 0
        if (Build.VERSION.SDK_INT >= 29 && location) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        if (Build.VERSION.SDK_INT >= 34 && activity) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        try {
            if (Build.VERSION.SDK_INT >= 29 && types != 0) startForeground(NOTIFICATION_ID, buildNotification(), types)
            else startForeground(NOTIFICATION_ID, buildNotification())
        } catch (error: RuntimeException) {
            // The system refused (for example a permission was withdrawn). End cleanly instead of crashing.
            WalkSession.update { WalkState() }
            stopSelf()
            return
        }
        running = true
        val stepSensor = if (activity) registerSteps() else false
        WalkSession.update { it.copy(stepSensor = stepSensor) }
        if (location) requestLocation()
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WeanIt:walk")
            ?.apply { acquire(MAX_WALK_MILLIS) }
        handler.post(tick)
    }

    private fun pauseWalk() {
        val now = SystemClock.elapsedRealtime()
        WalkSession.update { if (!it.active || it.paused) it else it.copy(paused = true, accumulatedMillis = it.elapsed(now)) }
        // Steps and GPS taken while paused must not count, so both start fresh on resume.
        anchor = null
        stepBase = null
        notifyProgress()
    }

    private fun resumeWalk() {
        WalkSession.update { if (!it.active || !it.paused) it else it.copy(paused = false, resumedAtElapsed = SystemClock.elapsedRealtime()) }
        anchor = null
        stepBase = null
        notifyProgress()
    }

    private fun finishWalk() {
        if (!WalkSession.state.value.active) return
        // Step counts can arrive in batches, so ask for the latest before closing the walk.
        getSystemService(SensorManager::class.java)?.flush(this)
        handler.postDelayed({ closeWalk() }, FLUSH_WAIT_MILLIS)
    }

    private fun closeWalk() {
        val now = SystemClock.elapsedRealtime()
        val state = WalkSession.state.value
        if (!state.active) return
        val millis = state.elapsed(now)
        val store = ActivityStore(this)
        val before = store.records()
        val distance = state.distanceMetres
        val log = ActivityLog(
            timestamp = System.currentTimeMillis(), habit = state.habit, kind = ActivityKind.WALK, rating = null,
            millis = millis, distanceMetres = distance, steps = state.steps, treadmill = state.treadmill
        )
        // Saved straight away, so the walk is kept even if the app is never reopened. The urge rating is added later.
        val id = store.save(log)
        val result = WalkResult(
            logId = id, millis = millis, distanceMetres = distance, steps = state.steps,
            stepSensor = state.stepSensor, treadmill = state.treadmill,
            newFurthest = distance > 0 && distance > before.furthestWalkMetres,
            newLongest = millis > before.longestWalkMillis,
            newMostSteps = state.steps > 0 && state.steps > before.mostSteps
        )
        WalkSession.update { it.copy(active = false, paused = false, accumulatedMillis = millis, result = result) }
        stopTracking()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopTracking() {
        running = false
        handler.removeCallbacks(tick)
        getSystemService(SensorManager::class.java)?.unregisterListener(this)
        runCatching { getSystemService(LocationManager::class.java)?.removeUpdates(this) }
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    override fun onDestroy() {
        stopTracking()
        // Swiped away or stopped by the system mid-walk: close it so the screen doesn't wait forever.
        if (WalkSession.state.value.active) WalkSession.update { WalkState() }
        super.onDestroy()
    }

    private fun registerSteps(): Boolean {
        val sensors = getSystemService(SensorManager::class.java) ?: return false
        val counter = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return false
        return sensors.registerListener(this, counter, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_STEP_COUNTER) return
        val state = WalkSession.state.value
        if (!state.active || state.paused) return
        val raw = event.values.firstOrNull() ?: return
        // The counter counts since the phone started. The first reading sets the starting point,
        // allowing for steps already counted before a pause.
        val base = stepBase ?: (raw - state.steps).also { stepBase = it }
        val steps = (raw - base).toInt().coerceAtLeast(state.steps)
        if (steps != state.steps) WalkSession.update { it.copy(steps = steps) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @SuppressLint("MissingPermission")
    private fun requestLocation() {
        val manager = getSystemService(LocationManager::class.java) ?: return
        if (!manager.allProviders.contains(LocationManager.GPS_PROVIDER)) return
        runCatching {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, GPS_INTERVAL_MILLIS, 0f, this, Looper.getMainLooper())
        }
    }

    override fun onLocationChanged(location: Location) {
        val state = WalkSession.state.value
        if (!state.active || state.paused || !location.hasAccuracy()) return
        val fix = GpsFix(location.latitude, location.longitude, location.accuracy, location.time)
        if (fix.accuracyMetres > WalkDistance.MAX_ACCURACY_METRES) return
        val previous = anchor
        if (previous == null) {
            anchor = fix
            // First good fix: keep the step estimate walked so far, then measure by GPS from here.
            if (!state.hasGpsFix) WalkSession.update {
                it.copy(hasGpsFix = true, metresBeforeFix = stepDistanceMetres(it.steps, it.stepLengthCm))
            }
            return
        }
        val added = WalkDistance.step(previous, fix) ?: return
        if (added > 0) {
            anchor = fix
            WalkSession.update { it.copy(gpsMetres = it.gpsMetres + added) }
        }
    }

    // Older Android versions call these; nothing to do.
    @Deprecated("Deprecated in Android")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    private fun hasActivityPermission() = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun buzz() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(android.os.Vibrator::class.java)
        }
        vibrator.pulse(TARGET_BUZZ_MILLIS)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Walk in progress", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun notifyProgress() {
        if (!running) return
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val state = WalkSession.state.value
        val unit = ActivityStore(this).distanceUnit ?: DistanceUnit.KILOMETRES
        val open = PendingIntent.getActivity(
            this, NOTIFICATION_ID,
            Intent(this, MainActivity::class.java).putExtra(OPEN_WALK, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val parts = buildList {
            add(playTimeLabel(state.elapsed()))
            add(distanceLabel(state.distanceMetres, unit))
            if (state.stepSensor) add("${state.steps} steps")
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tab_progress)
            .setContentTitle(if (state.paused) "Walk paused" else "Walk in progress")
            .setContentText(parts.joinToString(" · "))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .build()
    }

    companion object {
        const val START = "app.weanit.walk.START"
        const val PAUSE = "app.weanit.walk.PAUSE"
        const val RESUME = "app.weanit.walk.RESUME"
        const val FINISH = "app.weanit.walk.FINISH"
        /** Intent extra set by the notification, so tapping it opens the walk screen. */
        const val OPEN_WALK = "open_walk"
        private const val CHANNEL = "walk"
        private const val NOTIFICATION_ID = 4101
        private const val TICK_MILLIS = 5_000L
        private const val GPS_INTERVAL_MILLIS = 2_000L
        private const val FLUSH_WAIT_MILLIS = 600L
        private const val TARGET_BUZZ_MILLIS = 600L
        /** A safety limit so a forgotten walk can't hold the phone awake forever. */
        private const val MAX_WALK_MILLIS = 6 * 60 * 60 * 1000L
    }
}
