package com.example.weanit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import com.example.weanit.ui.theme.LocalReadingStyles
import com.example.weanit.ui.theme.LocalTextDensities

/**
 * True when text is wide enough (phone text size, app text size, letter spacing, or a mix) that
 * side-by-side layouts get cramped, so they switch to one item per line.
 */
@Composable
internal fun isLargeText(): Boolean =
    LocalDensity.current.fontScale * (LocalReadingStyles.current?.widthFactor ?: 1f) >= 1.3f

/**
 * Draws [content] at the phone's own text size and without Letter spacing, ignoring Wean It's reading
 * settings for size and spacing. Used for game screens so games always look the same.
 */
@Composable
internal fun GameTextSize(content: @Composable () -> Unit) {
    val system = LocalTextDensities.current.system ?: LocalDensity.current
    val styles = LocalReadingStyles.current
    CompositionLocalProvider(LocalDensity provides system) {
        if (styles == null) content()
        else MaterialTheme(colorScheme = MaterialTheme.colorScheme, shapes = MaterialTheme.shapes, typography = styles.plain, content = content)
    }
}

/** Draws [content] at Wean It's chosen text size again, e.g. the urge rating that opens from inside a game. */
@Composable
internal fun AppTextSize(content: @Composable () -> Unit) {
    val app = LocalTextDensities.current.app ?: LocalDensity.current
    val styles = LocalReadingStyles.current
    CompositionLocalProvider(LocalDensity provides app) {
        if (styles == null) content()
        else MaterialTheme(colorScheme = MaterialTheme.colorScheme, shapes = MaterialTheme.shapes, typography = styles.spaced, content = content)
    }
}

/** One statistic shown in its own box, e.g. "Recorded use" / "4 pouches". */
internal data class Stat(val label: String, val value: String)

/**
 * Statistics as a grid of small boxes, two per row (one per row when text is large), so reviews and reports
 * read at a glance instead of as paragraphs. TalkBack reads each box as "label, value".
 */
@Composable
internal fun StatBoxes(stats: List<Stat>) {
    if (stats.isEmpty()) return
    val perRow = if (isLargeText()) 1 else 2
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.chunked(perRow).forEach { row ->
            // Boxes in a row share the tallest box's height, so they always line up evenly.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { stat ->
                    Box(Modifier.weight(1f).fillMaxHeight().clearAndSetSemantics {
                        contentDescription = "${stat.label}, ${spokenText(spokenValue(stat.value))}"
                    }) {
                        Panel(Modifier.fillMaxHeight()) {
                            Body(stat.label)
                            Text(stat.value, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
                if (row.size < perRow) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * One big figure in a summary panel. [small] is for longer values such as times.
 * [announce] makes TalkBack say the new value when it changes, e.g. after logging a use.
 */
internal data class SummaryValue(val label: String, val value: String, val small: Boolean = false, val announce: Boolean = false)

/** "1/4" is read aloud as "1 of 4"; other values are read as shown. */
internal fun spokenValue(value: String): String =
    Regex("""^(\d+)/(\d+)$""").replace(value) { "${it.groupValues[1]} of ${it.groupValues[2]}" }

/** Big figures side by side, or one per line when text is large so nothing gets squashed. */
@Composable
internal fun SummaryFigures(figures: List<SummaryValue>) {
    if (figures.isEmpty()) return
    if (isLargeText()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        figures.forEach { SummaryFigure(it, Modifier.fillMaxWidth()) }
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        figures.forEach { SummaryFigure(it, Modifier.weight(1f)) }
    }
}

@Composable
private fun SummaryFigure(figure: SummaryValue, modifier: Modifier) {
    // TalkBack reads the label and value together, e.g. "Sessions, 1 of 4". No visual change.
    Column(modifier.clearAndSetSemantics {
        contentDescription = "${figure.label}, ${spokenValue(figure.value)}"
        if (figure.announce) liveRegion = LiveRegionMode.Polite
    }) {
        Body(figure.label)
        Text(figure.value, style = if (figure.small) MaterialTheme.typography.titleMedium
            else MaterialTheme.typography.headlineSmall)
    }
}

/**
 * Daily summary for tobacco and weed on the shared Today screen, matching the pouch summary:
 * logged against cap, what is left, the next suggestion, progress, and the daily target buttons.
 */
@Composable
internal fun HabitDaySummary(day: Day, profile: Profile, clock: ClockFormat, setTarget: (Int) -> Unit) {
    val open = day.status == DayStatus.OPEN
    val next = if (open) day.slots.firstOrNull { it.type != SlotType.SKIPPED }?.minute else null
    Panel {
        SummaryFigures(listOf(
            SummaryValue(profile.units.replaceFirstChar { it.uppercase() }, "${day.actual.size}/${day.cap}", announce = true),
            SummaryValue("Left today", "${(day.cap - day.actual.size).coerceAtLeast(0)}"),
            SummaryValue("Next suggested", next?.let { bedtimeLabel(it, clock) } ?: "None", small = true)
        ))
        LinearProgressIndicator(
            progress = { (day.actual.size.toFloat() / day.cap.coerceAtLeast(1)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        )
        when {
            day.status == DayStatus.FINISHED -> Text("Day finished", color = MaterialTheme.colorScheme.secondary)
            day.actual.size > day.cap -> Text("Over today’s cap", color = MaterialTheme.colorScheme.error)
            day.actual.size == day.cap -> Body("Daily cap reached")
        }
        Body("${day.spacing} min spacing · Bedtime ${bedtimeLabel(day.bedtime, clock)}" +
            if (day.manual) " · Manual plan" else "")
        if (open) DailyTargetChips(day, setTarget)
    }
}
