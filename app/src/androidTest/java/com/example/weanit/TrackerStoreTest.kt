package com.example.weanit

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerStoreTest {
    @Test fun preservesActualTimesSuggestionsAndUnknownDays() {
        val fixture = InstrumentationRegistry.getInstrumentation().context
        val context = object : ContextWrapper(fixture) {
            override fun getSharedPreferences(name: String, mode: Int) =
                fixture.getSharedPreferences("test_$name", mode)
        }
        val date = "2026-11-21"
        val profile = Profile("Sam", "Sample", 4.0, 5, 480, 1320, Goal.QUIT, "", 0.25, date)
        val day = Day(date, 4, 120, 1320, 480).plan().log(480).move(0, 620).skip(0).finish()
        val rough = day.copy(date = shiftDate(date, 1), actual = emptyList(), status = DayStatus.ROUGH, rough = 2)
        val unknown = day.copy(date = shiftDate(date, 2), status = DayStatus.UNLOGGED)
        val tracker = Tracker(profile, Appearance.DARK).withDay(day).withDay(rough).withDay(unknown)
        TrackerStore(context).write(tracker)
        assertEquals(tracker, TrackerStore(context).read())
    }

    @Test fun weedSetupStockAndUsesSurviveSaveAndLoad() {
        val fixture = InstrumentationRegistry.getInstrumentation().context
        val context = object : ContextWrapper(fixture) {
            override fun getSharedPreferences(name: String, mode: Int) =
                fixture.getSharedPreferences("test_weed_$name", mode)
        }
        val date = "2026-12-01"
        val setup = WeedSetup(WeedMethod.JOINT_WITH_TOBACCO, WeedTracking.STOCK, stockCheckSkipped = date)
            .recordReading(date, 480, WeedUnit.GRAMS, 1.25)
            .recordPurchase(date, 720, WeedUnit.GRAMS, 3.5, 35.0)
            .recordPurchase(date, 730, WeedUnit.PIECES, 6.0, null)
        val profile = Profile("", "Weed", 0.0, 4, 600, 1500, Goal.CUT_DOWN, "", 2.5, date,
            habit = Habit.WEED, weed = setup)
        val day = Day(date, 4, 60, 1500, 600, weed = WeedDay(emptyList()))
            .log(600, use = WeedUse(WeedMethod.JOINT_WITH_TOBACCO, 0.2))
            .log(1470, use = WeedUse(WeedMethod.FOOD, 1.0))
            .log(900, use = WeedUse(null))
            .copy(craving = 7, trigger = "Winding down")
        val tracker = Tracker(profile).withDay(day)
        TrackerStore(context).write(tracker)
        assertEquals(tracker, TrackerStore(context).read())
        context.getSharedPreferences("wean_it", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun readingPreferencesIncludingTextSizeSurviveSaveAndLoad() {
        val fixture = InstrumentationRegistry.getInstrumentation().context
        val context = object : ContextWrapper(fixture) {
            override fun getSharedPreferences(name: String, mode: Int) =
                fixture.getSharedPreferences("test_reading_$name", mode)
        }
        val tracker = Tracker(reading = ReadingPreferences(dyslexiaMode = true, visualAidMode = true,
            background = ReadingBackground.BLUE, ink = ReadingInk.CHARCOAL, textSize = TextSize.LARGEST,
            dyslexiaFont = DyslexiaFont.LEXEND, letterSpacing = LetterSpacing.WIDER))
        TrackerStore(context).write(tracker)
        assertEquals(tracker, TrackerStore(context).read())
        context.getSharedPreferences("wean_it", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun goalSettingsAndCravingToolUsesSurviveSaveAndLoad() {
        val fixture = InstrumentationRegistry.getInstrumentation().context
        val context = object : ContextWrapper(fixture) {
            override fun getSharedPreferences(name: String, mode: Int) =
                fixture.getSharedPreferences("test_goals_$name", mode)
        }
        val profile = Profile("", "Alcohol", 0.0, 3, 0, 1440, Goal.CUT_DOWN, "", 1.5, "2026-12-01",
            habit = Habit.ALCOHOL, alcoholGoals = AlcoholGoals(2.5, 90, 18 * 60),
            cravingToolUses = mapOf("2026-12-01" to 2, "2026-12-03" to 1))
        val tracker = Tracker(profile, goalsEnabled = false, goalsIntroSeen = true)
        TrackerStore(context).write(tracker)
        assertEquals(tracker, TrackerStore(context).read())
        context.getSharedPreferences("wean_it", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun unreadableSaveIsKeptAndDoesNotCrash() {
        val fixture = InstrumentationRegistry.getInstrumentation().context
        val context = object : ContextWrapper(fixture) {
            override fun getSharedPreferences(name: String, mode: Int) =
                fixture.getSharedPreferences("test_$name", mode)
        }
        val broken = "{\"days\": [ broken"
        val prefs = context.getSharedPreferences("wean_it", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("tracker", broken).commit()
        val store = TrackerStore(context)
        assertEquals(Tracker(), store.read())
        assertTrue(store.lastReadFailed)
        store.read() // A second failed launch must not store a second copy.
        val kept = prefs.all.filterKeys { it.startsWith("tracker_unreadable_") }.values.toList()
        assertEquals(listOf(broken), kept)
        prefs.edit().clear().commit()
    }
}
