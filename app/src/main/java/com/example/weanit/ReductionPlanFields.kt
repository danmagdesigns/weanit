package com.example.weanit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable
internal fun ReductionPlanFields(draft: PlanDraft, units: String, editBaseline: Boolean, change: (PlanDraft) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val target = draft.target
    val plan = draft.plan()
    val steps = draft.customSteps ?: plan?.steps?.dropLast(1).orEmpty()
    Panel {
        if (editBaseline) {
            Goal.entries.forEach { goal ->
                Choice(goal.label, draft.goal == goal) { change(draft.copy(goal = goal, customSteps = null)) }
            }
            Field("Starting $units per day", draft.baseline) { change(draft.copy(baseline = it)) }
        } else {
            Body("Starting amount · ${draft.baseline} $units per day")
        }
        if (draft.goal == Goal.CUT_DOWN) {
            Field("Target $units per day", draft.targetText) { change(draft.copy(targetText = it)) }
        } else {
            Body("Target · 0 $units per day")
        }
        PlanDateField("Start date", draft.start) { change(draft.copy(start = it)) }
        CenteredHeading("Example timelines", MaterialTheme.typography.titleMedium)
        (1..3).forEach { months ->
            val end = planMonthOffset(draft.start, months)
            val label = if (months == 1) "1 month" else "$months months"
            Choice("$label · ${dateLabel(end)}", draft.end == end) {
                change(draft.copy(end = end, customSteps = null))
            }
        }
        PlanDateField(if (draft.goal == Goal.QUIT) "Target quit date" else "Target date", draft.end) {
            change(draft.copy(end = it))
        }
        val baseline = draft.startingCap
        if (baseline != null && target != null && target in 0 until baseline && draft.end > draft.start) {
            val reduction = baseline - target
            val duration = planDaysBetween(draft.start, draft.end)
            val suggestedDays = ((reduction + 1) / 2 - 1) * 7
            if (reduction >= 4 && duration < suggestedDays) {
                val suggestedEnd = shiftDate(draft.start, suggestedDays)
                Body("This timeline groups reductions close together. Try ${dateLabel(suggestedEnd)} or later for more time at each step.")
                Secondary("Preview a longer plan") {
                    change(draft.copy(end = suggestedEnd, customSteps = null))
                }
            }
        }
        if (plan == null) {
            Body("Choose a lower target and an end date after the start date. Edited steps must start on the start date and stay in descending order by amount.")
        }
    }
    if (draft.vaping) {
        Panel {
            CenteredHeading("Nicotine strength plan", MaterialTheme.typography.titleMedium)
            val strength = draft.pouchStrength.orEmpty()
            if (editBaseline) Field("Starting strength (mg/mL)", strength) { change(draft.copy(pouchStrength = it)) }
            else if (strength.isNotBlank()) Body("Starting strength · $strength mg/mL")
            if (strength.isBlank()) Body("Add a starting strength to plan lower strengths.")
            else {
                Field("Lower strengths in order (mg/mL, optional)", draft.lowerStrengths.orEmpty()) {
                    change(draft.copy(lowerStrengths = it))
                }
                Body("Use strengths you can get, separated by commas. Enter 0 for nicotine-free.")
                if (!draft.lowerStrengths.isNullOrBlank()) {
                    Field("Strength change dates (optional)", draft.vapeStrengthDates) {
                        change(draft.copy(vapeStrengthDates = it))
                    }
                    Body("Use DD-MM-YYYY, separated by commas, or leave blank to space the changes across the plan.")
                }
                if (plan == null) Body("Check that strength steps descend and their dates fit the plan.")
                plan?.let { StrengthScheduleRows(it, "mg/mL") }
            }
        }
    } else if (draft.pouchStrength != null) {
        Panel {
            CenteredHeading("Nicotine strength plan", MaterialTheme.typography.titleMedium)
            if (editBaseline) Field("Starting strength (mg per pouch)", draft.pouchStrength) {
                change(draft.copy(pouchStrength = it))
            } else Body("Starting strength · ${draft.pouchStrength} mg per pouch")
            Body("Suggested strengths use labelled mg per pouch. Check the tin when switching products.")
            if (draft.lowerStrengths == null) {
                Secondary("Edit strength steps") {
                    val values = plan?.strengths.orEmpty().drop(1).joinToString(", ") { it.mg.strengthInput() }
                    change(draft.copy(lowerStrengths = values))
                }
            } else {
                Field("Lower strengths in order (mg)", draft.lowerStrengths) { change(draft.copy(lowerStrengths = it)) }
                Body("Separate strengths with commas, for example 6, 4, 3, 1.5. Leave blank to keep one strength.")
                val startingMg = draft.pouchStrength.amount()
                if (startingMg != null) Body("Lower strengths found in UK listings · " +
                    pouchStrengthOptions.filter { it < startingMg }.joinToString(", ") { it.strengthInput() })
                Secondary("Use suggested strengths") { change(draft.copy(lowerStrengths = null)) }
            }
            if (plan == null && draft.lowerStrengths != null) {
                Body("Use lower strengths in descending order, with one step per available date.")
            }
            plan?.let { StrengthScheduleRows(it) }
        }
    }
    if (steps.isNotEmpty()) {
        Panel {
            CenteredHeading("Schedule preview", MaterialTheme.typography.titleLarge)
            Body("Each daily cap stays in effect until the next change.")
            if (draft.customSteps != null) Secondary("Regenerate suggested steps") {
                change(draft.copy(customSteps = null))
            }
            steps.forEachIndexed { index, step ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${dateLabel(step.date)} · ${step.cap} $units/day", Modifier.weight(1f))
                    TextButton({ editing = index }) { Text("Edit") }
                }
            }
            if (draft.end.isNotEmpty() && target != null) {
                Body("${dateLabel(draft.end)} · $target $units/day (target)")
            }
            if (plan != null && planDaysBetween(draft.start, plan.end) > steps.size) {
                Secondary("Add a step") { editing = -1 }
            }
        }
    }
    editing?.let { index ->
        val step = steps.getOrNull(index)
        var date by rememberSaveable(index) { mutableStateOf(step?.date ?: draft.start) }
        var cap by rememberSaveable(index) { mutableStateOf(step?.cap?.toString().orEmpty()) }
        DialogContent("Edit daily cap", { editing = null }) {
            if (index == 0) Body("Start date · ${dateLabel(draft.start)}")
            else PlanDateField("Step date", date) { date = it }
            Field("$units per day", cap) { cap = it }
            val dayCap = cap.trim().toIntOrNull()
            val updated = if (dayCap != null) ArrayList(steps).apply {
                if (index < 0) add(PlanStep(date, dayCap)) else set(index, PlanStep(date, dayCap))
            } else null
            val candidate = updated?.let { draft.copy(customSteps = it) }
            if (candidate?.plan() != null) Primary("Save step") { change(candidate); editing = null }
            else Body("Choose a unique date before the target and an amount that fits between the surrounding steps.")
            if (index > 0) PlainAction("Remove step") {
                change(draft.copy(customSteps = ArrayList(steps.filterIndexed { i, _ -> i != index })))
                editing = null
            }
        }
    }
}

