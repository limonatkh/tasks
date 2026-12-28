package com.imad.planner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate

/** Everything the computer's screens read, from the store (the phone has the same idea in MainActivity.Snapshot). */
class Desk(
    val tasks: List<Task>, val goals: List<Goal>, val rules: List<Rule>, val logs: List<GoalLog>,
    val meta: Map<String, String>, val settings: Settings, val today: LocalDate, val now: Long,
) {
    val ruleMap by lazy { rules.associateBy { it.id } }
}

fun main(args: Array<String>) = application {
    val store = remember { MemoryStore() }
    val platform = remember { DesktopPlatform() }
    val prefs = remember { FilePrefs(File(platform.filesDir, "sync.json")) }
    // Changes are noted for the sync only once this computer is paired, and not while its own file is being read.
    val pending = remember { Pending(prefs) { prefs.get("owner") != null && !Loading.on } }
    val repo = remember { Repository(TrackingStore(store, pending), platform).also { Repository.instance = it } }
    val sync = remember { DesktopSync(repo, store, prefs, pending) }
    remember { Notifier.start() }
    val dataFile = remember { File(platform.filesDir, "data.json") }
    // The window opens where it was closed, at the same size (kept in sync.json, this computer only).
    val win = remember { WindowMemory.restore(prefs) }
    Window(
        icon = androidx.compose.ui.res.painterResource("icon.png"),
        // The file is normally written a moment after each change; closing writes it now, so the last change is kept.
        onCloseRequest = {
            WindowMemory.save(prefs, win)
            if (Loaded.done) runCatching { kotlinx.coroutines.runBlocking(Dispatchers.IO) { saveAtomically(dataFile, repo.backup()) } }
            prefs.flush()
            exitApplication()
        },
        title = "رحلة اليوم",
        state = win,
        onPreviewKeyEvent = { Shortcuts.handle(it) },
    ) {
        App(repo, store, sync, dataFile, args.firstOrNull())
    }
}

