package com.example.weanit

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal class TrackerStore(context: Context) {
    private val preferences = context.getSharedPreferences("wean_it", Context.MODE_PRIVATE)

    /** True when the last read found saved data it could not understand. A copy of that data was kept. */
    var lastReadFailed = false
        private set

    fun read(): Tracker {
        lastReadFailed = false
        val stored = preferences.getString(TRACKER_KEY, null) ?: return Tracker()
        return try {
            decode(JSONObject(stored))
        } catch (error: Exception) {
            // Never crash on launch or in the reminder receiver. Keep the unreadable text under a
            // separate key first, so a later write to TRACKER_KEY cannot destroy the user's history.
            keepUnreadableCopy(stored)
            lastReadFailed = true
            Tracker()
        }
    }

    /** True when [json] can be loaded as habit data. Used to check a backup before restoring it. */
    fun isReadable(json: String): Boolean = runCatching { decode(JSONObject(json)) }.isSuccess

    private fun keepUnreadableCopy(stored: String) {
        val alreadyKept = preferences.all.any { (key, value) ->
            key.startsWith(UNREADABLE_PREFIX) && value == stored
        }
        if (!alreadyKept) {
            // commit() rather than apply(): the copy must be on disk before anything else is saved.
            preferences.edit().putString(UNREADABLE_PREFIX + System.currentTimeMillis(), stored).commit()
        }
    }

    private fun decode(root: JSONObject): Tracker {
        val profile = root.optJSONObject("profile")?.let {
            Profile(
                it.getString("name"), it.getString("product"), it.getDouble("strength"),
                it.getInt("baseline"), it.getInt("first"), it.getInt("bedtime"),
                Goal.valueOf(it.getString("goal")), it.getString("quitDate"), it.getDouble("cost"),
                it.optString("trackingSince", todayDate()),
                Habit.entries.firstOrNull { habit -> habit.name == it.optString("habit") } ?: Habit.POUCHES,
                it.optString("reason"),
                it.optInt("durationMonths").takeIf { months -> months > 0 },
                it.optInt("weeklyUnits").takeIf { units -> units > 0 },
                it.optString("countryCode"), it.optString("currencyCode"),
                it.optJSONObject("tobacco")?.readTobacco(),
                it.optJSONObject("reductionPlan")?.readReductionPlan(),
                it.optJSONObject("vape")?.readVapeSetup(),
                it.optJSONObject("weed")?.readWeedSetup(),
                it.optJSONObject("alcoholGoals")?.let { goals ->
                    AlcoholGoals(goals.getDouble("dailyLimit"), goals.getInt("gapMinutes"), goals.getInt("firstMinute"))
                },
                it.optJSONObject("cravingToolUses")?.let { uses ->
                    uses.keys().asSequence().associateWith { date -> uses.getInt(date) }
                }.orEmpty(),
                // Saved before goals counted from a start date: goals begin today, not in old history.
                if (it.has("goalsSince")) it.getString("goalsSince") else todayDate()
            )
        }
        val goalsJustStarted = root.optJSONObject("profile")?.has("goalsSince") == false
        val days = root.getJSONArray("days").read { index ->
            val value = getJSONObject(index)
            Day(
                value.getString("date"), value.getInt("cap"), value.getInt("spacing"),
                value.getInt("bedtime"), value.getInt("first"),
                value.getJSONArray("actual").read { getInt(it) },
                value.getJSONArray("slots").read {
                    val slot = getJSONObject(it)
                    Slot(slot.getInt("minute"), SlotType.valueOf(slot.getString("type")))
                },
                value.getBoolean("manual"), DayStatus.valueOf(value.getString("status")),
                if (value.has("rough")) value.getInt("rough") else null,
                value.optDouble("alcoholTotal").takeIf { it.isFinite() },
                value.optJSONArray("drinks")?.read {
                    val drink = getJSONObject(it)
                    DrinkLog(
                        drink.getString("name"),
                        drink.getInt("minute"),
                        drink.getDouble("units"),
                        drink.optDouble("volumeMl").takeIf { it.isFinite() },
                        drink.optDouble("abv").takeIf { it.isFinite() },
                        drink.optDouble("alcoholicPourMl").takeIf { it.isFinite() }
                    )
                }.orEmpty(),
                value.optJSONObject("pouches")?.let { checkIn ->
                    PouchCheckIn(
                        checkIn.getJSONArray("products").read { getJSONObject(it).readPouch() },
                        checkIn.getJSONArray("used").read { getJSONObject(it).readPouch() },
                        checkIn.optInt("craving", -1).takeIf { it in 0..10 },
                        checkIn.optString("trigger").takeIf { it.isNotEmpty() }
                    )
                },
                value.optJSONObject("vaping")?.readVapeDay(),
                value.optJSONObject("weed")?.readWeedDay(),
                value.optInt("craving", -1).takeIf { it in 0..10 },
                value.optString("trigger").takeIf { it.isNotEmpty() && !value.isNull("trigger") }
            ).withRepairedPouches().withRepairedWeed().withWellbeingFromPouches()
        }
        val tracker = Tracker(
            profile,
            Appearance.valueOf(root.getString("appearance")),
            days.associateBy { it.date },
            root.optJSONArray("earnedCoins")?.read { getString(it) }?.toSet().orEmpty()
                // Goal coins worked out from history before goals existed are taken back and re-earned for real.
                .filter { id -> !goalsJustStarted || CoinMilestone.entries.none { coin -> coin.id == id && coin.isGoalCoin } }
                .toSet(),
            ClockFormat.entries.firstOrNull { it.name == root.optString("clockFormat") }
                ?: ClockFormat.HOURS_24,
            root.optJSONArray("otherPlans")?.read { decode(getJSONObject(it)) }.orEmpty()
                .mapNotNull { plan -> plan.profile?.let { HabitPlan(it, plan.days, plan.earnedCoins) } },
            AccentTheme.entries.firstOrNull { it.name == root.optString("theme") } ?: AccentTheme.DEFAULT,
            reading = ReadingPreferences(
                dyslexiaMode = root.optBoolean("dyslexiaMode"),
                visualAidMode = root.optBoolean("visualAidMode"),
                background = ReadingBackground.entries.firstOrNull {
                    it.name == root.optString("readingBackground")
                } ?: ReadingBackground.YELLOW,
                ink = ReadingInk.entries.firstOrNull {
                    it.name == root.optString("readingInk")
                } ?: ReadingInk.NAVY,
                textSize = TextSize.entries.firstOrNull { it.name == root.optString("textSize") } ?: TextSize.STANDARD,
                dyslexiaFont = DyslexiaFont.entries.firstOrNull { it.name == root.optString("dyslexiaFont") }
                    ?: DyslexiaFont.COMIC_NEUE,
                letterSpacing = LetterSpacing.entries.firstOrNull { it.name == root.optString("letterSpacing") }
                    ?: LetterSpacing.STANDARD
            ),
            goalsEnabled = root.optBoolean("goalsEnabled", true),
            goalsIntroSeen = root.optBoolean("goalsIntroSeen", false)
        )
        return tracker.copy(earnedCoins = tracker.unlockedCoins())
    }

    fun write(tracker: Tracker) {
        preferences.edit().putString(TRACKER_KEY, encode(tracker).toString()).apply()
    }

    private fun encode(tracker: Tracker): JSONObject {
        val root = JSONObject().put("appearance", tracker.appearance.name)
            .put("clockFormat", tracker.clockFormat.name)
            .put("theme", tracker.theme.name)
            .put("dyslexiaMode", tracker.reading.dyslexiaMode)
            .put("visualAidMode", tracker.reading.visualAidMode)
            .put("readingBackground", tracker.reading.background.name)
            .put("readingInk", tracker.reading.ink.name)
            .put("textSize", tracker.reading.textSize.name)
            .put("dyslexiaFont", tracker.reading.dyslexiaFont.name)
            .put("letterSpacing", tracker.reading.letterSpacing.name)
            .put("earnedCoins", JSONArray(tracker.earnedCoins.toList()))
            .put("goalsEnabled", tracker.goalsEnabled)
            .put("goalsIntroSeen", tracker.goalsIntroSeen)
        tracker.profile?.let {
            root.put("profile", JSONObject()
                .put("name", it.name).put("product", it.product).put("strength", it.strength)
                .put("baseline", it.baseline).put("first", it.first).put("bedtime", it.bedtime)
                .put("goal", it.goal.name).put("quitDate", it.quitDate).put("cost", it.costPerPouch)
                .put("trackingSince", it.trackingSince)
                .put("habit", it.habit.name).put("reason", it.reason)
                .put("durationMonths", it.durationMonths).put("weeklyUnits", it.weeklyUnits)
                .put("countryCode", it.countryCode).put("currencyCode", it.currencyCode)
                .put("tobacco", it.tobacco?.toJson())
                .put("reductionPlan", it.reductionPlan?.toJson())
                .put("vape", it.vape?.toJson())
                .put("weed", it.weed?.toJson())
                .put("alcoholGoals", it.alcoholGoals?.let { goals ->
                    JSONObject().put("dailyLimit", goals.dailyLimit).put("gapMinutes", goals.gapMinutes)
                        .put("firstMinute", goals.firstMinute)
                })
                .put("cravingToolUses", JSONObject(it.cravingToolUses as Map<*, *>))
                .put("goalsSince", it.goalsSince))
        }
        root.put("days", JSONArray(tracker.days.values.map { day ->
            JSONObject().put("date", day.date).put("cap", day.cap).put("spacing", day.spacing)
                .put("bedtime", day.bedtime).put("first", day.first).put("manual", day.manual)
                .put("status", day.status.name).put("rough", day.rough)
                .put("actual", JSONArray(day.actual))
                .put("alcoholTotal", day.alcoholTotal)
                .put("vaping", day.vaping?.toJson())
                .put("weed", day.weed?.toJson())
                .put("craving", day.craving)
                .put("trigger", day.trigger)
                .put("pouches", day.pouches?.let { checkIn ->
                    JSONObject().put("products", JSONArray(checkIn.products.map { it.toJson() }))
                        .put("used", JSONArray(checkIn.used.map { it.toJson() }))
                        .put("craving", checkIn.craving)
                        .put("trigger", checkIn.trigger)
                })
                .put("drinks", JSONArray(day.drinks.map {
                    JSONObject().put("name", it.name).put("minute", it.minute).put("units", it.units)
                        .put("volumeMl", it.volumeMl).put("abv", it.abv).put("alcoholicPourMl", it.alcoholicPourMl)
                }))
                .put("slots", JSONArray(day.slots.map {
                    JSONObject().put("minute", it.minute).put("type", it.type.name)
                }))
        }))
        if (tracker.otherPlans.isNotEmpty()) {
            root.put("otherPlans", JSONArray(tracker.otherPlans.map {
                encode(Tracker(profile = it.profile, days = it.days, earnedCoins = it.earnedCoins))
            }))
        }
        return root
    }

    private fun JSONObject.readPouch() = PouchProduct(
        getString("name"), getDouble("mg"), optInt("stock", -1).takeIf { it >= 0 }
    )

    private fun PouchProduct.toJson() = JSONObject()
        .put("name", name).put("mg", mg).put("stock", openingStock)

    private fun <T> JSONArray.read(item: JSONArray.(Int) -> T): List<T> =
        List(length()) { item(it) }

    private companion object {
        const val TRACKER_KEY = "tracker"
        const val UNREADABLE_PREFIX = "tracker_unreadable_"
    }
}