@Composable
internal fun ReductionPlanScreen(profile: Profile, today: String, days: Map<String, Day>, save: (Goal, ReductionPlan) -> Unit, back: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf(profile.reductionPlan == null) }
    var draft by rememberSaveable { mutableStateOf(PlanDraft.from(profile, today)) }
    BackHandler {
        if (editing && profile.reductionPlan != null) editing = false else back()
    }
    Screen {
        PlainAction(if (editing) "Cancel" else "Back") {
            if (editing && profile.reductionPlan != null) editing = false else back()
        }
        Header(if (editing) "Edit your plan" else "Your reduction plan")
        if (editing) {
            ReductionPlanFields(draft, profile.units, editBaseline = true) { draft = it }
            val plan = draft.plan()
            Button(onClick = { plan?.let { save(draft.goal, it); editing = false } },
                modifier = Modifier.fillMaxWidth(), enabled = plan != null) { Text("Save plan") }
        } else {
            val plan = requireNotNull(profile.reductionPlan)
            Body("${plan.startingCap} to ${plan.target} ${profile.units} per day by ${dateLabel(plan.end)}")
            Body("Plan caps apply when you start a new check-in. Existing check-ins keep their saved caps.")
            Secondary("Edit plan") {
                draft = PlanDraft.from(profile, today)
                editing = true
            }
            val strengthUnit = if (profile.habit == Habit.VAPING) "mg/mL" else "mg per pouch"
            CheckInCalendar(days, today, plan.start, plan.end, plan, profile.units, strengthUnit)
            if (plan.strengths.isNotEmpty()) Panel {
                CenteredHeading("Nicotine strength plan", MaterialTheme.typography.titleMedium)
                StrengthScheduleRows(plan, strengthUnit)
            }
        }
    }
}

@Composable
private fun StrengthScheduleRows(plan: ReductionPlan, unit: String = "mg per pouch") {
    plan.strengths.filter { plan.capOn(it.date) > 0 }.forEach { step ->
        Body("${dateLabel(step.date)} · ${step.mg.strengthInput()} $unit")
    }
    plan.steps.firstOrNull { it.cap == 0 }?.let { Body("${dateLabel(it.date)} · ${if (unit == "mg/mL") "Vape-free target" else "Pouch-free target"}") }
}