@OptIn(FlowPreview::class)
@Composable
fun App(repo: Repository, store: MemoryStore, sync: DesktopSync?, dataFile: File, startTab: String? = null) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var ready by remember { mutableStateOf(false) }

    // Start: the saved file first, then the same start-up the phone runs (seeds on first use, today's plan).
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            Loading.on = true
            if (dataFile.exists()) runCatching { repo.load(dataFile.readText()) }.onFailure {
                // Never write over a file that could not be read: keep it aside, so nothing is lost.
                val kept = File(dataFile.parentFile, "data-unreadable-${System.currentTimeMillis()}.json")
                runCatching { dataFile.copyTo(kept) }
                snackbar.showSnackbar("ما قدرت أقرأ ملف البيانات، انحفظت نسخة منه باسم ${kept.name}")
            }
            Loading.on = false
            // The phone's changes first, so today's plan is made from fresh data. Without internet it goes on after a
            // moment; the sync loop below takes them later.
            if (sync?.owner != null) {
                val first = scope.async(Dispatchers.IO) { runCatching { sync.syncNow() } }
                withTimeoutOrNull(12_000) { first.await() }
                // Written at once: what was taken will not be sent again, so it must not wait for the first save below.
                runCatching { saveAtomically(dataFile, repo.backup()) }
            }
            runCatching { repo.initialize() }
            runCatching { repo.refreshDay() }
            // This and next month's prayer times from the internet when the table is about to run out.
            runCatching { repo.updatePrayersOnline() }
        }
        ready = true
        Loaded.done = true
        // The start-up itself changed things (seeds, today's plan): write them once now…
        withContext(Dispatchers.IO) { runCatching { saveAtomically(dataFile, repo.backup()) } }
        // …then every change is written to the file a moment later (one write for a burst of changes).
        store.version.drop(1).debounce(800).collect {
            withContext(Dispatchers.IO) { runCatching { saveAtomically(dataFile, repo.backup()) } }
        }
    }

    // Sync with the phone while the app is open: now, then every 20 seconds (only once paired).
    LaunchedEffect(ready) {
        if (!ready || sync == null) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching { sync.syncNow() }
                    .onFailure { SyncUi.problem.value = it.message ?: "ما زبط التزامن" }
                    .onSuccess { if (it != null) SyncUi.problem.value = "" }
            }
            delay(20_000)
        }
    }

    // The Desktop Board link (a folder on this laptop): tasks sent from the board come in, today's list goes out.
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching { BoardLink.importInbox(repo) }
                runCatching { BoardLink.export(repo) }
            }
            delay(5_000)
        }
    }

    val tasks by store.tasks().collectAsState(emptyList())
    val goals by store.goals().collectAsState(emptyList())
    val rules by store.rules().collectAsState(emptyList())
    val logs by store.logs().collectAsState(emptyList())
    val metas by store.metas().collectAsState(emptyList())
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val metaMap = remember(metas) { metas.associate { it.key to it.value } }
    val settings = remember(metaMap) { Settings.from(metaMap) }
    val desk = Desk(tasks, goals, rules, logs, metaMap, settings, Clock.today(), now)
    // A new day while the app stays open (after midnight): set up the new day's tasks, as the phone does when opened.
    var lastDay by remember { mutableStateOf(desk.today) }
    LaunchedEffect(desk.today, ready) {
        if (ready && desk.today != lastDay) { lastDay = desk.today; withContext(Dispatchers.IO) { runCatching { sync?.syncNow() }; runCatching { repo.refreshDay() } } }
    }

    val act: (suspend () -> Unit) -> Unit = { block ->
        scope.launch { runCatching { block() }.onFailure { snackbar.showSnackbar(it.message ?: "صار خطأ") } }
    }
    // A backup replaces everything. When paired, the phone gets it too, so ask first.
    var backupToOpen by remember { mutableStateOf<String?>(null) }
    val doRestore: (String) -> Unit = { text -> act { repo.restore(text); snackbar.showSnackbar("انفتحت النسخة الاحتياطية") } }
    val openBackup: () -> Unit = {
        val text = chooseBackupFile()
        if (text != null) { if (sync?.owner != null) backupToOpen = text else doRestore(text) }
    }
    DeskNav.openBackup = openBackup
    val backupDialog: @Composable () -> Unit = { backupToOpen?.let { text ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { backupToOpen = null },
            title = { androidx.compose.material3.Text("تبديل البيانات على الجهازين؟") },
            text = { androidx.compose.material3.Text("الكمبيوتر مربوط بالجوال. فتح هالنسخة بيبدّل البيانات هون وعلى الجوال كمان بعد التزامن.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { backupToOpen = null; doRestore(text) }) { androidx.compose.material3.Text("بدّل") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { backupToOpen = null }) { androidx.compose.material3.Text("لأ") } },
        )
    } }

    var tab by DeskNav.tab
    LaunchedEffect(Unit) { startTab?.toIntOrNull()?.let { tab = it } }
    LaunchedEffect(Unit) { Shortcuts.syncNow = { if (sync != null) scope.launch { withContext(Dispatchers.IO) { runCatching { sync.syncNow() } } } } }
    var panelFor by remember { mutableStateOf<Task?>(null) }
    var syncOpen by remember { mutableStateOf(false) }
    // Everything that opens over the page sits inside the Shell, so it gets the app's theme and right-to-left.
    Shell(desk, repo, act, ready, tab, { tab = it }, panelFor, { panelFor = it }, openBackup, openSync = { syncOpen = true }) {
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(24.dp))
        if (syncOpen && sync != null) SyncPanel(sync, close = { syncOpen = false })
        backupDialog()
    }
}

