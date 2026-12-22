package com.imad.planner

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sync between the phone and the computer, through one cloud folder per person (Firebase Firestore:
 * users/<owner>/rows). Each saved row is one cloud document with the time it last changed. Rules:
 * - Every change on a device is noted at once (see [TrackingStore]) and sent on the next sync.
 * - The other device's changes are taken first, then ours are sent, so an old copy never covers a newer one.
 * - Same row changed on both devices: the later change by the person wins. What the app does by itself (arranging
 *   the day, closing old days) never wins over the other device.
 * - A deletion is sent as an empty row, so the other device deletes it too.
 * - Settings that belong to one device ([Rows.localMeta]) are never sent.
 */

/**
 * One row as it travels: [data] null means deleted. [at]: when it was sent (epoch ms, always later than everything
 * the sender had seen, so the other device never skips it). [changed]: when the person changed it, 0 when the app
 * did it by itself; rows from older versions have only [at].
 */
data class CloudRow(val table: String, val id: String, val data: String?, val at: Long, val device: String, val changed: Long = at)

/** The cloud side: phone = Firestore SDK, computer = Firestore REST. */
interface Cloud {
    suspend fun push(rows: List<CloudRow>)
    /** Rows that changed at or after [since] (epoch ms). */
    suspend fun pull(since: Long): List<CloudRow>
}

/** Small device-only memory for the sync (phone: SharedPreferences, computer: a file). */
interface SyncPrefs {
    fun get(key: String): String?
    fun set(key: String, value: String?)
    /** Every key starting with [prefix], with its value. */
    fun all(prefix: String): Map<String, String>
}

/**
 * Changes waiting to be sent: "table|id" → "time:number", one entry each in [SyncPrefs] (so an app restart loses
 * none, and noting one change stays cheap with thousands waiting). The time is when the person changed the row, 0 when
 * the app did; the number only makes every note different. Nothing is noted while [active] is false (sync not set up
 * yet); the first sign-in marks everything at once ([markAll]).
 */
class Pending(private val prefs: SyncPrefs, private val active: () -> Boolean = { true }) {
    /** One sync at a time on a device (the loop and the "sync now" button). */
    internal val syncLock = Mutex()

    fun mark(table: String, id: String, at: Long = System.currentTimeMillis()) {
        if (!active()) return
        if (table == Rows.META && Rows.localMeta(id)) return
        prefs.set("p:$table|$id", "$at:${System.nanoTime()}")
    }

    /** A change the app made by itself. A change by the person that is still waiting keeps its time. */
    fun markAuto(table: String, id: String) = mark(table, id, prefs.get("p:$table|$id")?.let(::changedAt) ?: 0L)

    fun snapshot(): Map<String, String> = prefs.all("p:").mapKeys { it.key.removePrefix("p:") }

    /** Forget what was sent, unless it changed again meanwhile. */
    fun sent(done: Map<String, String>) = done.forEach { (k, note) -> if (prefs.get("p:$k") == note) prefs.set("p:$k", null) }

    fun drop(key: String) = prefs.set("p:$key", null)

    fun clear() = prefs.all("p:").keys.forEach { prefs.set(it, null) }
    val size get() = prefs.all("p:").size

    companion object {
        /** When the person changed it (0 = the app did). Notes of older versions are the time alone. */
        fun changedAt(note: String): Long = note.substringBefore(':').toLongOrNull() ?: 0L
    }
}

/**
 * The [Store] the app uses: every write goes to [inner] and is noted in [pending]. A write that changes nothing is
 * skipped. Rows that arrive from the other device are written to [inner] directly (by [SyncEngine]), so they are not
 * sent back.
 */
class TrackingStore(val inner: Store, private val pending: Pending) : Store by inner {
    /** True while the app changes things by itself (set by [Repository], inside its lock). */
    @Volatile var auto = false

    private fun mark(table: String, id: String) = if (auto) pending.markAuto(table, id) else pending.mark(table, id)

    override suspend fun put(e: Event) { inner.put(e); mark(Rows.EVENTS, e.id) }
    override suspend fun put(t: Task) { if (inner.task(t.id) != t) { inner.put(t); mark(Rows.TASKS, t.id) } }
    override suspend fun putAll(t: List<Task>) {
        val changed = t.filter { inner.task(it.id) != it }
        if (changed.isEmpty()) return
        inner.putAll(changed); changed.forEach { mark(Rows.TASKS, it.id) }
    }
    override suspend fun put(g: Goal) { if (inner.goal(g.id) != g) { inner.put(g); mark(Rows.GOALS, g.id) } }
    override suspend fun put(p: Project) { inner.put(p); mark(Rows.PROJECTS, p.id) }
    override suspend fun put(r: Rule) { if (inner.rule(r.id) != r) { inner.put(r); mark(Rows.RULES, r.id) } }
    override suspend fun put(l: GoalLog) { inner.put(l); mark(Rows.LOGS, l.id) }
    override suspend fun put(m: Meta) { if (inner.meta(m.key) != m.value) { inner.put(m); mark(Rows.META, m.key) } }

