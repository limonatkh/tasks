package com.imad.planner

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Two devices (phone and computer) syncing through a fake cloud. */
class SyncTest {
    private class FakeCloud : Cloud {
        val rows = LinkedHashMap<String, CloudRow>()
        override suspend fun push(rows: List<CloudRow>) { rows.forEach { this.rows["${it.table}|${it.id}"] = it } }
        override suspend fun pull(since: Long) = rows.values.filter { it.at >= since }
    }

    private class Prefs : SyncPrefs {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun set(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value }
        override fun all(prefix: String) = m.filterKeys { it.startsWith(prefix) }
    }

    private class Device(cloud: Cloud, name: String) {
        val inner = MemoryStore()
        val prefs = Prefs()
        val pending = Pending(prefs)
        val store = TrackingStore(inner, pending)
        var inLock = false
        val sync = SyncEngine(inner, pending, prefs, cloud, name) { b -> inLock = true; try { b() } finally { inLock = false } }
        val repo = Repository(store, NoPlatform)
    }

    /** No phone parts: only what planning a day needs. */
    internal object NoPlatform : Platform {
        override val filesDir: java.io.File = java.nio.file.Files.createTempDirectory("sync-test").toFile()
        override fun asset(name: String) = ""
        override suspend fun <T> transaction(block: suspend () -> T): T = block()
        override fun pomoAlarm(end: Long) {}
        override fun rescheduleAlarms(tasks: List<Task>, settings: Settings) {}
        override fun updateWidget(todays: List<Task>, settings: Settings) {}
        override fun quranReport(day: String): Pair<QuranState, QuranReport?> = QuranState.NOT_INSTALLED to null
        override fun quranWards(): Pair<QuranState, List<Ward>> = QuranState.NOT_INSTALLED to emptyList()
        override fun quranSessions(day: String): Pair<QuranState, List<QuranSession>> = QuranState.NOT_INSTALLED to emptyList()
        override suspend fun igFetchAll(users: List<String>): Map<String, IgAnswer> = emptyMap()
    }

    private val today = Clock.today().toString()
    private val daily = Rule(id = "r", title = "قراءة", minutes = 30, everyHours = 24, weekdays = 0, anchorDay = today, category = "reading")
    private suspend fun shareRule() { phone.store.put(daily); phone.sync.syncOnce(); pc.sync.syncOnce() }

    private val cloud = FakeCloud()
    private val phone = Device(cloud, "phone")
    private val pc = Device(cloud, "pc")
    private fun task(id: String, title: String) = Task(id = id, title = title, minutes = 30, day = "2026-11-26")

    @Test fun newTaskReachesTheOtherDevice() = runBlocking {
        phone.store.put(task("a", "قراءة"))
        assertEquals(SyncResult(1, 0), phone.sync.syncOnce())
        assertEquals(SyncResult(0, 1), pc.sync.syncOnce())
        assertEquals("قراءة", pc.inner.task("a")?.title)
        // Nothing is sent back: it came from the cloud.
        assertEquals(0, pc.pending.size)
    }

    @Test fun everyFieldSurvives() = runBlocking {
        val t = task("b", "تمرين").copy(planned = 123, started = 456, ruleId = "r1", period = "asr", details = "سطر", notBefore = 9, parallelTo = "x", overflow = true)
        phone.store.put(t)
        phone.sync.syncOnce(); pc.sync.syncOnce()
        assertEquals(t, pc.inner.task("b"))
    }

    @Test fun laterChangeWins() = runBlocking {
        phone.store.put(task("c", "أول")); phone.sync.syncOnce(); pc.sync.syncOnce()
        val base = System.currentTimeMillis() + 60_000
        phone.pending.mark(Rows.TASKS, "c", base + 1_000); phone.inner.put(task("c", "من الجوال"))
        pc.pending.mark(Rows.TASKS, "c", base + 2_000); pc.inner.put(task("c", "من الكمبيوتر"))
        phone.sync.syncOnce(); pc.sync.syncOnce(); phone.sync.syncOnce()
        assertEquals("من الكمبيوتر", phone.inner.task("c")?.title)
        assertEquals("من الكمبيوتر", pc.inner.task("c")?.title)
    }

    @Test fun deletionReachesTheOtherDevice() = runBlocking {
        phone.store.put(task("d", "مؤقتة")); phone.sync.syncOnce(); pc.sync.syncOnce()
        pc.store.delete("d"); pc.sync.syncOnce(); phone.sync.syncOnce()
        assertNull(phone.inner.task("d"))
    }

    @Test fun deviceOnlySettingsStayHome() = runBlocking {
        phone.store.put(Meta("undo", "{}")); phone.store.put(Meta("xp", "0"))
        phone.sync.syncOnce(); pc.sync.syncOnce()
        assertNull(pc.inner.meta("undo"))
        assertEquals("0", pc.inner.meta("xp"))
    }

    @Test fun firstSignInSendsEverything() = runBlocking {
        phone.inner.put(task("e", "قديمة")); phone.inner.put(Goal("g", "هدف", "other", 1.0, 10.0, "صفحة", false))
        phone.pending.markAll(phone.inner)
        phone.sync.syncOnce(); pc.sync.syncOnce()
        assertEquals("قديمة", pc.inner.task("e")?.title)
        assertEquals("هدف", pc.inner.goal("g")?.name)
    }