/** The window's content: theme, right-to-left, the rail, the chosen screen and the task panel. Also used for pictures (Shots.kt). */
@Composable
fun Shell(
    desk: Desk, repo: Repository, act: (suspend () -> Unit) -> Unit, ready: Boolean,
    tab: Int, setTab: (Int) -> Unit, panelFor: Task?, setPanel: (Task?) -> Unit, openBackup: () -> Unit,
    openSync: () -> Unit = {},
    overlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
) {
    PlannerTheme {
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl,
            LocalThemeChoice provides ThemeChoice(mono = false, set = {}, calm = desk.meta["deskCalm"] == "1"),
        ) {
            // Text without its own colour takes the theme's (it was black, unreadable in dark mode).
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Row(Modifier.fillMaxSize()) {
                    Rail(tab, setTab, openBackup, openSync)
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        if (!ready) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Nour(NourMood.Awake, size = 120.dp) }
                        else when (tab) {
                            0 -> TodayScreen(desk, repo, act, open = { setPanel(it) })
                            1 -> WeekScreen(desk, repo, act, open = { setPanel(it) })
                            2 -> GoalsScreen(desk)
                            else -> ReviewScreen(desk, act)
                        }
                    }
                }
                overlay()
            }
            panelFor?.let { t0 ->
                val t = desk.tasks.firstOrNull { it.id == t0.id } ?: t0
                TaskPanel(t, desk, repo, act, close = { setPanel(null) })
            }
            DeskNav.editor.value?.let { t -> TaskEditor(desk.tasks.firstOrNull { it.id == t.id } ?: t, desk, act) { DeskNav.editor.value = null } }
            if (DeskNav.creating.value) TaskEditor(null, desk, act) { DeskNav.creating.value = false }
            if (DeskNav.settings.value) SettingsPanel(desk, act) { DeskNav.settings.value = false }
            DeskNav.goal.value?.let { g -> GoalEditor(desk.goals.firstOrNull { it.id == g.id } ?: g, desk, act) { DeskNav.goal.value = null } }
            if (DeskNav.creatingGoal.value) GoalEditor(null, desk, act) { DeskNav.creatingGoal.value = false }
            if (DeskNav.routine.value) RoutinePanel(desk, act) { DeskNav.routine.value = false }
            }
        }
    }
}

/** Writes through a temporary file, so a crash mid-write never leaves half a file. */
fun saveAtomically(f: File, text: String) {
    val tmp = File(f.parentFile, f.name + ".tmp")
    tmp.writeText(text)
    java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
}

/** Windows' own open dialog, for a backup file made on the phone (Settings → النسخ الاحتياطي). */
fun chooseBackupFile(): String? {
    val d = java.awt.FileDialog(null as java.awt.Frame?, "افتح نسخة احتياطية من الجوال", java.awt.FileDialog.LOAD)
    d.setFilenameFilter { _, name -> name.endsWith(".json", ignoreCase = true) }
    d.isVisible = true
    val name = d.file ?: return null
    return runCatching { File(d.directory, name).readText() }.getOrNull()
}

/** The side rail: the app mark, the four drawn sections, and the backup button at the bottom. */
@Composable
fun Rail(selected: Int, select: (Int) -> Unit, openBackup: () -> Unit, openSync: () -> Unit = {}) {
    val labels = listOf("اليوم", "التخطيط", "الأهداف", "المراجعة")
    Column(
        Modifier.width(104.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surface).padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(headerColor()), contentAlignment = Alignment.Center) {
            Nour(NourMood.Awake, size = 44.dp)
        }
        Spacer(Modifier.height(14.dp))
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Column(
                Modifier.width(84.dp).clip(RoundedCornerShape(16.dp)).clickable { select(i) }
                    .semantics { role = Role.Tab; this.selected = on }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier.width(64.dp).height(44.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent),
                    contentAlignment = Alignment.Center,
                ) { NavIcon(i, on) }
                Text(label, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "الإعدادات", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { DeskNav.settings.value = true }
                .semantics { role = Role.Button }.padding(8.dp),
        )
        Text(
            "التزامن", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = openSync)
                .semantics { role = Role.Button }.padding(8.dp),
        )
        Text(
            "فتح نسخة\nمن الجوال", fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = openBackup)
                .semantics { role = Role.Button }.padding(8.dp),
        )
    }
}

/** A section that is not on the computer yet, said plainly. */
@Composable
fun NotYet(title: String, text: String) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, "")
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { NourNote(NourMood.Awake, title, text) }
    }
}

/** True while the computer reads its own data file at start-up (those writes are not changes to send). */
object Loading { @Volatile var on = false }

/** True once start-up finished: before that, closing must not write a half-read file over the real one. */
object Loaded { @Volatile var done = false }

