package com.example.weanit

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import java.util.Calendar

internal object CheckInReminders {
    private const val CHANNEL = "check_in_reminders"
    private const val ID = 41
    private const val ALARM = "com.example.weanit.CHECK_IN_REMINDER"

    private fun settings(context: Context) = context.getSharedPreferences("check_in_reminders", Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = settings(context).getBoolean("enabled", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("enabled", enabled).apply()
        schedule(context)
        if (!enabled) context.getSystemService(NotificationManager::class.java).cancel(ID)
    }

    /**
     * After a restore or a move to a new phone, the switch can be on while this phone hasn't been
     * given notification permission yet. Turn it off rather than show it on with no reminders coming.
     */
    fun turnOffIfNotAllowed(context: Context) {
        if (enabled(context) && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) setEnabled(context, false)
    }

    fun schedule(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, ID, Intent(context, CheckInReminderReceiver::class.java).setAction(ALARM),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (!enabled(context)) {
            alarms.cancel(intent)
            return
        }
        val now = Calendar.getInstance()
        val next = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 22)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (!after(now)) add(Calendar.DATE, 1)
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, intent)
    }

    fun onReceive(context: Context, action: String?) {
        if (!enabled(context)) return
        schedule(context)
        if (action != ALARM || Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 22) return
        val today = todayDate()
        if (!TrackerStore(context).read().hasCheckInStreakAtRisk(today)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Streak reminders", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val openApp = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(ID, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tab_today)
            .setContentTitle("Keep your logging streak")
            .setContentText("Open Wean It and log something before midnight.")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setTimeoutAfter(nextMidnightMillis() - System.currentTimeMillis())
            .build())
    }

    private fun nextMidnightMillis(): Long = Calendar.getInstance().apply {
        add(Calendar.DATE, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun clearIfCheckedIn(context: Context, tracker: Tracker) {
        if (!tracker.hasCheckInStreakAtRisk(todayDate())) {
            context.getSystemService(NotificationManager::class.java).cancel(ID)
        }
    }
}

class CheckInReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CheckInReminders.onReceive(context, intent.action)
    }
}

@Composable
internal fun CheckInReminderSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(CheckInReminders.enabled(context)) }
    var permissionDenied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        CheckInReminders.setEnabled(context, granted)
        enabled = granted
        permissionDenied = !granted
    }
    Panel {
        CenteredHeading("Streak reminders", MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Remind me around 10 pm when my logging streak is at risk.", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium)
            Switch(checked = enabled, modifier = Modifier.semantics { contentDescription = "Streak reminders" }, onCheckedChange = { checked ->
                permissionDenied = false
                if (checked && Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    CheckInReminders.setEnabled(context, checked)
                    enabled = checked
                }
            })
        }
        if (permissionDenied) Body("Allow Wean It notifications in your phone settings to receive reminders.")
    }
}