    /** 2026-12-22: opening the computer doubled the day, because each device made the same sessions under its own names. */
    @Test fun theDayMadeOnBothDevicesIsNotDoubled() = runBlocking {
        shareRule()
        phone.repo.refreshDay(); pc.repo.refreshDay()
        assertEquals(1, phone.inner.tasksOn(today).size)
        phone.sync.syncOnce(); pc.sync.syncOnce(); phone.sync.syncOnce()
        assertEquals(1, phone.inner.tasksOn(today).size)
        assertEquals(phone.inner.tasksOn(today), pc.inner.tasksOn(today))
    }

    /** Copies already made by an older version are left out once the rows meet. */
    @Test fun oldCopiesOfASessionStayOnce() = runBlocking {
        shareRule()
        phone.store.put(task("old-a", "قراءة").copy(day = today, ruleId = "r", created = 1))
        pc.store.put(task("old-b", "قراءة").copy(day = today, ruleId = "r", created = 2))
        phone.sync.syncOnce(); pc.sync.syncOnce(); pc.repo.afterSync(); phone.sync.syncOnce(); phone.repo.afterSync()
        for (d in listOf(phone, pc)) assertEquals(listOf("old-a"), d.inner.tasksOn(today).filter { it.open }.map { it.id })
    }

    /** A computer opened after days closes and arranges its old copy; what was done on the phone must stay done. */
    @Test fun anOldCopyNeverUndoesADoneTask() = runBlocking {
        shareRule()
        val old = task("t", "قراءة").copy(day = Clock.today().minusDays(2).toString(), ruleId = "r")
        phone.store.put(old); phone.sync.syncOnce(); pc.sync.syncOnce()
        phone.store.put(old.copy(state = "done", finishedAt = 5)); phone.sync.syncOnce()
        pc.repo.refreshDay()
        assertEquals("skipped", pc.inner.task("t")?.state)
        pc.sync.syncOnce(); phone.sync.syncOnce()
        assertEquals("done", pc.inner.task("t")?.state)
        assertEquals("done", phone.inner.task("t")?.state)
    }

    /** The same the other way: done on the phone without internet, while the computer only arranged the day. */
    @Test fun doneWithoutInternetBeatsArranging() = runBlocking {
        phone.store.put(task("t", "قراءة")); phone.sync.syncOnce(); pc.sync.syncOnce()
        phone.store.put(task("t", "قراءة").copy(state = "done"))
        Thread.sleep(5)
        pc.store.auto = true; pc.store.put(task("t", "قراءة").copy(planned = 77)); pc.store.auto = false
        pc.sync.syncOnce(); phone.sync.syncOnce(); pc.sync.syncOnce()
        assertEquals("done", phone.inner.task("t")?.state)
        assertEquals("done", pc.inner.task("t")?.state)
    }

    /** A change made long ago without internet still reaches a device that synced meanwhile. */
    @Test fun aLateChangeIsNotMissed() = runBlocking {
        val hour = 3_600_000L
        phone.inner.put(task("late", "قديمة")); phone.pending.mark(Rows.TASKS, "late", System.currentTimeMillis() - 5 * hour)
        pc.store.put(task("x", "من الكمبيوتر")); pc.sync.syncOnce(); pc.sync.syncOnce()
        phone.sync.syncOnce(); pc.sync.syncOnce()
        assertEquals("قديمة", pc.inner.task("late")?.title)
    }

    /** The network never runs inside the lock that the buttons wait for, and a failed send is kept for later. */
    @Test fun aDeadConnectionHoldsNothing() = runBlocking {
        lateinit var d: Device
        var fail = true
        val net = object : Cloud {
            override suspend fun push(rows: List<CloudRow>) { check(!d.inLock) { "push inside the lock" }; if (fail) error("no internet"); cloud.push(rows) }
            override suspend fun pull(since: Long): List<CloudRow> { check(!d.inLock) { "pull inside the lock" }; return cloud.pull(since) }
        }
        d = Device(net, "phone2")
        d.store.put(task("n", "بدون نت"))
        assertEquals("no internet", runCatching { d.sync.syncOnce() }.exceptionOrNull()?.message)
        assertEquals(1, d.pending.size)
        fail = false
        assertEquals(SyncResult(1, 0), d.sync.syncOnce())
        assertEquals(0, d.pending.size)
    }

    @Test fun aSessionMovedToTomorrowIsNotTakenBack() = runBlocking {
        phone.store.put(daily); phone.repo.refreshDay()
        val t = phone.inner.tasksOn(today).single()
        val tomorrow = Clock.today().plusDays(1).toString()
        phone.store.put(t.copy(day = tomorrow, period = ""))
        phone.repo.refreshDay()
        assertEquals(tomorrow, phone.inner.task(t.id)?.day)
    }

    @Test fun aWriteThatChangesNothingIsNotSent() = runBlocking {
        phone.store.put(task("s", "نفسها")); phone.sync.syncOnce()
        phone.store.put(task("s", "نفسها").copy(created = phone.inner.task("s")!!.created))
        assertEquals(0, phone.pending.size)
    }
}
