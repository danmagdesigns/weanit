package com.example.weanit

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import java.text.NumberFormat

/** An amount in the habit's own words, e.g. "3 pouches", "1 session" or "4.5 UK units". */
internal fun Profile.amountLabel(value: Double): String =
    if (habit == Habit.ALCOHOL) alcoholUnitsLabel(value)
    else "${NumberFormat.getNumberInstance().apply { maximumFractionDigits = 0 }.format(value)} " +
        if (value == 1.0) unit else units

/**
 * The one screen every habit uses to save a missed day, or to correct a rough or unlogged day later.
 * The user picks what happened, sees exactly what will be saved, and confirms before anything is changed.
 */
@Composable
internal fun MissedDayEditor(profile: Profile, day: Day, title: String, intro: String, save: (Day) -> Unit) {
    val habit = profile.habit
    val alcohol = habit == Habit.ALCOHOL
    val logged = day.loggedAmount(habit)
    val date = dateLabel(day.date)
    val initial = when {
        day.status == DayStatus.UNLOGGED -> MissedDayChoice.UNKNOWN
        day.status == DayStatus.ROUGH && day.usageTotal == 0.0 -> MissedDayChoice.NONE
        day.status == DayStatus.ROUGH -> MissedDayChoice.ROUGH_TOTAL
        day.status == DayStatus.FINISHED || logged > 0 -> MissedDayChoice.AS_LOGGED
        else -> null
    }
    var choice by rememberSaveable(day.date) { mutableStateOf(initial) }
    var total by rememberSaveable(day.date) {
        mutableStateOf(if (day.status == DayStatus.ROUGH) day.usageTotal?.let { it.strengthInput() }.orEmpty() else "")
    }
    var error by rememberSaveable(day.date) { mutableStateOf("") }
    var confirming by rememberSaveable(day.date) { mutableStateOf(false) }
    var measuring by rememberSaveable(day.date) { mutableStateOf(false) }
    val typed = total.trim().replace(',', '.').toDoubleOrNull()
    val result = choice?.let { day.resolveMissed(habit, it, if (alcohol) typed else typed?.takeIf { value -> value % 1.0 == 0.0 }) }

    Panel {
        CenteredHeading(title, MaterialTheme.typography.titleLarge)
        Body(intro)
        if (logged > 0) Body("You logged ${profile.amountLabel(logged)} with times on this day.")
        CenteredHeading("What happened on $date?", MaterialTheme.typography.titleMedium)
        if (logged > 0) Choice("Keep what I logged (${profile.amountLabel(logged)})", choice == MissedDayChoice.AS_LOGGED) {
            choice = MissedDayChoice.AS_LOGGED; error = ""
        } else Choice("I didn't use any", choice == MissedDayChoice.NONE) {
            choice = MissedDayChoice.NONE; error = ""
        }
        Choice("I know roughly how much", choice == MissedDayChoice.ROUGH_TOTAL) {
            choice = MissedDayChoice.ROUGH_TOTAL; error = ""
        }
        if (choice == MissedDayChoice.ROUGH_TOTAL) {
            Field(if (alcohol) "Rough total for the day (UK units)" else "Rough total for the day (${profile.units})", total) {
                total = it; error = ""
            }
            if (logged > 0) Body("Include the ${profile.amountLabel(logged)} you logged in this total.")
            if (alcohol) Secondary("Open the alcohol unit measurer") { measuring = true }
        }
        Choice("I can't remember", choice == MissedDayChoice.UNKNOWN) {
            choice = MissedDayChoice.UNKNOWN; error = ""
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        Primary("Save $date") {
            error = when {
                choice == null -> "Choose what happened on $date."
                result == null -> if (logged > 0) "Enter a total of at least ${profile.amountLabel(logged)}."
                    else if (alcohol) "Enter a total between 0 and 9999 UK units." else "Enter a whole number between 0 and 9999."
                else -> ""
            }
            if (error.isEmpty()) confirming = true
        }
    }

    // Look-only unit guide for working out an alcohol rough total; nothing in it can be chosen or logged.
    if (measuring) Dialog(onDismissRequest = { measuring = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            AlcoholUnitGuide(back = { measuring = false }, backLabel = "Back to rough total")
        }
    }

    val saved = result
    if (confirming && saved != null) DialogContent("Save $date?", { confirming = false }) {
        Body(when (choice) {
            MissedDayChoice.AS_LOGGED -> "This saves $date with what you logged: ${profile.amountLabel(logged)}."
            MissedDayChoice.NONE -> "This saves $date as a day without use."
            MissedDayChoice.ROUGH_TOTAL -> "This saves $date with a rough total of ${profile.amountLabel(requireNotNull(saved.usageTotal))}."
            else -> "This saves $date as unlogged. It won't count towards streaks, totals or savings."
        })
        Body("The day is then closed. You can change it later from Progress, in that day's review.")
        Primary("Yes, save $date") {
            confirming = false
            save(saved)
        }
    }
}
