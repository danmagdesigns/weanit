package com.example.weanit

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A problem with a backup file that can be shown to the user as is. */
internal class BackupProblem(message: String) : Exception(message)

/**
 * Backs up and restores everything Wean It stores on the phone. All app data lives in the
 * SharedPreferences files listed in [STORES]; each value is saved with its type so it comes back
 * exactly as it was (game play time is a Long, best scores are Ints, and so on).
 */
internal object DataBackup {
    private const val TYPE = "wean-it-backup"
    private const val FORMAT = 1
    private const val MAX_BYTES = 20 * 1024 * 1024
    private const val TRACKER_STORE = "wean_it"

    /** Every SharedPreferences file the app writes. A new file must be added here to be backed up. */
    val STORES = listOf(TRACKER_STORE, "craving_games", ActivityStore.STORE_NAME, "check_in_reminders", "habit_updates")

    class Backup(val createdAt: Long, val appVersion: String, val stores: Map<String, Map<String, Any>>) {
        val createdLabel: String
            get() = SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.ROOT).format(Date(createdAt))
    }

    fun fileName(): String = "WeanIt-backup-${dateLabel(todayDate())}.json"

    fun create(context: Context): String {
        val stores = JSONObject()
        STORES.forEach { name ->
            val entries = JSONArray()
            for ((key, value) in context.getSharedPreferences(name, Context.MODE_PRIVATE).all.toSortedMap()) {
                val (type, json) = when (value) {
                    is String -> "string" to value
                    is Int -> "int" to value
                    is Long -> "long" to value
                    is Float -> "float" to value.toDouble()
                    is Boolean -> "boolean" to value
                    is Set<*> -> "stringSet" to JSONArray(value.filterIsInstance<String>())
                    else -> continue
                }
                entries.put(JSONObject().put("key", key).put("type", type).put("value", json))
            }
            stores.put(name, entries)
        }
        return JSONObject()
            .put("type", TYPE)
            .put("format", FORMAT)
            .put("createdAt", System.currentTimeMillis())
            .put("appVersion", appVersion(context))
            .put("stores", stores)
            .toString()
    }

    /** Reads and fully checks a backup. Nothing on the phone is changed. */
    fun parse(context: Context, text: String): Backup {
        val root = try { JSONObject(text) } catch (error: Exception) {
            throw BackupProblem("This file is not a Wean It backup.")
        }
        if (root.optString("type") != TYPE) throw BackupProblem("This file is not a Wean It backup.")
        val format = root.optInt("format", -1)
        if (format > FORMAT) throw BackupProblem("This backup was made by a newer version of Wean It. Update the app, then try again.")
        if (format < 1) throw BackupProblem("This file is not a Wean It backup.")
        val backup = try {
            val storesJson = root.getJSONObject("stores")
            Backup(root.optLong("createdAt"), root.optString("appVersion"), STORES.associateWith { name ->
                val entries = storesJson.optJSONArray(name) ?: JSONArray()
                buildMap {
                    for (index in 0 until entries.length()) {
                        val entry = entries.getJSONObject(index)
                        put(entry.getString("key"), when (val type = entry.getString("type")) {
                            "string" -> entry.getString("value")
                            "int" -> entry.getInt("value")
                            "long" -> entry.getLong("value")
                            "float" -> entry.getDouble("value").toFloat()
                            "boolean" -> entry.getBoolean("value")
                            "stringSet" -> entry.getJSONArray("value").let { set ->
                                List(set.length()) { set.getString(it) }.toSet()
                            }
                            else -> throw IllegalArgumentException("Unknown value type $type")
                        })
                    }
                }
            })
        } catch (error: Exception) {
            throw BackupProblem("This backup is damaged, so nothing was restored.")
        }
        val tracker = backup.stores[TRACKER_STORE]?.get("tracker")
        if (tracker != null && (tracker !is String || !TrackerStore(context).isReadable(tracker))) {
            throw BackupProblem("The habit data in this backup is damaged, so nothing was restored.")
        }
        return backup
    }

    /** Replaces all app data with [backup]. Call only with a backup returned by [parse]. */
    fun restore(context: Context, backup: Backup) {
        // Habit data goes last, so an interruption leaves the user's habits as they were.
        STORES.sortedBy { it == TRACKER_STORE }.forEach { name ->
            val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            backup.stores[name].orEmpty().forEach { (key, value) ->
                when (value) {
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
            if (!editor.commit()) throw BackupProblem("Something went wrong while restoring. Please try again.")
        }
        // A new install may not have notification permission yet. Turn the reminder off rather
        // than leave the switch showing on while no reminder can appear.
        CheckInReminders.turnOffIfNotAllowed(context)
    }

    /** Writes a backup to [uri], then reads it back to prove the saved file is complete. */
    fun writeTo(context: Context, uri: Uri) {
        val text = create(context)
        val output = context.contentResolver.openOutputStream(uri) ?: throw BackupProblem("That location could not be opened.")
        output.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        readFrom(context, uri)
    }

    fun readFrom(context: Context, uri: Uri): Backup {
        val bytes = context.contentResolver.openInputStream(uri)?.use(::readLimited)
            ?: throw BackupProblem("That file could not be opened.")
        return parse(context, String(bytes, Charsets.UTF_8))
    }

    private fun readLimited(input: InputStream): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
            if (buffer.size() > MAX_BYTES) throw BackupProblem("That file is too large to be a Wean It backup.")
        }
        return buffer.toByteArray()
    }

    private fun appVersion(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Settings panel: back up everything to a file, or restore from one. */
@Composable
internal fun BackupRestoreSettings() {
    Panel {
        CenteredHeading("Back up and restore", MaterialTheme.typography.titleMedium)
        Body("Save everything in Wean It to a file you choose: habits, check-ins, achievements, game scores, " +
            "play time and settings. The file contains your habit history, so keep it somewhere private.")
        BackupRestoreActions(showBackup = true)
    }
}

/** Restore button for the first setup screen, where the Settings tab is not available yet. */
@Composable
internal fun RestoreOnFirstRun() {
    BackupRestoreActions(showBackup = false)
}

@Composable
private fun BackupRestoreActions(showBackup: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<DataBackup.Backup?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun problem(error: Throwable, fallback: String) =
        (error as? BackupProblem)?.message ?: fallback

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            message = runCatching { withContext(Dispatchers.IO) { DataBackup.writeTo(context, uri) } }.fold(
                { "Backup saved. Keep the file somewhere safe, such as Downloads or your own cloud storage." },
                { problem(it, "The backup could not be saved. Please try again or choose another place.") }
            )
            busy = false
        }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DataBackup.readFrom(context, uri) } }
                .onSuccess { pending = it }
                .onFailure { message = problem(it, "This file could not be read as a Wean It backup.") }
            busy = false
        }
    }

    if (showBackup) Primary("Back up all data") { if (!busy) saveFile.launch(DataBackup.fileName()) }
    Secondary("Restore from a backup") { if (!busy) openFile.launch(arrayOf("*/*")) }
    if (busy) Body("Working…")

    pending?.let { backup ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore this backup?") },
            text = {
                Text("Backup made ${backup.createdLabel}" +
                    (if (backup.appVersion.isNotEmpty()) " with Wean It ${backup.appVersion}" else "") + ".\n\n" +
                    "This replaces everything currently in Wean It on this phone, including habits, check-ins, " +
                    "achievements and game scores. It can't be undone. If you want to keep what's here now, " +
                    "back it up first.")
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { DataBackup.restore(context, backup) } }
                            .onSuccess { context.findActivity()?.recreate() }
                            .onFailure { message = problem(it, "Something went wrong while restoring. Please try again.") }
                        busy = false
                    }
                }) { Text("Restore") }
            }
        )
    }
    message?.let { text ->
        AlertDialog(
            onDismissRequest = { message = null },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }
        )
    }
}
