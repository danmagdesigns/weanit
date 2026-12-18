package com.example.weanit

import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.weanit.ui.theme.WeanItTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PouchFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun onboardingAndLateFirstPouchMoveSkipFinishAndReopen() {
        val date = "2026-11-21"
        val clock = 17 * 60
        var saved = Tracker()
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    var tracker by remember { mutableStateOf(saved) }
                    fun update(value: Tracker) {
                        tracker = value
                        saved = value
                    }
                    WeanItTheme(false, AccentTheme.DEFAULT) {
                        if (tracker.profile == null) Onboarding { update(tracker.copy(profile = it)) }
                        else Today(tracker, date, { update(tracker.withDay(it)) }, {}, now = { clock })
                    }
                }
            }
            press("Nicotine Pouches / Snus")
            press("Continue")
            enter("Product name", "Sample pouches")
            enter("Strength per pouch (mg)", "4")
            enter("Typical pouches per day", "5")
            press("Continue")
            find("What’s your goal?")
            press("Continue")
            find("Country and currency")
            press("Continue")
            find("Spending")
            enter("Tin price", "5")
            enter("Pouches per tin", "20")
            press("Continue")
            find("Your habit summary")
            press("Finish setup")
            press("Start the Day")
            press("Yes, enter the actual time")
            press("Hour 17")
            press("15")
            press("Minute presets")
            press("00")
            press("Log first pouch")
            find("Taken, 1 of 4")
            instrumentation.runOnMainSync {
                val day = saved.days.getValue(date)
                assertEquals(listOf(900), day.actual)
                assertEquals(listOf(1080, 1260, 1440), day.slots.map { it.minute })
                assertEquals(0.25, saved.profile!!.costPerPouch, 0.0001)
            }

            press("Edit slot")

            enter("Minutes", "38")
            press("Save time")
            find("2. 18:38. Suggested, locked")
            instrumentation.runOnMainSync {
                val day = saved.days.getValue(date)
                assertEquals(listOf(900), day.actual)
                assertEquals(listOf(1118, 1298, 1478), day.slots.map { it.minute })
            }

            press("Skip")
            find("2. 18:38. Skipped")
            instrumentation.runOnMainSync {
                assertEquals(1, saved.days.getValue(date).count)
                assertEquals(SlotType.SKIPPED, saved.days.getValue(date).slots.first().type)
            }

            press("Finish Day")
            find("Save 1 logged today. Remaining suggestions won’t count as use.")
            press("Finish Day")
            find("Day finished")
            press("Reopen Day")
            find("2. 18:38. Skipped")
            instrumentation.runOnMainSync {
                assertEquals(DayStatus.OPEN, saved.days.getValue(date).status)
                assertEquals(listOf(900), saved.days.getValue(date).actual)
            }
        }
    }

    @Test fun tobaccoUseAfterMidnightCountsForTheNightBefore() {
        val date = "2026-11-22"
        val yesterday = shiftDate(date, -1)
        val clock = 30 // 00:30
        val profile = Profile("", "Cigarettes", 0.0, 10, 480, 25 * 60, Goal.CUT_DOWN, "", 0.0, yesterday,
            habit = Habit.CIGARETTES)
        var saved = Tracker(profile).withDay(Day(yesterday, 9, 90, 25 * 60, 480, actual = listOf(20 * 60)))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    var tracker by remember { mutableStateOf(saved) }
                    WeanItTheme(false, AccentTheme.DEFAULT) {
                        Today(tracker, date, { day ->
                            tracker = tracker.withDay(day)
                            saved = tracker
                        }, {}, now = { clock })
                    }
                }
            }
            find(dateLabel(yesterday))
            press("Log use")
            press("Now")
            find("Cigarettes, 2 of 9")
            instrumentation.runOnMainSync {
                assertEquals(listOf(20 * 60, 24 * 60 + 30), saved.days.getValue(yesterday).actual)
                assertEquals(null, saved.days[date])
            }
        }
    }

    @Test fun weedLogRecordsMethodAndAmountAndRemembersThem() {
        val date = "2026-11-22"
        val setup = WeedSetup(WeedMethod.JOINT, WeedTracking.STOCK).recordReading(date, 0, WeedUnit.GRAMS, 3.5)
        val profile = Profile("", "Weed", 0.0, 4, 480, 23 * 60, Goal.CUT_DOWN, "", 2.5, date,
            habit = Habit.WEED, weed = setup)
        var saved = Tracker(profile).withDay(Day(date, 4, 60, 23 * 60, 480, weed = WeedDay(emptyList())))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    var tracker by remember { mutableStateOf(saved) }
                    WeanItTheme(false, AccentTheme.DEFAULT) {
                        Today(tracker, date, { day ->
                            tracker = tracker.withDay(day)
                            saved = tracker
                        }, {}, now = { 12 * 60 }, saveWeed = { updated ->
                            tracker = tracker.copy(profile = tracker.profile?.copy(weed = updated))
                            saved = tracker
                        })
                    }
                }
            }
            assertTrue("Stock and money should be a heading", find("Stock and money").isHeading)
            press("Log use")
            press("Joint with tobacco")
            enter("Amount (g)", "0.3")
            press("Now")
            find("Sessions, 1 of 4")
            instrumentation.runOnMainSync {
                assertEquals(listOf(WeedUse(WeedMethod.JOINT_WITH_TOBACCO, 0.3)), saved.days.getValue(date).weed?.uses)
            }
            press("Log use")
            find("Same as last time · Joint with tobacco · 0.3 g. Change anything below if this time was different.")
            press("Now")
            find("Sessions, 2 of 4")
            instrumentation.runOnMainSync {
                assertEquals(2, saved.days.getValue(date).weed?.uses?.count { it == WeedUse(WeedMethod.JOINT_WITH_TOBACCO, 0.3) })
            }
        }
    }

    @Test fun openDayStaysOpenPastBedtimeUntilFinished() {
        val date = "2026-11-22"
        val yesterday = shiftDate(date, -1)
        val clock = 100 // 01:40, after a 22:30 bedtime
        val profile = Profile("", "Sample", 6.0, 8, 480, 22 * 60 + 30, Goal.CUT_DOWN, "", 0.3, yesterday)
        val pouch = PouchProduct("Sample", 6.0)
        var saved = Tracker(profile).withDay(Day(yesterday, 8, 90, 22 * 60 + 30, 480, actual = listOf(20 * 60),
            pouches = PouchCheckIn(listOf(pouch), listOf(pouch))))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    var tracker by remember { mutableStateOf(saved) }
                    WeanItTheme(false, AccentTheme.DEFAULT) {
                        Today(tracker, date, { day ->
                            tracker = tracker.withDay(day)
                            saved = tracker
                        }, {}, now = { clock })
                    }
                }
            }
            find("Still on ${dateLabel(yesterday)}")
            press("+ Add extra pouch")
            press("Now")
            instrumentation.runOnMainSync {
                assertEquals(listOf(20 * 60, 24 * 60 + 100), saved.days.getValue(yesterday).actual)
                assertEquals(null, saved.days[date])
            }
            press("Finish ${dateLabel(yesterday)} and start today")
            press("Finish and start today")
            find("Start the Day")
            instrumentation.runOnMainSync {
                assertEquals(DayStatus.FINISHED, saved.days.getValue(yesterday).status)
                assertEquals(null, saved.days[date])
            }
        }
    }

    @Test fun alcoholAndVapingKeepYesterdayOpenUntilFinished() {
        val date = "2026-11-22"
        val yesterday = shiftDate(date, -1)
        for (habit in listOf(Habit.ALCOHOL, Habit.VAPING)) {
            val profile = Profile("", habit.label, 0.0, 4, 0, 1440, Goal.CUT_DOWN, "", 0.0, yesterday, habit = habit)
            val open = if (habit == Habit.ALCOHOL) Day(yesterday, 0, 0, 1440, 0, drinks = listOf(DrinkLog("Pint", 1260, 2.3)))
                else Day(yesterday, 4, 0, 1440, 0, vaping = VapeDay(planned = false))
            var saved = Tracker(profile).withDay(open)
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        var tracker by remember { mutableStateOf(saved) }
                        val save: (Day) -> Unit = { day -> tracker = tracker.withDay(day); saved = tracker }
                        WeanItTheme(false, AccentTheme.DEFAULT) {
                            if (habit == Habit.ALCOHOL) AlcoholToday(tracker, date, save, craving = {})
                            else VapeToday(tracker, date, save, craving = {}) {}
                        }
                    }
                }
                find("Still on ${dateLabel(yesterday)}")
                press("Finish ${dateLabel(yesterday)} and start today")
                press("Finish and start today")
                find("Start the Day")
                instrumentation.runOnMainSync {
                    assertEquals(DayStatus.FINISHED, saved.days.getValue(yesterday).status)
                    assertEquals(null, saved.days[date])
                }
            }
        }
    }

    @Test fun missedDayIsSavedOnlyAfterAClearConfirmation() {
        val date = "2026-11-22"
        val missed = shiftDate(date, -2)
        val label = dateLabel(missed)
        val profile = Profile("", "Sample", 6.0, 8, 480, 22 * 60 + 30, Goal.CUT_DOWN, "", 0.3, missed)
        var saved = Tracker(profile).withDay(Day(shiftDate(date, -1), 8, 90, 22 * 60 + 30, 480, status = DayStatus.FINISHED))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    var tracker by remember { mutableStateOf(saved) }
                    WeanItTheme(false, AccentTheme.DEFAULT) {
                        Today(tracker, date, { day ->
                            tracker = tracker.withDay(day)
                            saved = tracker
                        }, {}, now = { 12 * 60 })
                    }
                }
            }
            press("Fill in a missed day ($label)")
            press("I know roughly how much")
            enter("Rough total for the day (pouches)", "4")
            press("Save $label")
            find("This saves $label with a rough total of 4 pouches.")
            instrumentation.runOnMainSync { assertEquals(null, saved.days[missed]) }
            press("Yes, save $label")
            instrumentation.runOnMainSync {
                assertEquals(DayStatus.ROUGH, saved.days.getValue(missed).status)
                assertEquals(4, saved.days.getValue(missed).count)
            }
        }
    }

    private fun press(label: String) {
        assertTrue("Could not press $label", find(label) { isClickable }.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun enter(label: String, value: String) {
        val field = find(label) { isEditable }
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        assertTrue("Could not edit $label", field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
    }

    private fun find(label: String, accepts: AccessibilityNodeInfo.() -> Boolean = { true }): AccessibilityNodeInfo {
        val automation = instrumentation.uiAutomation
        val deadline = SystemClock.uptimeMillis() + 5000L
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        while (SystemClock.uptimeMillis() < deadline) {
            val root = automation.rootInActiveWindow
            if (root != null) {
                val nodes = descendants(root).filter { it.isVisibleToUser }.toList()
                nodes.firstOrNull { it.accepts() && it.matches(label) }?.let { return it }
                val scroll = nodes.firstOrNull { node -> node.actionList.any { it.id == direction } }
                if (scroll == null || !scroll.performAction(direction)) {
                    direction = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
            }
            SystemClock.sleep(150)
        }
        throw AssertionError("Could not find $label. Visible tree: " +
            automation.rootInActiveWindow?.let { root -> descendants(root).mapNotNull { it.text }.toList() })
    }

    private fun AccessibilityNodeInfo.matches(label: String): Boolean =
        text?.toString() == label || contentDescription?.toString() == label ||
            hintText?.toString() == label ||
            ((isEditable || isClickable) && (0 until childCount).any { getChild(it)?.text?.toString() == label })

    private fun descendants(node: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(node)
        for (i in 0 until node.childCount) node.getChild(i)?.let { yieldAll(descendants(it)) }
    }
}
