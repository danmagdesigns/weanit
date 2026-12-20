package com.example.weanit

internal enum class CoinMilestone(
    val id: String,
    val title: String,
    val requirement: String,
    val target: Int
) {
    FIRST_LOG("first-log", "Log your first Wean It", "Make your first entry", 1),
    WEEK_ONE("week-one", "Week 1", "Finish 7 daily check-ins", 7),
    GAME_HOUR("game-hour", "Game Hour", "Play distraction games for a combined 60 minutes in a single day.", 1),
    // Craving tool coins sit with Game Hour, as they're earned the same way: by using the tools.
    FIRST_STEPS("first-steps", "First Steps", "Finish your first walk with the Walking craving tool", 1),
    HALF_HOUR_HERO("half-hour-hero", "Half Hour Hero", "Go on a walk of 30 minutes or more with the Walking craving tool", 1),
    POWER_HOUR("power-hour", "Power Hour", "Go on a walk of 60 minutes or more with the Walking craving tool", 1),
    // Goal coins sit just before On Plan in the Achievements list: daily goals first, then weekly goals.
    PERFECT_DAY("perfect-day", "Perfect Day", "Meet all 3 daily goals in one day", 1),
    GOAL_STREAK_3("goal-streak-3", "3-Day Goal Streak", "Meet all 3 daily goals 3 days in a row", 3),
    GOAL_STREAK_7("goal-streak-7", "7-Day Goal Streak", "Meet all 3 daily goals 7 days in a row", 7),
    GOAL_STREAK_14("goal-streak-14", "14-Day Goal Streak", "Meet all 3 daily goals 14 days in a row", 14),
    GOAL_GETTER_10("goal-getter-10", "Goal Getter 10", "Meet 10 daily goals", 10),
    GOAL_GETTER_30("goal-getter-30", "Goal Getter 30", "Meet 30 daily goals", 30),
    WEEKLY_WIN("weekly-win", "Weekly Win", "Meet your first weekly goal", 1),
    PERFECT_WEEK("perfect-week", "Perfect Week", "Meet all 3 weekly goals in one week", 1),
    WEEKLY_10("weekly-10", "Weekly 10", "Meet 10 weekly goals", 10),
    WEEKLY_25("weekly-25", "Weekly 25", "Meet 25 weekly goals", 25),
    PERFECT_MONTH("perfect-month", "Perfect Month", "Have 4 Perfect Weeks in a row", 4),
    ON_PLAN("on-plan", "On Plan", "Finish 7 days at or below your daily cap", 7),
    WEEK_TWO("week-two", "Week 2", "Finish 14 daily check-ins", 14),
    WEEK_THREE("week-three", "Week 3", "Finish 21 daily check-ins", 21),
    MONTH_ONE("month-one", "1 Month", "Finish 30 daily check-ins", 30),
    MONTH_TWO("month-two", "2 Months", "Finish 60 daily check-ins", 60),
    MONTH_THREE("month-three", "3 Months", "Finish 90 daily check-ins", 90),
    MONTH_FOUR("month-four", "4 Months", "Finish 120 daily check-ins", 120),
    MONTH_FIVE("month-five", "5 Months", "Finish 150 daily check-ins", 150),
    MONTH_SIX("month-six", "6 Months", "Finish 180 daily check-ins", 180),
    MONTH_SEVEN("month-seven", "7 Months", "Finish 210 daily check-ins", 210),
    MONTH_EIGHT("month-eight", "8 Months", "Finish 240 daily check-ins", 240),
    MONTH_NINE("month-nine", "9 Months", "Finish 270 daily check-ins", 270),
    MONTH_TEN("month-ten", "10 Months", "Finish 300 daily check-ins", 300),
    MONTH_ELEVEN("month-eleven", "11 Months", "Finish 330 daily check-ins", 330),
    YEAR_ONE("year-one", "1 Year", "Finish 365 daily check-ins", 365);

    /** Coins earned with the craving tools. They are shared across habits, so they are tracked outside the habit history. */
    val isActivityCoin: Boolean get() = this == FIRST_STEPS || this == HALF_HOUR_HERO || this == POWER_HOUR

    /** Goal coins only appear while goals are turned on. */
    val isGoalCoin: Boolean get() = this in goalCoins

    /** What the progress count on a locked coin is counting. */
    val progressUnit: String get() = when (this) {
        ON_PLAN -> "days on plan"
        GOAL_STREAK_3, GOAL_STREAK_7, GOAL_STREAK_14 -> "days in a row"
        GOAL_GETTER_10, GOAL_GETTER_30 -> "goals met"
        WEEKLY_WIN, WEEKLY_10, WEEKLY_25 -> "weekly goals met"
        PERFECT_MONTH -> "Perfect Weeks in a row"
        else -> "finished check-ins"
    }

    /** Shown under an earned coin. Each message matches the coin's picture. */
    val celebration: String get() = when (this) {
        FIRST_LOG -> "Congratulations on your very first entry! Every journey starts with a single page, and you’ve just written yours. Being honest about where you’re starting takes real courage. Keep logging and this page will grow into a story you can be proud of."
        WEEK_ONE -> "Seven check-ins, and something has started to grow! Like a seedling reaching for the sun, you’ve planted the habit of noticing your habits. That’s the hardest part done. Keep watering it with each check-in and watch how much it grows."
        GAME_HOUR -> "Game on! You spent a whole hour in one day riding out urges with the games. Every minute you played was a minute the craving didn’t get its way. Next time an urge hits, remember you’ve already beaten it like this before."
        POWER_HOUR -> "A full hour of walking, and you powered through every minute of it! That stopwatch says you have serious staying power. An hour is a long time to keep a craving at bay, and you did it on your own two feet. Charge up and go again whenever you need it."
        HALF_HOUR_HERO -> "Half an hour on your feet! The clock hit 00:30 and you were still going strong. That is a proper walk, and a big chunk of time the craving never got a look in. You have shown you can keep going when it counts, so wear this one with pride."
        FIRST_STEPS -> "Your first walk is done! Lacing up and heading out instead of giving in to a craving is a brilliant swap. Every step put a little more distance between you and the habit. Keep these trainers handy, because your next walk is waiting."
        WEEKLY_WIN -> "Your first weekly goal, and the trophy is yours! Goals that take a whole week ask for patience, and you showed it. This is your first win of many. Keep an eye on this week's goals and go for the next one."
        WEEKLY_10 -> "Ten weekly goals ticked off! Your checklist keeps growing, and each tick shows you sticking with it week after week. That kind of consistency is what real change is made of. Keep ticking them off."
        WEEKLY_25 -> "Twenty-five weekly goals met, and that deserves a medal! Months of steady effort have gone into this one. You keep proving to yourself that you can do it. Wear it with pride and keep going."
        PERFECT_MONTH -> "Four Perfect Weeks in a row, a whole perfect month! You met every weekly goal for four weeks running, and that's royal work. Think about what made this month work and hold on to it. You've earned this crown, so wear it well."
        PERFECT_DAY -> "Three out of three, a perfect day! You met every one of today’s goals. Think about what made today work, like what you did, where you were or who you were with. You’ve proved you can do it, so see if you can do it again tomorrow."
        GOAL_STREAK_3 -> "Three perfect days in a row! Each day was a stepping stone, and you’ve crossed three without slipping. Steady steps like these are how big changes really happen. Keep your footing and head for the next stone."
        GOAL_STREAK_7 -> "A full week of perfect days! Your kite is properly up in the air now, and you’re the one holding the string. Seven days in a row shows this isn’t luck, it’s you. Keep a steady hand and see how high it can fly."
        GOAL_STREAK_14 -> "Fourteen perfect days in a row! You’ve built a bridge from your old routine to a new one, one day at a time. Two weeks of meeting every goal is a huge achievement. These habits are becoming part of who you are, so keep crossing."
        PERFECT_WEEK -> "A perfect week! You met every one of this week’s goals, and that deserves a gold star for every day. Look back over your week and notice what helped you most. Bring those things into next week and keep the stars coming."
        GOAL_GETTER_10 -> "Bullseye! You’ve hit 10 daily goals, and every one was a small win that counts. Aiming for something and hitting it builds real confidence. Keep your eye on the target, as your next 10 are already lining up."
        GOAL_GETTER_30 -> "Thirty goals met, and you’ve reached the summit! Look back down the path and see how far you’ve climbed, one goal at a time. Getting here took patience and determination. Enjoy the view, then pick your next peak."
        ON_PLAN -> "Seven days at or below your daily cap! Your plan is working, and you’re the one making it work. Every day within your cap is a shield against the old habit creeping back. Think about what helped on those days and keep that shield up."
        WEEK_TWO -> "Two weeks of check-ins! The path ahead is getting clearer with every step you take. You keep showing up for yourself, and that’s how lasting change is built. Keep following the path, as Week 3 is just ahead."
        WEEK_THREE -> "21 check-ins, and you’ve planted your flag! Three weeks is when new routines really start to stick. Take a moment to feel proud of how far you’ve come. You’ve claimed this ground, so keep moving forward."
        MONTH_ONE -> "A whole month of check-ins! Thirty entries light the way like a lantern, showing you where your habits come from and where they’re heading. That kind of understanding is powerful. Keep your lantern lit as you walk into month two."
        MONTH_TWO -> "Two months of check-ins! You’ve crossed the bridge from trying something new to making it part of everyday life. Sixty entries show real commitment. Look back at the changes that felt easiest and lean on them as you keep going."
        MONTH_THREE -> "Three months of check-ins! Your compass is set and you know which way you’re heading. Ninety days of showing up is a big milestone that many people never reach. Trust your direction and keep going."
        MONTH_FOUR -> "Four months of check-ins! A new day is rising, and you’re the one who made it happen. You’ve kept coming back through busy days and quiet ones, good days and hard ones. Give yourself credit and enjoy the sunrise, because you’ve earned it."
        MONTH_FIVE -> "Five months of check-ins! Like a lighthouse, you’ve stayed steady through calm days and stormy ones. That kind of steadiness can guide you through anything. The halfway milestone is just ahead, so keep your light shining."
        MONTH_SIX -> "Half a year of check-ins, and the trophy is yours! Six months of showing up for yourself is a true champion’s effort. Think back to where you started and see how much has changed. You’re halfway to a full year, so lift that trophy high and keep going."
        MONTH_SEVEN -> "Seven months of check-ins! You’ve sailed past the halfway mark and you’re heading for open water. Every check-in keeps your boat on course. Enjoy how far you’ve travelled and keep the wind in your sails."
        MONTH_EIGHT -> "Eight months of check-ins! You’re rising above the habits that once held you down. Notice how much easier some things feel now compared with when you started. Keep floating upwards, as the view only gets better from here."
        MONTH_NINE -> "Nine months of check-ins! Your new habits have truly moved in and made themselves at home. You’ve kept going through all of life’s ups and downs, and that takes real strength. Settle in and be proud of what you’ve built."
        MONTH_TEN -> "Ten months of check-ins! Look through the telescope and you can almost see the one-year coin, just 65 check-ins away. You’ve come so far, and the finish line is in sight. Keep your eyes on the stars and keep going."
        MONTH_ELEVEN -> "Eleven months of check-ins! The gates to a full year are swinging open in front of you. Just one more month and you’ll walk through them. You’ve worked so hard for this, so keep going, you’re nearly there."
        YEAR_ONE -> "One full year of check-ins. Congratulations! You showed up 365 times, and look at what has grown. Your first entry was a tiny seed, and now it’s a strong, deep-rooted tree. Take a moment to look back at where you started and celebrate every step. You should be incredibly proud."
    }

    fun estimatedSavings(tracker: Tracker): Double? {
        if (this == GAME_HOUR || isActivityCoin || isGoalCoin) return null
        val profile = tracker.profile ?: return null
        if (profile.costPerPouch <= 0) return null
        val days = tracker.days.values.sortedBy { it.date }
        val completed = days.filter { it.status != DayStatus.OPEN && it.usageTotal != null }
        val milestoneDays = when (this) {
            FIRST_LOG -> {
                val first = days.firstOrNull { (it.usageTotal ?: 0.0) > 0 } ?: return null
                completed.filter { it.date <= first.date }
            }
            ON_PLAN -> {
                val last = completed.filter(::isOnPlan).getOrNull(target - 1) ?: return null
                completed.takeWhile { it.date <= last.date }
            }
            else -> completed.take(target)
        }
        return milestoneDays.takeIf { it.isNotEmpty() }
            ?.sumOf { profile.dailyBaseline - requireNotNull(it.usageTotal) }
            ?.times(profile.costPerPouch)
    }

    fun progress(tracker: Tracker): Int = when (this) {
        GAME_HOUR -> 0 // Game time is shared across habits and tracked separately.
        FIRST_STEPS, HALF_HOUR_HERO, POWER_HOUR -> 0 // Walks are shared across habits and tracked separately, like Game Hour.
        FIRST_LOG -> if (tracker.days.values.any { (it.usageTotal ?: 0.0) > 0 }) 1 else 0
        WEEK_ONE, WEEK_TWO, WEEK_THREE, MONTH_ONE, MONTH_TWO, MONTH_THREE,
        MONTH_FOUR, MONTH_FIVE, MONTH_SIX, MONTH_SEVEN, MONTH_EIGHT, MONTH_NINE,
        MONTH_TEN, MONTH_ELEVEN, YEAR_ONE -> tracker.days.values.count {
            it.status == DayStatus.FINISHED || it.status == DayStatus.ROUGH
        }
        ON_PLAN -> if (tracker.profile?.habit == Habit.ALCOHOL) 0 else tracker.days.values.count(::isOnPlan)
        PERFECT_DAY -> if (tracker.goalsEnabled) tracker.perfectDayCount() else 0
        GOAL_STREAK_3, GOAL_STREAK_7, GOAL_STREAK_14 -> if (tracker.goalsEnabled) tracker.longestGoalStreak() else 0
        PERFECT_WEEK -> if (tracker.goalsEnabled) tracker.perfectWeekCount(todayDate()) else 0
        GOAL_GETTER_10, GOAL_GETTER_30 -> if (tracker.goalsEnabled) tracker.dailyGoalsMet() else 0
        WEEKLY_WIN, WEEKLY_10, WEEKLY_25 -> if (tracker.goalsEnabled) tracker.weeklyGoalsMet(todayDate()) else 0
        PERFECT_MONTH -> if (tracker.goalsEnabled) tracker.longestPerfectWeekRun(todayDate()) else 0
    }
}

private val goalCoins = setOf(
    CoinMilestone.PERFECT_DAY, CoinMilestone.GOAL_STREAK_3, CoinMilestone.GOAL_STREAK_7, CoinMilestone.GOAL_STREAK_14,
    CoinMilestone.PERFECT_WEEK, CoinMilestone.GOAL_GETTER_10, CoinMilestone.GOAL_GETTER_30,
    CoinMilestone.WEEKLY_WIN, CoinMilestone.WEEKLY_10, CoinMilestone.WEEKLY_25, CoinMilestone.PERFECT_MONTH
)

internal fun isOnPlan(day: Day): Boolean =
    day.status == DayStatus.FINISHED && (day.vaping?.let { vape ->
        vape.planned && (vape.sessions?.let { it <= day.cap } ?: (vape.withinPlan == true))
    } ?: (day.actual.size <= day.cap))

internal fun Tracker.unlockedCoins(): Set<String> =
    earnedCoins + CoinMilestone.entries.filter { it.progress(this) >= it.target }.map { it.id }
