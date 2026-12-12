package com.example.weanit

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext

internal fun Profile.canAddPouchStrengths(today: String): Boolean {
    val plan = reductionPlan ?: return false
    return habit == Habit.POUCHES && plan.strengths.isEmpty() &&
        today <= plan.end && plan.capOn(today) > 0
}

private enum class HabitUpdate(val id: String, val title: String, val detail: String) {
    POUCH_STRENGTHS(
        "pouch-strength-steps",
        "Add pouch strength steps?",
        "You can add lower pouch strengths to your existing plan. Your daily caps, target date, check-ins, streaks and achievements stay as they are."
    ),
    WEED_TRACKING(
        "weed-tracking",
        "Track how you use weed?",
        "You can now record how you use weed, how much, what you have left and what you spend. Your sessions, streaks and achievements stay as they are. You can also do this later in Settings."
    );

    fun appliesTo(profile: Profile, today: String): Boolean = when (this) {
        POUCH_STRENGTHS -> profile.canAddPouchStrengths(today)
        WEED_TRACKING -> profile.habit == Habit.WEED && profile.weed == null
    }
}

@Composable
internal fun HabitUpdatePrompt(tracker: Tracker, today: String, save: (Tracker) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("habit_updates", Context.MODE_PRIVATE) }
    val installedPlans = remember {
        listOfNotNull(tracker.profile) + tracker.otherPlans.map { it.profile }
    }
    var offered by rememberSaveable {
        mutableStateOf(HabitUpdate.entries.firstOrNull { update ->
            !prefs.getBoolean(update.id, false) && installedPlans.any { update.appliesTo(it, today) }
        })
    }
    var editing by rememberSaveable { mutableStateOf(false) }
    val update = offered ?: return
    val active = tracker.profile ?: return
    val index = if (update.appliesTo(active, today)) -1
        else tracker.otherPlans.indexOfFirst { update.appliesTo(it.profile, today) }.takeIf { it >= 0 } ?: return
    val inactive = tracker.otherPlans.getOrNull(index)
    val profile = inactive?.profile ?: active
    val history = inactive?.days ?: tracker.days

    fun dismiss() {
        prefs.edit().putBoolean(update.id, true).apply()
        offered = null
        editing = false
    }

    fun saveProfile(updated: Profile) {
        if (inactive == null) save(tracker.copy(profile = updated))
        else {
            val plans = tracker.otherPlans.toMutableList()
            plans[index] = inactive.copy(profile = updated)
            save(tracker.copy(otherPlans = plans))
        }
        dismiss()
    }

    if (!editing) {
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { CenteredHeading(update.title) },
            text = { Body(update.detail) },
            confirmButton = { Button(onClick = { editing = true }) { Text("Preview update") } },
            dismissButton = { TextButton(onClick = ::dismiss) { Text("Maybe later") } }
        )
    } else when (update) {
        HabitUpdate.POUCH_STRENGTHS -> AddStrengthPlanDialog(
            profile, history, requireNotNull(profile.reductionPlan), today, cancel = ::dismiss
        ) { plan -> saveProfile(profile.copy(reductionPlan = plan)) }
        HabitUpdate.WEED_TRACKING -> WeedSetupDialog(profile.weed, dismiss = ::dismiss) { saveProfile(profile.copy(weed = it)) }
    }
}