private fun TobaccoPack.toJson() = JSONObject()
    .put("name", name).put("amount", amount).put("price", price).put("available", available)

private fun JSONObject.readTobaccoPack() =
    TobaccoPack(getString("name"), getDouble("amount"), getDouble("price"), getDouble("available"))

private fun TobaccoSetup.toJson() = JSONObject()
    .put("kind", kind.name).put("product", product.toJson()).put("rollupsPerPouch", rollupsPerPouch)
    .put("papers", papers?.toJson()).put("filters", filters?.toJson())

private fun JSONObject.readTobacco() = TobaccoSetup(
    TobaccoKind.valueOf(getString("kind")), getJSONObject("product").readTobaccoPack(),
    optInt("rollupsPerPouch").takeIf { it > 0 },
    optJSONObject("papers")?.readTobaccoPack(), optJSONObject("filters")?.readTobaccoPack()
)

private fun ReductionPlan.toJson() = JSONObject()
    .put("start", start).put("baseline", startingCap)
    .put("steps", JSONArray(steps.map { JSONObject().put("date", it.date).put("cap", it.cap) }))
    .put("strengths", JSONArray(strengths.map { JSONObject().put("date", it.date).put("mg", it.mg) }))

private fun JSONObject.readReductionPlan(): ReductionPlan {
    val steps = getJSONArray("steps")
    val strengths = optJSONArray("strengths")
    return ReductionPlan(getString("start"), getInt("baseline"), List(steps.length()) { index ->
        val step = steps.getJSONObject(index)
        PlanStep(step.getString("date"), step.getInt("cap"))
    }, List(strengths?.length() ?: 0) { index ->
        val step = requireNotNull(strengths).getJSONObject(index)
        PouchStrengthStep(step.getString("date"), step.getDouble("mg"))
    })
}
