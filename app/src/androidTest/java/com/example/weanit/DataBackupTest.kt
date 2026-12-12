package com.example.weanit

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class DataBackupTest {
    private val fixture = InstrumentationRegistry.getInstrumentation().context
    private val context = object : ContextWrapper(fixture) {
        override fun getSharedPreferences(name: String, mode: Int) =
            fixture.getSharedPreferences("backup_test_$name", mode)
    }

    private fun store(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun clearAll() = DataBackup.STORES.forEach { store(it).edit().clear().commit() }
    private fun snapshot() = DataBackup.STORES.associateWith { store(it).all.toMap() }

    @Before fun setUp() = clearAll()
    @After fun tearDown() = clearAll()

    @Test fun backupRestoresEveryValueWithItsType() {
        val date = "2026-11-21"
        val profile = Profile("Sam", "Sample", 4.0, 5, 480, 1320, Goal.QUIT, "", 0.25, date)
        val tracker = Tracker(profile).withDay(Day(date, 4, 120, 1320, 480).plan().log(480).finish())
        TrackerStore(context).write(tracker)
        store("craving_games").edit()
            .putInt("firefly_best", 42)
            .putLong("firefly_millis", 3_700_000L)
            .putLong("firefly_daily_POUCHES_$date", 3_700_000L)
            .putBoolean("game_hour_earned", true)
            .putFloat("test_volume", 0.68f)
            .putStringSet("test_set", setOf("a", "b"))
            .putString("firefly_check_in_1", "{\"timestamp\":1,\"habit\":\"Pouches\",\"rating\":4,\"playedMillis\":5,\"bestScore\":42}")
            .commit()
        store("habit_updates").edit().putBoolean("pouch-strength-steps", true).commit()
        val before = snapshot()

        val text = DataBackup.create(context)
        clearAll()
        store("craving_games").edit().putInt("left_over", 1).commit()
        DataBackup.restore(context, DataBackup.parse(context, text))

        assertEquals(before, snapshot())
        assertEquals(tracker, TrackerStore(context).read())
    }

    @Test fun rejectsFilesThatAreNotUsableBackups() {
        val newer = DataBackup.create(context).replace("\"format\":1", "\"format\":99")
        val damagedTracker =
            "{\"type\":\"wean-it-backup\",\"format\":1,\"stores\":{\"wean_it\":" +
                "[{\"key\":\"tracker\",\"type\":\"string\",\"value\":\"{ broken\"}]}}"
        listOf("hello", "{}", newer, damagedTracker).forEach { text ->
            try {
                DataBackup.parse(context, text)
                fail("Accepted: $text")
            } catch (expected: BackupProblem) {
                assertTrue(expected.message.orEmpty().isNotEmpty())
            }
        }
    }
}
