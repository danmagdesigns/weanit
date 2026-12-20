package com.example.weanit

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.FileNotFoundException

@Composable
internal fun Coins(
    tracker: Tracker, selected: CoinMilestone?, gameHourEarned: Boolean, activityCoins: Set<String>,
    select: (CoinMilestone?) -> Unit
) {
    val gridState = rememberLazyGridState()
    // Game Hour and the walking coins are shared across habits, so they're tracked outside the habit's own history.
    val unlocked = tracker.unlockedCoins() +
        (if (gameHourEarned) setOf(CoinMilestone.GAME_HOUR.id) else emptySet()) + activityCoins
    val milestones = CoinMilestone.entries.filter {
        (tracker.profile?.habit != Habit.ALCOHOL || it != CoinMilestone.ON_PLAN) &&
            // Goal coins are hidden while goals are off, unless already earned.
            (!it.isGoalCoin || tracker.goalsEnabled || it.id in unlocked)
    }
    // Every coin opens its details, locked or not, so users can see how to earn it.
    if (selected != null) {
        AchievementDetail(selected, tracker, earned = selected.id in unlocked) { select(null) }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(if (isLargeText()) 2 else 3),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Header("Achievements", "${milestones.count { it.id in unlocked }} of ${milestones.size} unlocked")
        }
        items(milestones, key = { it.id }) { milestone ->
            val earned = milestone.id in unlocked
            Column(
                modifier = Modifier.fillMaxWidth()
                    .clickable(onClickLabel = "view details") { select(milestone) }
                    // TalkBack says whether each coin is unlocked, as the artwork only shows it by colour.
                    .semantics { stateDescription = if (earned) "Unlocked" else "Locked" }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CoinArtwork(milestone, earned, 88.dp)
                Text(milestone.title, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun AchievementDetail(
    milestone: CoinMilestone,
    tracker: Tracker,
    newlyUnlocked: Boolean = false,
    earned: Boolean = true,
    back: () -> Unit
) = Screen {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (newlyUnlocked) Text(
            "You’ve unlocked an achievement!",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        CoinArtwork(milestone, earned, 300.dp)
        Text(milestone.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    }
    Panel {
        Text(
            milestone.requirement,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        // Game Hour shows today's play time, which starts again from zero each day.
        if (!earned && milestone == CoinMilestone.GAME_HOUR) {
            val context = LocalContext.current
            val minutes = (playedToday(context) / 60_000L).toInt().coerceIn(0, 60)
            val label = if (minutes == 1) "1 min" else "$minutes mins"
            SummaryFigures(listOf(SummaryValue("Played today", "$label of 60")))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { minutes / 60f },
                modifier = Modifier.fillMaxWidth()
            )
            Body(if (minutes == 0) "Play any of the craving games to start the clock. Time from every game adds together."
                else "${60 - minutes} more ${if (60 - minutes == 1) "minute" else "minutes"} today to earn it. Time from every game adds together.")
            Body("The count starts again at midnight.")
        }
        // Walk-length coins show the longest walk so far.
        val walkMinutes = milestone.walkMinutesNeeded()
        if (!earned && walkMinutes != null) {
            val context = LocalContext.current
            val longest = remember(context) { ActivityStore(context).records().longestWalkMillis }
            val minutes = (longest / 60_000L).toInt().coerceIn(0, walkMinutes)
            val label = if (minutes == 1) "1 min" else "$minutes mins"
            SummaryFigures(listOf(SummaryValue("Longest walk", "$label of $walkMinutes")))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { minutes / walkMinutes.toFloat() },
                modifier = Modifier.fillMaxWidth()
            )
            Body("It needs to be one walk. Separate walks don't add together.")
        }
        // Locked coins show how far along you are.
        if (!earned && milestone.target > 1 && milestone != CoinMilestone.GAME_HOUR) {
            val done = milestone.progress(tracker).coerceIn(0, milestone.target)
            val unit = milestone.progressUnit
            SummaryFigures(listOf(SummaryValue("Progress so far", "$done/${milestone.target}")))
            androidx.compose.material3.LinearProgressIndicator(
                progress = { done.toFloat() / milestone.target },
                modifier = Modifier.fillMaxWidth()
            )
            Body("$done of ${milestone.target} $unit. ${milestone.target - done} to go.")
            if (milestone.progressUnit == "finished check-ins") {
                Body("A check-in counts once you finish that day, or record a total for a day you missed.")
            }
        }
        if (earned) Text(
            milestone.celebration,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
    // Savings are only shown for earned coins; a locked coin has not reached its milestone yet.
    if (earned) milestone.estimatedSavings(tracker)?.takeIf { it > 0 }?.let { savings ->
        val profile = requireNotNull(tracker.profile)
        val amount = profile.moneyLabel(savings)
        if (amount != profile.moneyLabel(0.0)) Panel {
            CenteredHeading("You've potentially saved $amount!", MaterialTheme.typography.titleMedium)
        }
    }
    // The way out sits at the bottom, where a thumb naturally rests.
    if (newlyUnlocked) Primary("Continue", back) else Secondary("Back to achievements", back)
}

@Composable
private fun CoinArtwork(milestone: CoinMilestone, earned: Boolean, size: Dp) {
    if (!earned) {
        Box(Modifier.size(size).padding(size * 0.045f).background(CoinSilhouette, CircleShape))
        return
    }

    val assets = LocalContext.current.assets
    val artwork = remember(assets, milestone, size) {
        try {
            val options = BitmapFactory.Options().apply { inSampleSize = if (size <= 100.dp) 4 else 1 }
            assets.open("coins/${milestone.id}.png").use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
        } catch (_: FileNotFoundException) {
            null
        }
    }
    if (artwork != null) {
        Image(
            bitmap = artwork,
            contentDescription = null, // a11y: decorative, the coin title is read beside it
            modifier = Modifier.size(size)
        )
        return
    }

    val light = Color(0xFFFFE58B)
    val shade = Color(0xFFD49A27)
    val ink = Color(0xFF4F350A)
    Box(
        modifier = Modifier.size(size)
            .background(Brush.linearGradient(listOf(light, shade)), CircleShape)
            .border(2.dp, shade, CircleShape)
            .padding(6.dp)
            .border(1.dp, ink.copy(alpha = 0.6f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        val mark = when (milestone) {
            CoinMilestone.FIRST_LOG -> "1"
            CoinMilestone.GAME_HOUR -> "60"
            CoinMilestone.FIRST_STEPS -> "1st"
            CoinMilestone.HALF_HOUR_HERO -> "30m"
            CoinMilestone.POWER_HOUR -> "60m"
            CoinMilestone.WEEKLY_WIN -> "W1"
            CoinMilestone.WEEKLY_10 -> "W10"
            CoinMilestone.WEEKLY_25 -> "W25"
            CoinMilestone.PERFECT_MONTH -> "M★"
            CoinMilestone.WEEK_ONE -> "01"
            CoinMilestone.WEEK_TWO -> "2"
            CoinMilestone.WEEK_THREE -> "3"
            CoinMilestone.MONTH_ONE -> "1M"
            CoinMilestone.MONTH_TWO -> "2M"
            CoinMilestone.MONTH_THREE -> "3M"
            CoinMilestone.MONTH_FOUR -> "4M"
            CoinMilestone.MONTH_FIVE -> "5M"
            CoinMilestone.MONTH_SIX -> "6M"
            CoinMilestone.MONTH_SEVEN -> "7M"
            CoinMilestone.MONTH_EIGHT -> "8M"
            CoinMilestone.MONTH_NINE -> "9M"
            CoinMilestone.MONTH_TEN -> "10M"
            CoinMilestone.MONTH_ELEVEN -> "11M"
            CoinMilestone.YEAR_ONE -> "1Y"
            CoinMilestone.ON_PLAN -> "✓"
            CoinMilestone.PERFECT_DAY -> "★"
            CoinMilestone.GOAL_STREAK_3 -> "3★"
            CoinMilestone.GOAL_STREAK_7 -> "7★"
            CoinMilestone.GOAL_STREAK_14 -> "14★"
            CoinMilestone.PERFECT_WEEK -> "W★"
            CoinMilestone.GOAL_GETTER_10 -> "10✓"
            CoinMilestone.GOAL_GETTER_30 -> "30✓"
        }
        Text(mark, color = ink, style = MaterialTheme.typography.titleLarge)
    }
}

private val CoinSilhouette = Color(0xFF828282)