    override suspend fun delete(id: String) { inner.delete(id); mark(Rows.TASKS, id) }
    override suspend fun deleteRule(id: String) { inner.deleteRule(id); mark(Rows.RULES, id) }
    override suspend fun deleteGoal(id: String) { inner.deleteGoal(id); mark(Rows.GOALS, id) }
    override suspend fun deleteMeta(key: String) { inner.deleteMeta(key); mark(Rows.META, key) }

    override suspend fun clearTasks() { val ids = inner.allTasks().map { it.id }; inner.clearTasks(); ids.forEach { mark(Rows.TASKS, it) } }
    override suspend fun clearGoals() { val ids = inner.allGoals().map { it.id }; inner.clearGoals(); ids.forEach { mark(Rows.GOALS, it) } }
    override suspend fun clearRules() { val ids = inner.allRules().map { it.id }; inner.clearRules(); ids.forEach { mark(Rows.RULES, it) } }
    override suspend fun clearProjects() { val ids = inner.allProjects().map { it.id }; inner.clearProjects(); ids.forEach { mark(Rows.PROJECTS, it) } }
    override suspend fun clearLogs() { val ids = inner.allLogs().map { it.id }; inner.clearLogs(); ids.forEach { mark(Rows.LOGS, it) } }
    override suspend fun clearEvents() { val ids = inner.allEvents().map { it.id }; inner.clearEvents(); ids.forEach { mark(Rows.EVENTS, it) } }

}

/** Marks every row that exists now as changed, so the first sync sends everything (first sign-in on the phone). */
suspend fun Pending.markAll(store: Store) {
    val now = System.currentTimeMillis()
    store.allTasks().forEach { mark(Rows.TASKS, it.id, now) }
    store.allRules().forEach { mark(Rows.RULES, it.id, now) }
    store.allGoals().forEach { mark(Rows.GOALS, it.id, now) }
    store.allLogs().forEach { mark(Rows.LOGS, it.id, now) }
    store.allProjects().forEach { mark(Rows.PROJECTS, it.id, now) }
    store.allMeta().forEach { mark(Rows.META, it.key, now) }
    store.allEvents().forEach { mark(Rows.EVENTS, it.id, now) }
}

/** What one sync did, said in numbers. */
data class SyncResult(val sent: Int, val received: Int)

/**
 * Takes the other device's changes, then sends ours. Reading and writing rows runs inside the Repository's lock
 * ([exclusive]) so it never interleaves with a change being made on screen; the network runs outside it, so a weak or
 * missing connection never holds up a button.
 */
class SyncEngine(
    private val inner: Store,
    private val pending: Pending,
    private val prefs: SyncPrefs,
    private val cloud: Cloud,
    val device: String,
    private val exclusive: suspend (suspend () -> Unit) -> Unit = { it() },
) {
    /** Rows are read again a little before the last pull, in case the two devices' clocks differ a bit. */
    private val overlapMs = 10 * 60_000L

    suspend fun syncOnce(): SyncResult = pending.syncLock.withLock {
        val since = prefs.get("since")?.toLongOrNull() ?: 0L
        val pulled = cloud.pull((since - overlapMs).coerceAtLeast(0))
        var received = 0
        var todo = emptyMap<String, String>()
        var rows = emptyList<CloudRow>()
        exclusive {
            var newest = since
            for (r in pulled.sortedBy { it.at }) {
                newest = maxOf(newest, r.at)
                if (r.device == device) continue
                if (r.table == Rows.META && Rows.localMeta(r.id)) continue
                val key = "${r.table}|${r.id}"
                val mine = prefs.get("p:$key")?.let(Pending::changedAt)
                // Changed here too: ours stays (and is sent) when the person changed it later than there. When neither
                // was the person, the other device's row is taken, unless it was already seen before our change.
                if (mine != null && (mine > r.changed || (mine == r.changed && r.at <= since))) continue
                if (Rows.read(inner, r.table, r.id) != r.data) {
                    Rows.write(inner, r.table, r.id, r.data)
                    received++
                }
                if (mine != null) pending.drop(key)
            }
            prefs.set("since", newest.toString())
            todo = pending.snapshot()
            val at = maxOf(System.currentTimeMillis(), newest + 1)
            rows = todo.map { (key, note) ->
                val table = key.substringBefore('|'); val id = key.substringAfter('|')
                CloudRow(table, id, Rows.read(inner, table, id), at, device, Pending.changedAt(note))
            }
        }
        rows.chunked(400).forEach { cloud.push(it) }
        pending.sent(todo)
        SyncResult(rows.size, received)
    }
}
