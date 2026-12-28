package com.imad.planner

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * The link with the Desktop Board (C:\projects\DesktopBoard), through a folder on this laptop only, no internet:
 * `%USERPROFILE%\.desktop-board\planner-link`.
 * - `today.json` (written here): today's and tomorrow's tasks, for the board's «مهام اليوم» box.
 * - `inbox\*.json` (written by the board): {id, day: "tomorrow" | "today" | "yyyy-MM-dd", titles: [..]}.
 *   Each title becomes a task here; the file is deleted once imported. The phone gets them by the usual sync.
 * - A line of one of the board's own lists comes as {id: "<line>.<day>", day, titles: [one], line}; at most one open task per
 *   line, so a line sent again moves its task instead of adding one. Later changes come as {ops: [{line, done|remove|title}]}.
 *   `v` in today.json tells the board that this version understands them.
 * Task ids are "board:<file id>:<n>", so a file read twice never adds a task twice.
 */
object BoardLink {
    val dir: File = File(System.getProperty("user.home"), ".desktop-board${File.separator}planner-link")
    private val inbox = File(dir, "inbox")
    private var lastExport = ""

    /** Tasks waiting from the board → planner tasks. Returns how many were added. */
    suspend fun importInbox(repo: Repository): Int {
        val files = inbox.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.sortedBy { it.name } ?: return 0
        var added = 0
        for (f in files) {
            val o = runCatching { JSONObject(f.readText(Charsets.UTF_8)) }.getOrNull()
            if (o == null) { f.renameTo(File(f.parentFile, f.name + ".bad")); continue }
            val today = Clock.today()
            val day = when (val d = o.optString("day", "tomorrow")) {
                "today" -> today
                "tomorrow" -> today.plusDays(1)
                else -> runCatching { LocalDate.parse(d) }.getOrNull() ?: today.plusDays(1)
            }
            val fileId = o.optString("id").ifBlank { f.nameWithoutExtension }
            val titles = o.optJSONArray("titles") ?: JSONArray()
            o.optJSONArray("ops")?.let { ops -> for (i in 0 until ops.length()) ops.optJSONObject(i)?.let { runCatching { change(repo, it) } } }
            val line = o.optString("line")
            if (line.isNotBlank()) {
                val same = ofLine(repo, line).firstOrNull { it.open }
                if (same != null) {
                    if (same.day < day.toString() && !same.running) repo.moveToDay(same.id, day)
                    f.delete(); continue
                }
            }
            for (i in 0 until titles.length()) {
                val title = titles.optString(i).trim().take(200)
                if (title.isEmpty()) continue
                val id = "board:$fileId:$i"
                if (repo.store.task(id) != null) continue
                repo.saveNew(Task(id = id, title = title, minutes = 30, day = day.toString()), emptyList())
                added++
            }
            f.delete()
        }
        return added
    }

    private suspend fun ofLine(repo: Repository, line: String) = repo.store.allTasks().filter { it.id.startsWith("board:$line.") }.sortedByDescending { it.day }

    /** A line already sent was ticked, unticked, renamed or deleted on the board. */
    private suspend fun change(repo: Repository, op: JSONObject) {
        val tasks = ofLine(repo, op.getString("line"))
        val open = tasks.filter { it.open }
        when {
            op.has("done") && op.getBoolean("done") -> repo.finishMany(open.map { it.id })
            op.has("done") -> if (open.isEmpty()) tasks.firstOrNull { it.done }?.let { repo.reopen(it.id) }
            op.optBoolean("remove") -> open.filter { !it.running }.forEach { repo.delete(it.id) }
            op.optString("title").isNotBlank() -> open.forEach { repo.save(it.copy(title = op.getString("title").trim().take(200))) }
        }
    }

    /** Writes today.json when what it holds changed. */
    suspend fun export(repo: Repository) {
        val s = Settings.from(Settings.KEYS.mapNotNull { k -> repo.store.meta(k)?.let { k to it } }.toMap())
        val today = Clock.today()
        suspend fun list(day: LocalDate): JSONArray {
            val periods = runCatching { s.periodsOn(day) }.getOrDefault(emptyList())
            val order = periods.mapIndexed { i, p -> p.key to i }.toMap()
            val tasks = repo.store.tasksOn(day.toString()).filter { it.state != "skipped" && it.parallelTo == null }
                .sortedWith(compareBy({ order[it.period] ?: 99 }, { if (it.planned > 0) it.planned else Long.MAX_VALUE }, { it.created }))
            return JSONArray(tasks.map { t ->
                JSONObject().put("id", t.id).put("title", t.title).put("done", t.state == "done").put("minutes", t.minutes)
                    .put("period", periods.firstOrNull { it.key == t.period }?.name ?: "")
                    .put("time", if (t.pinned && t.planned > 0) fmt12(Clock.minuteOfDay(t.planned)) else "")
            })
        }
        val body = JSONObject().put("v", 2).put("day", today.toString()).put("today", list(today)).put("tomorrow", list(today.plusDays(1)))
        val text = body.toString()
        if (text == lastExport) return
        dir.mkdirs()
        saveAtomically(File(dir, "today.json"), JSONObject(text).put("at", System.currentTimeMillis()).toString())
        lastExport = text
    }
}
