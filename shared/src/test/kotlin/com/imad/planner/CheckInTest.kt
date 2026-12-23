package com.imad.planner

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ticking several tasks together, and what the app says about a period. */
class CheckInTest {
    private val store = MemoryStore()
    private val repo = Repository(store, SyncTest.NoPlatform)
    private val today = Clock.today().toString()
    private fun task(id: String, period: String = "dhuhr", state: String = "planned") =
        Task(id = id, title = id, minutes = 30, day = today, period = period, state = state)

    @Test fun marksOnlyOpenOnesAndUndoesThemTogether() = runBlocking {
        listOf(task("a"), task("b"), task("c"), task("d", state = "skipped")).forEach { store.put(it) }
        assertEquals(2, repo.finishMany(listOf("a", "b", "b", "d", "gone")))
        assertEquals(listOf(true, true, false), listOf("a", "b", "c").map { store.task(it)!!.done })
        assertEquals("skipped", store.task("d")!!.state)
        // The same tap again (an old notification) counts nothing.
        assertEquals(0, repo.finishMany(listOf("a", "b")))
        assertEquals("إنهاء مهمتين", repo.undo())
        assertTrue(listOf("a", "b", "c").all { store.task(it)!!.open })
    }

    @Test fun aTaskWithANumberCountsWhatWasLeftOnce() = runBlocking {
        val t = task("a"); store.put(t)
        val key = Targets.dayKey(Clock.today())
        store.put(Meta("targets", Targets.encode(Targets.put(emptyMap(), key, seriesOf(t), Target(goal = 5, done = 2)))))
        repo.finishMany(listOf("a")); repo.finishMany(listOf("a"))
        assertEquals(5, Targets.parse(store.meta("targets"))[key]!![seriesOf(t)]!!.done)
    }

    @Test fun neverSaysFinishedWhenNothingWas() {
        assertFalse(DayTalk.period("العشاء", emptyList()).finished)
        assertEquals("ما في مهام بفترة العشاء", DayTalk.period("العشاء", emptyList()).title)
        assertFalse(DayTalk.period("العشاء", listOf(task("a"))).finished)
        assertEquals("خلّصت 1 من 2 بفترة الظهر", DayTalk.period("الظهر", listOf(task("a", state = "done"), task("b"))).title)
        assertTrue(DayTalk.period("الظهر", listOf(task("a", state = "done"))).finished)
    }

    @Test fun waitingAreTheOpenOnesOfEarlierPeriods() {
        val periods = listOf("fajr", "dhuhr", "isha").mapIndexed { i, k -> Period(k, k, i * 100, i * 100 + 100) }
        val list = listOf(task("a", "fajr"), task("b", "dhuhr", "done"), task("c", "isha"), task("d", ""))
        assertEquals(listOf("a"), DayTalk.waiting(list, periods, "isha").map { it.id })
        assertTrue(DayTalk.waiting(list, periods, "night").isEmpty())
    }
}