@Composable
internal fun CheckInCalendar(
    history: Map<String, Day>, today: String, start: String, end: String,
    plan: ReductionPlan? = null, units: String = "", strengthUnit: String = "mg per pouch"
) {
    val firstMonth = start.take(7) + "-01"
    val lastMonth = end.take(7) + "-01"
    var shown by rememberSaveable(firstMonth, lastMonth) {
        mutableStateOf((today.take(7) + "-01").coerceIn(firstMonth, lastMonth))
    }
    val calendar = planCalendar(shown)
    val formatter = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).apply { timeZone = calendar.timeZone }
    val padding = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val days = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { shown = planMonthOffset(shown, -1) }, enabled = shown > firstMonth,
                modifier = Modifier.semantics { contentDescription = "Previous month" }) { Text("‹") }
            Text(formatter.format(calendar.time), Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { shown = planMonthOffset(shown, 1) }, enabled = shown < lastMonth,
                modifier = Modifier.semantics { contentDescription = "Next month" }) { Text("›") }
        }
        if (plan != null) Body(if (plan.strengths.isEmpty()) "Daily cap · $units" else "Daily cap, then strength in $strengthUnit")
        Body("Gold dates show days you logged something.")
        Row(Modifier.fillMaxWidth()) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach {
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            }
        }
        repeat((padding + days + 6) / 7) { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(7) { weekday ->
                    val number = week * 7 + weekday - padding + 1
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (number in 1..days) {
                            val date = "${shown.take(7)}-${number.toString().padStart(2, '0')}"
                            val cap = plan?.takeIf { date in it.start..it.end }?.capOn(date)
                            val strength = if (cap != null) plan?.strengthOn(date) else null
                            val checkedIn = history[date]?.isCheckedIn() == true
                            val colors = MaterialTheme.colorScheme
                            Surface(
                                color = if (checkedIn) colors.surface else if (date == plan?.end) colors.primary else if (cap != null) colors.primaryContainer else colors.surface,
                                contentColor = if (checkedIn) colors.onSurface else if (date == plan?.end) colors.onPrimary else if (cap != null) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                // One spoken item per day; the number and cap drawn inside are not read separately.
                                modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
                                    val label = if (cap != null) "${dateLabel(date)}, cap $cap $units" else dateLabel(date)
                                    contentDescription = label +
                                        (strength?.let { ", ${it.strengthInput()} $strengthUnit" } ?: "") +
                                        if (checkedIn) ", logged" else ""
                                }
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                                    Text(
                                        number.toString(),
                                        color = if (checkedIn) {
                                            if (LocalContentColor.current.luminance() > 0.5f) Color(0xFFFFD369) else Color(0xFF825500)
                                        } else LocalContentColor.current,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    if (plan != null) Text(cap?.toString() ?: "–", style = MaterialTheme.typography.labelLarge)
                                    if (plan?.strengths?.isNotEmpty() == true) {
                                        Text(strength?.strengthInput() ?: "–", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AddStrengthPlanDialog(
    profile: Profile,
    history: Map<String, Day>,
    plan: ReductionPlan,
    today: String,
    cancel: () -> Unit,
    save: (ReductionPlan) -> Unit
) {
    val start = maxOf(today, plan.start)
    val lastUse = plan.steps.firstOrNull { it.cap == 0 }?.let { shiftDate(it.date, -1) } ?: plan.end
    val latestStrength = history.values.sortedByDescending { it.date }
        .firstNotNullOfOrNull { it.pouches?.used?.lastOrNull()?.mg }
    var initial by rememberSaveable { mutableStateOf((latestStrength ?: profile.strength).strengthInput()) }
    var custom by rememberSaveable { mutableStateOf<String?>(null) }
    val steps = initial.amount()?.let { buildPouchStrengthSteps(start, lastUse, it, custom) }

    DialogContent("Add pouch strength steps", cancel) {
        Body("Preview strength changes from ${dateLabel(start)}. Your daily caps, target date and logs stay as they are.")
        Field("Starting strength (mg per pouch)", initial) { initial = it }
        if (custom == null) {
            Secondary("Edit strength steps") {
                custom = steps.orEmpty().drop(1).joinToString(", ") { it.mg.strengthInput() }
            }
        } else {
            Field("Lower strengths in order (mg)", custom.orEmpty()) { custom = it }
            Body("Separate lower strengths with commas, for example 6, 4, 3, 1.5.")
            Secondary("Use suggested strengths") { custom = null }
        }
        if (steps == null) Body("Enter a valid starting strength and descending steps that fit the remaining dates.")
        else {
            val updated = plan.copy(strengths = steps)
            StrengthScheduleRows(updated)
            Primary("Save strength plan") { save(updated) }
        }
    }
}
