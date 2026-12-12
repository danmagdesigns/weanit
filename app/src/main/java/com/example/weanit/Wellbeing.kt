package com.example.weanit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

private val sharedTriggers = listOf(
    "Habit or routine", "Boredom", "Stress or anxiety", "Tiredness", "Combination of factors", "Unsure / not recorded"
)

/**
 * Main craving triggers, worded for each habit. Every habit has a list; the shared reasons come last.
 * Saved triggers are stored as text, so existing wording must not change.
 */
internal fun Habit.cravingTriggers(): List<String> = when (this) {
    Habit.POUCHES -> listOf("Physical nicotine cravings")
    Habit.CIGARETTES -> listOf("Physical nicotine cravings", "After a meal", "With a drink", "Seeing others smoke")
    Habit.VAPING -> listOf("Physical nicotine cravings", "Hand-to-mouth habit", "Seeing others vape")
    Habit.WEED -> listOf("Winding down", "Trouble sleeping", "Social situation")
    Habit.ALCOHOL -> listOf("Social occasion", "After work", "Winding down", "Low mood")
} + sharedTriggers

/** Daily wellbeing for every habit: how strong cravings were (0 to 10) and the main trigger. */
@Composable
internal fun DailyWellbeing(day: Day, habit: Habit, save: (Day) -> Unit) {
    var intensity by remember(day.date, day.craving) { mutableFloatStateOf((day.craving ?: 0).toFloat()) }
    Panel {
        CenteredHeading("Daily wellbeing", MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Body("Craving intensity")
            Text(if (day.craving == null && intensity == 0f) "Not rated" else "${intensity.toInt()}/10")
        }
        Slider(
            value = intensity,
            onValueChange = { intensity = it },
            onValueChangeFinished = { save(day.copy(craving = intensity.toInt())) },
            valueRange = 0f..10f,
            steps = 9,
            modifier = Modifier.semantics {
                contentDescription = "Craving intensity"
                stateDescription = "${intensity.toInt()} out of 10"
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Body("No cravings")
            Body("Extremely strong")
        }
        HorizontalDivider()
        CenteredHeading("Main craving trigger", MaterialTheme.typography.titleMedium)
        habit.cravingTriggers().forEach { trigger ->
            Choice(trigger, day.trigger == trigger) { save(day.copy(trigger = trigger)) }
        }
    }
}
