package com.imad.planner

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files

/**
 * Draws the computer's screens into PNG files without opening a window, so CI can show what the app looks like.
 * Runs on a throwaway store in a temporary folder with a few sample tasks: it never touches anyone's data file.
 * Usage: gradle :desktop:shots (writes PNG files to desktop/build/shots).
 */
fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "build/shots" }).apply { mkdirs() }
    val tmp = Files.createTempDirectory("planner-shots").toFile()
    // The board link writes under the home folder: point it at the temporary folder too.
    System.setProperty("user.home", tmp.absolutePath)
    val store = MemoryStore()
    val base = DesktopPlatform()
    val platform = object : Platform by base { override val filesDir: File = tmp }
    val repo = Repository(store, platform).also { Repository.instance = it }
    val today = Clock.today()
    runBlocking {
        repo.initialize()
        repo.refreshDay()
        val samples = listOf(
            Triple("قراءة كتاب", 30, "reading"), Triple("ورد القرآن", 20, "quran"), Triple("تمرين", 25, "sport"),
            Triple("شغل: تقرير", 90, "work"), Triple("بودكاست: البحث", 60, "other"),
        )
        val keys = Prayer.keys
        samples.forEachIndexed { i, (title, min, cat) ->
            for (dayOffset in listOf(0L, 1L, 2L)) {
                val day = today.plusDays(dayOffset)
                store.put(Task(title = title, minutes = min, day = day.toString(), category = cat, period = keys[(i + dayOffset.toInt()) % keys.size],
                    state = if (dayOffset == 0L && i == 0) "done" else "planned"))
            }
        }
        repo.replan()
    }
    boardLinkCheck(repo, out)
    val desk = runBlocking {
        val metas = store.allMeta().associate { it.key to it.value }
        Desk(store.allTasks(), store.allGoals(), store.allRules(), store.allLogs(), metas, Settings.from(metas), today, System.currentTimeMillis())
    }
    val firstOpen = desk.tasks.firstOrNull { it.day == today.toString() && it.open }
    fun shot(name: String, tab: Int, panel: Task? = null) {
        val scene = ImageComposeScene(1440, 900, Density(1f)) {
            Shell(desk, repo, act = {}, ready = true, tab = tab, setTab = {}, panelFor = panel, setPanel = {}, openBackup = {})
        }
        try {
            scene.render(0)
            scene.render(500_000_000)
            val img = scene.render(1_000_000_000)
            File(out, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            println("shot $name")
        } finally { scene.close() }
    }
    shot("1-today", 0)
    shot("2-week", 1)
    shot("3-goals", 2)
    shot("4-task-panel", 0, firstOpen)
    shot("5-review", 3)
    DeskNav.creating.value = true; shot("6-new-task", 0)
    DeskNav.typed = "بكرا العصر اتصل بأحمد 20 دقيقة"; shot("6b-new-task-typed", 0); DeskNav.typed = ""; DeskNav.creating.value = false
    DeskNav.settings.value = true; shot("7-settings", 0); DeskNav.settings.value = false
    DeskNav.creatingGoal.value = true; shot("8-new-goal", 2); DeskNav.creatingGoal.value = false
    DeskNav.monthFirst = true; shot("9-month", 1); DeskNav.monthFirst = false
    DeskNav.routine.value = true; shot("10-routine", 1); DeskNav.routine.value = false
    kotlin.system.exitProcess(0)
}

/** The Desktop Board link, end to end on the throwaway store: fails the CI run when it breaks. */
private fun boardLinkCheck(repo: Repository, out: File) = runBlocking {
    val inbox = File(BoardLink.dir, "inbox").apply { mkdirs() }
    check(BoardLink.dir.absolutePath.startsWith(System.getProperty("user.home"))) { "board link outside the test folder" }
    File(inbox, "t1.json").writeText("""{"id":"t1","day":"tomorrow","titles":["اتصل بأبو محمد","Buy printer ink"," "]}""")
    File(inbox, "bad.json").writeText("not json")
    val added = BoardLink.importInbox(repo)
    val tomorrow = Clock.today().plusDays(1).toString()
    val got = repo.store.tasksOn(tomorrow).filter { it.id.startsWith("board:t1:") }.map { it.title }.sorted()
    check(added == 2 && got == listOf("Buy printer ink", "اتصل بأبو محمد")) { "board import: added=$added got=$got" }
    check(!File(inbox, "t1.json").exists() && File(inbox, "bad.json.bad").exists()) { "board inbox files not cleared" }
    File(inbox, "t1.json").writeText("""{"id":"t1","day":"tomorrow","titles":["اتصل بأبو محمد","Buy printer ink"]}""")
    check(BoardLink.importInbox(repo) == 0) { "board import added the same file twice" }
    BoardLink.export(repo)
    val today = org.json.JSONObject(File(BoardLink.dir, "today.json").readText())
    check(today.getString("day") == Clock.today().toString() && today.getJSONArray("today").length() > 0) { "board export: $today" }
    check((0 until today.getJSONArray("tomorrow").length()).any { today.getJSONArray("tomorrow").getJSONObject(it).getString("title") == "Buy printer ink" }) { "board export misses tomorrow" }
    File(BoardLink.dir, "today.json").copyTo(File(out, "board-today.json"), overwrite = true)
    // A line of a board list: sent twice stays one task; ticked, unticked, renamed and deleted from the board.
    fun put(name: String, body: String) = File(inbox, "$name.json").writeText(body)
    suspend fun line() = repo.store.allTasks().filter { it.id.startsWith("board:abc.") }
    val now = Clock.today()
    put("abc.1", """{"id":"abc.1","day":"$now","titles":["برغي"],"line":"abc"}"""); BoardLink.importInbox(repo)
    put("abc.2", """{"id":"abc.2","day":"${now.plusDays(1)}","titles":["برغي"],"line":"abc"}"""); BoardLink.importInbox(repo)
    check(line().size == 1 && line()[0].day == now.plusDays(1).toString()) { "board line sent twice: ${line()}" }
    suspend fun op(o: String) { put("ops-1", """{"id":"ops-1","titles":[],"ops":[{"line":"abc",$o}]}"""); BoardLink.importInbox(repo) }
    op("\"title\":\"برغي ٨\""); check(line()[0].title == "برغي ٨") { "board rename" }
    op("\"done\":true"); check(line()[0].done) { "board tick" }
    op("\"done\":false"); check(line()[0].open) { "board untick" }
    op("\"remove\":true"); check(line().isEmpty()) { "board delete" }
    println("board link ok: imported $added, today ${today.getJSONArray("today").length()}, tomorrow ${today.getJSONArray("tomorrow").length()}")
}