/** Sheets any screen can open: add a task, edit one, the settings. */
object DeskNav {
    val editor = androidx.compose.runtime.mutableStateOf<Task?>(null)
    val creating = androidx.compose.runtime.mutableStateOf(false)
    /** A name already typed in the new-task panel (screen shots only). */
    var typed = ""
    val settings = androidx.compose.runtime.mutableStateOf(false)
    val goal = androidx.compose.runtime.mutableStateOf<Goal?>(null)
    val creatingGoal = androidx.compose.runtime.mutableStateOf(false)
    val routine = androidx.compose.runtime.mutableStateOf(false)
    /** Planning opens on the month (only the pictures in Shots.kt use it). */
    var monthFirst = false
    /** The chosen section of the rail: 0 today, 1 planning, 2 goals, 3 review. */
    val tab = androidx.compose.runtime.mutableIntStateOf(0)
    /** Opens a backup file, asking first when paired (set by App). */
    var openBackup: () -> Unit = {}
}

/** Where the window was and how big, between runs. */
object WindowMemory {
    fun restore(prefs: SyncPrefs): androidx.compose.ui.window.WindowState {
        val v = prefs.get("window")?.split(',')?.mapNotNull { it.toIntOrNull() }
        // The screen's usable area (without the taskbar), in the same units as the window's size.
        val area = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()
            ?: java.awt.Rectangle(0, 0, 1440, 900)
        val fits = area.width >= 1440 && area.height >= 900
        val max = prefs.get("windowMax")?.let { it == "1" } ?: !fits
        val floating = androidx.compose.ui.window.WindowPlacement.Floating
        val maximized = androidx.compose.ui.window.WindowPlacement.Maximized
        if (v != null && v.size == 4) {
            // Never bigger than the screen, and never with its title bar off-screen (it could not be moved back).
            val w = v[2].coerceIn(800, area.width); val h = v[3].coerceIn(560, area.height)
            val x = v[0].coerceIn(area.x, area.x + area.width - w); val y = v[1].coerceIn(area.y, area.y + area.height - h)
            return androidx.compose.ui.window.WindowState(placement = if (max) maximized else floating,
                position = androidx.compose.ui.window.WindowPosition(x.dp, y.dp), size = androidx.compose.ui.unit.DpSize(w.dp, h.dp))
        }
        // First run: the designed 1440×900 when the screen has room, otherwise the whole screen (maximized).
        val w = minOf(1440, area.width); val h = minOf(900, area.height)
        return androidx.compose.ui.window.WindowState(placement = if (max) maximized else floating,
            size = androidx.compose.ui.unit.DpSize(w.dp, h.dp), position = androidx.compose.ui.window.WindowPosition(Alignment.Center))
    }

    fun save(prefs: SyncPrefs, w: androidx.compose.ui.window.WindowState) {
        prefs.set("windowMax", if (w.placement == androidx.compose.ui.window.WindowPlacement.Maximized) "1" else "0")
        val pos = w.position
        if (w.placement == androidx.compose.ui.window.WindowPlacement.Floating && pos is androidx.compose.ui.window.WindowPosition.Absolute)
            prefs.set("window", listOf(pos.x.value, pos.y.value, w.size.width.value, w.size.height.value).joinToString(",") { it.toInt().toString() })
    }
}

/**
 * Keyboard: Ctrl+N new task, Ctrl+1…4 the four sections, F5 sync now, Ctrl+, settings.
 * Ctrl is used so typing in a field never triggers them.
 */
object Shortcuts {
    var syncNow: () -> Unit = {}

    fun handle(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return false
        val k = e.key
        if (k == androidx.compose.ui.input.key.Key.F5) { syncNow(); return true }
        if (!e.isCtrlPressed) return false
        when (k) {
            androidx.compose.ui.input.key.Key.N -> DeskNav.creating.value = true
            androidx.compose.ui.input.key.Key.One, androidx.compose.ui.input.key.Key.NumPad1 -> DeskNav.tab.intValue = 0
            androidx.compose.ui.input.key.Key.Two, androidx.compose.ui.input.key.Key.NumPad2 -> DeskNav.tab.intValue = 1
            androidx.compose.ui.input.key.Key.Three, androidx.compose.ui.input.key.Key.NumPad3 -> DeskNav.tab.intValue = 2
            androidx.compose.ui.input.key.Key.Four, androidx.compose.ui.input.key.Key.NumPad4 -> DeskNav.tab.intValue = 3
            androidx.compose.ui.input.key.Key.Comma -> DeskNav.settings.value = true
            else -> return false
        }
        return true
    }
}
