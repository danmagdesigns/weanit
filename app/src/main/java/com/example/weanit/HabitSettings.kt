package com.example.weanit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp

@Composable
internal fun HabitSwitcher(tracker: Tracker, select: (Int) -> Unit) {
    val profile = requireNotNull(tracker.profile)
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        Button({ expanded = true }, Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(profile.switcherLabel, Modifier.weight(1f))
                val tint = LocalContentColor.current
                // a11y: decorative arrow, the button text is read
                Canvas(Modifier.size(20.dp)) {
                    val tip = Offset(center.x, center.y + 3.dp.toPx())
                    val stroke = 2.dp.toPx()
                    drawLine(tint, Offset(center.x - 5.dp.toPx(), center.y - 2.dp.toPx()), tip, stroke, StrokeCap.Round)
                    drawLine(tint, tip, Offset(center.x + 5.dp.toPx(), center.y - 2.dp.toPx()), stroke, StrokeCap.Round)
                }
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text("${profile.switcherLabel} · Active") }, onClick = { expanded = false })
            tracker.otherPlans.forEachIndexed { index, plan ->
                DropdownMenuItem(
                    text = { Text("${plan.profile.switcherLabel} · ${dateLabel(plan.profile.trackingSince)}") },
                    onClick = { expanded = false; select(index) }
                )
            }
        }
    }
}

@Composable
internal fun HabitSettings(tracker: Tracker, save: (Tracker) -> Unit, add: () -> Unit) {
    var pendingDeletion by remember { mutableStateOf<Int?>(null) }
    var editingWeed by remember { mutableStateOf(false) }
    val active = requireNotNull(tracker.profile)
    val profiles = listOf(active) + tracker.otherPlans.map { it.profile }
    Panel {
        CenteredHeading("Your habits", MaterialTheme.typography.titleLarge)
        profiles.forEachIndexed { index, profile ->
            if (index != 0) HorizontalDivider()
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(profile.habitLabel, style = MaterialTheme.typography.titleMedium)
                    Body(if (index == 0) "Active habit" else "Started ${dateLabel(profile.trackingSince)}")
                }
                if (index != 0) Button(onClick = { save(tracker.switchHabit(index - 1)) }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text("Switch")
                }
                Button(onClick = { pendingDeletion = index }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text("Delete")
                }
            }
        }
        if (active.habit == Habit.WEED) {
            Secondary(if (active.weed == null) "Set up weed tracking" else "Weed tracking settings") { editingWeed = true }
        }
        Primary("Add a new habit", add)
    }
    if (editingWeed) WeedSetupDialog(active.weed, dismiss = { editingWeed = false }) {
        save(tracker.copy(profile = active.copy(weed = it)))
        editingWeed = false
    }
    pendingDeletion?.let { index ->
        val profile = profiles[index]
        AlertDialog(
            onDismissRequest = { pendingDeletion = null },
            title = { CenteredHeading("Delete ${profile.habitLabel}?") },
            text = { Body("This permanently deletes this habit’s check-ins, plans and achievements.") },
            dismissButton = { Button(onClick = { pendingDeletion = null }) { Text("Cancel") } },
            confirmButton = {
                Button(onClick = {
                    pendingDeletion = null
                    save(tracker.deleteHabit((index - 1).takeIf { it >= 0 }))
                }) { Text("Delete habit") }
            }
        )
    }
}

private val Profile.switcherLabel: String
    get() = tobacco?.let { "${habit.label} · ${it.kind.label}" } ?: habit.label
