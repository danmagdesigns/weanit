package com.example.weanit

import java.io.Serializable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

internal data class PouchStrengthStep(val date: String, val mg: Double)

internal fun Double.strengthInput(): String = toBigDecimal().stripTrailingZeros().toPlainString()

internal val pouchStrengthOptions = listOf(18.0, 17.0, 14.0, 13.5, 13.2, 12.5, 12.0, 11.0, 10.9, 10.0, 9.0, 8.0, 6.0, 4.0, 3.0, 1.5)
private val suggestedStrengthLadder = listOf(17.0, 14.0, 11.0, 10.0, 8.0, 6.0, 4.0, 3.0, 1.5)

internal fun suggestedPouchStrengths(initial: Double, days: Int): List<Double> =
    suggestedStrengthLadder.filter { it < initial && (initial != 10.0 || it != 8.0) }
        .take((days / 7).coerceAtLeast(if (days > 0) 1 else 0))

internal data class PlanStep(val date: String, val cap: Int) : Serializable

internal data class ReductionPlan(
    val start: String,
    val startingCap: Int,
    val steps: List<PlanStep>,
    val strengths: List<PouchStrengthStep> = emptyList()
) {
    val end: String get() = steps.last().date
    val target: Int get() = steps.last().cap

    fun strengthOn(date: String): Double? =
        if (date < start || capOn(date) == 0) null else strengths.lastOrNull { it.date <= date }?.mg

    fun capOn(date: String): Int = steps.lastOrNull { it.date <= date }?.cap ?: startingCap
}

internal fun planCalendar(date: String): Calendar {
    val utc = TimeZone.getTimeZone("UTC")
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = utc }
    return Calendar.getInstance(utc).apply { time = requireNotNull(format.parse(date)) }
}

internal fun planDaysBetween(start: String, end: String): Int =
    ((planCalendar(end).timeInMillis - planCalendar(start).timeInMillis) / 86_400_000L).toInt()

internal fun planMonthOffset(date: String, months: Int): String {
    val calendar = planCalendar(date).apply { add(Calendar.MONTH, months) }
    return SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = calendar.timeZone }.format(calendar.time)
}

internal fun suggestedPlanSteps(start: String, end: String, baseline: Int, target: Int): List<PlanStep> {
    val days = planDaysBetween(start, end)
    val reduction = baseline - target
    val firstDrop = minOf(2, maxOf(1, baseline / 10), reduction - 1)
    val firstCap = baseline - firstDrop
    val remaining = firstCap - target
    val intervals = minOf(days, remaining, maxOf((days + 6) / 7, (remaining + 1) / 2))
    return listOf(PlanStep(start, firstCap)) + (1..intervals).map { step ->
        PlanStep(
            shiftDate(start, (days * step + intervals - 1) / intervals),
            firstCap - remaining * step / intervals
        )
    }
}

internal data class PlanDraft(
    val goal: Goal,
    val baseline: String,
    val targetText: String = "",
    val start: String = todayDate(),
    val end: String = "",
    val customSteps: ArrayList<PlanStep>? = null,
    val pouchStrength: String? = null,
    val lowerStrengths: String? = null,
    val strengthStart: String? = null,
    val vaping: Boolean = false,
    val vapeStrengthDates: String = ""
) : Serializable {
    val target: Int? get() = if (goal == Goal.QUIT) 0 else targetText.trim().toIntOrNull()
    val startingCap: Int? get() = baseline.trim().toIntOrNull()?.takeIf { it in 1..(if (vaping) 1440 else 200) }

    private fun validInputs(): Boolean {
        val cap = startingCap ?: return false
        val goalCap = target ?: return false
        if (goalCap !in 0 until cap || (goal == Goal.CUT_DOWN && goalCap == 0)) return false
        return validDate(start) && validDate(end) && end > start
    }

    fun plan(): ReductionPlan? {
        if (!validInputs()) return null
        val cap = requireNotNull(startingCap)
        val goalCap = requireNotNull(target)
        val steps = customSteps?.let { rows ->
            val sorted = rows.sortedBy { it.date }
            if (sorted.firstOrNull()?.date != start ||
                sorted.any { !validDate(it.date) || it.date >= end || it.cap !in goalCap..cap } ||
                sorted.zipWithNext().any { (previous, next) -> previous.date == next.date || previous.cap < next.cap }
            ) return null
            sorted + PlanStep(end, goalCap)
        } ?: suggestedPlanSteps(start, end, cap, goalCap)
        val strengths = if (pouchStrength.isNullOrBlank()) emptyList() else {
            val initial = pouchStrength.amount() ?: return null
            val lastUse = steps.firstOrNull { it.cap == 0 }?.let { shiftDate(it.date, -1) } ?: end
            val firstStrengthDay = maxOf(start, strengthStart ?: start)
            if (firstStrengthDay > lastUse && !lowerStrengths.isNullOrBlank()) return null
            val proposed = buildPouchStrengthSteps(firstStrengthDay, lastUse, initial,
                if (vaping) lowerStrengths.orEmpty() else lowerStrengths, allowZero = vaping) ?: return null
            if (!vaping || vapeStrengthDates.isBlank()) proposed else {
                val dates = vapeStrengthDates.split(",").map { parseDateLabel(it) ?: return null }
                if (dates.size != proposed.size - 1 || dates.any { it <= firstStrengthDay || it > lastUse } ||
                    dates.zipWithNext().any { (a, b) -> a >= b }) return null
                proposed.mapIndexed { index, step -> if (index == 0) step else step.copy(date = dates[index - 1]) }
            }
        }
        return ReductionPlan(start, cap, steps, strengths)
    }

    companion object {
        fun from(profile: Profile, today: String): PlanDraft {
            val existing = profile.reductionPlan
            val vaping = profile.habit == Habit.VAPING
            val strength = if (vaping) {
                (existing?.strengths?.firstOrNull()?.mg ?: profile.vape?.product?.mg)?.strengthInput().orEmpty()
            } else if (profile.habit == Habit.POUCHES) {
                (existing?.strengths?.firstOrNull()?.mg ?: profile.strength).strengthInput()
            } else null
            return if (existing == null) PlanDraft(profile.goal, profile.baseline.toString(), start = today, end = profile.quitDate, pouchStrength = strength, vaping = vaping)
            else PlanDraft(
                profile.goal, existing.startingCap.toString(), existing.target.toString(),
                existing.start, existing.end, ArrayList(existing.steps.dropLast(1)), strength,
                existing.strengths.takeIf { it.isNotEmpty() }?.drop(1)?.joinToString(", ") { it.mg.strengthInput() },
                existing.strengths.firstOrNull()?.date, vaping,
                if (vaping) existing.strengths.drop(1).joinToString(", ") { dateLabel(it.date) } else ""
            )
        }
    }
}

internal fun buildPouchStrengthSteps(start: String, lastUse: String, initial: Double, custom: String?, allowZero: Boolean = false): List<PouchStrengthStep>? {
    val days = planDaysBetween(start, lastUse).coerceAtLeast(0)
    val lower = if (custom == null) suggestedPouchStrengths(initial, days) else {
        custom.trim().split(Regex("[,\\s]+")).filter(String::isNotEmpty).map { it.amount() ?: return null }
    }
    if (lower.size > days || (listOf(initial) + lower).zipWithNext().any { (a, b) -> (!allowZero && b == 0.0) || b >= a }) return null
    return listOf(PouchStrengthStep(start, initial)) + lower.mapIndexed { index, mg ->
        val offset = ((days + 1L) * (index + 1) / (lower.size + 1)).toInt()
        PouchStrengthStep(shiftDate(start, offset), mg)
    }
}
