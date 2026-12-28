package com.imad.planner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.LocalDate

// Step 3 of the computer app: review, settings, adding and editing tasks, and Windows notifications.

private val Muted2: Color @Composable get() = Tones.muted

// ---------------------------------------------------------------- Review

@Composable
fun ReviewScreen(d: Desk, act: (suspend () -> Unit) -> Unit) {
    val repo = Repository.instance!!
    val ts = d.today.toString()
    val todayList = d.tasks.filter { it.day == ts && it.state != "skipped" }
    val week = (0 until 7).map { d.today.minusDays(it.toLong()).toString() }.toSet()
    val weekTasks = d.tasks.filter { it.day in week }
    val sum = remember(d.tasks, d.goals, d.logs) { Progress.summary(d.tasks, d.goals, d.logs, d.settings, d.today, d.now) }
    // Real minutes this week per domain, from the timers and finished tasks (no estimates).
    val byDomain = weekTasks.groupBy { domainOf(it, d.settings) }.mapValues { (_, l) -> (l.sumOf { Maths.spent(it, d.now) } / 60_000).toInt() }
        .filterValues { it > 0 }.toList().sortedByDescending { it.second }
    val most = byDomain.maxOfOrNull { it.second } ?: 1
    Column(Modifier.fillMaxSize()) {
        PageHeader("المراجعة", "يومك وأسبوعك من سجلّك الحقيقي")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box2(Modifier.weight(1f)) {
                    Title("اليوم")
                    Line("المخطط", durLabel(todayList.sumOf { it.minutes }))
                    Line("المنجز", "${ar(todayList.count { it.done })} من ${ar(todayList.size)}")
                    Line("الوقت الفعلي", durLabel((todayList.sumOf { Maths.spent(it, d.now) } / 60_000).toInt()))
                }
                Box2(Modifier.weight(1f)) {
                    Title("آخر ٧ أيام")
                    Line("المهام المنجزة", ar(weekTasks.count { it.done }))
                    Line("الوقت الفعلي", durLabel((weekTasks.sumOf { Maths.spent(it, d.now) } / 60_000).toInt()))
                    Line("مهام متأخرة من أيام فاتت", ar(d.tasks.count { it.open && it.day < ts }))
                    Line("أسابيع ثابتة", ar(sum.committedWeeks))
                }
                Box2(Modifier.weight(1f)) {
                    Title("وقت كل مجال بهالأسبوع")
                    if (byDomain.isEmpty()) Text("لسا ما في وقت مسجّل هالأسبوع.", color = Muted2)
                    byDomain.forEach { (dom, min) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            DomainTile(dom, 32.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row { Text(dom.title, fontWeight = FontWeight.Bold, fontSize = 14.sp); Spacer(Modifier.weight(1f)); Text(durLabel(min), fontSize = 14.sp, color = Muted2) }
                                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Tones.track)) {
                                    Box(Modifier.fillMaxWidth(min.toFloat() / most).height(8.dp).clip(RoundedCornerShape(4.dp)).background(dom.color))
                                }
                            }
                        }
                    }
                }
            }
            Box2(Modifier.fillMaxWidth()) {
                Title("البيانات")
                Text("بياناتك محفوظة على هالكمبيوتر، وبتتزامن مع الجوال إذا ربطتهم.", color = Muted2)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action("تصدير نسخة احتياطية", { act { val text = repo.backup(); saveBackupFile(text) } }, Modifier.weight(1f))
                    Secondary("استعادة من ملف", { DeskNav.openBackup() }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Box2(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surface).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable private fun Title(t: String) = Text(t, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 21.sp)

@Composable
private fun Line(label: String, value: String) = Row {
    Text(label, fontSize = 15.sp, modifier = Modifier.weight(1f))
    Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold)
}

/** Windows' save dialog for a backup file (the same format the phone reads). */
fun saveBackupFile(text: String) {
    val d = java.awt.FileDialog(null as java.awt.Frame?, "حفظ نسخة احتياطية", java.awt.FileDialog.SAVE)
    d.file = "planner-backup-${LocalDate.now()}.json"
    d.isVisible = true
    val name = d.file ?: return
    File(d.directory, if (name.endsWith(".json")) name else "$name.json").writeText(text)
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsPanel(d: Desk, act: (suspend () -> Unit) -> Unit, close: () -> Unit) {
    val repo = Repository.instance!!
    val s = d.settings
    Sheet("الإعدادات", close) {
        Text("اليوم", style = MaterialTheme.typography.labelLarge)
        TimeRow("الصحوة", s.dayStart) { v -> if (v < s.dayEnd) act { repo.setSetting("dayStart", v.toString()) } }
        TimeRow("النوم", s.dayEnd) { v -> if (v > s.dayStart) act { repo.setSetting("dayEnd", v.toString()) } }
        Text("الشكل", style = MaterialTheme.typography.labelLarge)
        SwitchRow("حركة أقل", d.meta["deskCalm"] == "1") { on -> act { repo.setSetting("deskCalm", if (on) "1" else "0") } }
        Muted("بتوقف الاحتفالات والحركات على الكمبيوتر.")
        SwitchRow("النقاط والمستويات", d.meta["xp"] != "0") { on -> act { repo.setSetting("xp", if (on) "1" else "0") } }
        Muted("النقاط بتنحسب من سجلّك الحقيقي. إطفاؤها بيخفيها وما بيمسح إشي.")
        Text("التنبيهات", style = MaterialTheme.typography.labelLarge)
        Muted(if (java.awt.SystemTray.isSupported()) "بيطلعلك تنبيه من ويندوز لما يجي وقت مهمة، والبرنامج مفتوح." else "ويندوز ما بيسمح بالتنبيهات هون.")
        Text("اختصارات", style = MaterialTheme.typography.labelLarge)
        Muted("Ctrl+N مهمة جديدة · Ctrl+1 إلى Ctrl+4 الأقسام · F5 مزامنة هلأ · Esc يسكّر اللوحة")
        Muted("الإصدار ${DesktopVersion.name}")
    }
}

/** A time of day with − and + buttons (15 minutes a step). */
@Composable
private fun TimeRow(label: String, minute: Int, set: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = { set((minute - 15).coerceAtLeast(0)) }) { Text("−", fontSize = 20.sp) }
        Text(fmt12(minute), fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.width(90.dp))
        TextButton(onClick = { set((minute + 15).coerceAtMost(24 * 60 - 1)) }) { Text("+", fontSize = 20.sp) }
    }
}

object DesktopVersion { const val name = "1.6.0" }

// ---------------------------------------------------------------- Add / edit a task

/** New task ([t] null) or editing one: name, length, day, prayer period and group. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskEditor(t: Task?, d: Desk, act: (suspend () -> Unit) -> Unit, close: () -> Unit) {
    val repo = Repository.instance!!
    val s = d.settings
    var title by remember { mutableStateOf(t?.title ?: DeskNav.typed) }
    var minutes by remember { mutableStateOf((t?.minutes ?: 30).toString()) }
    var dayOffset by remember { mutableStateOf(t?.let { java.time.temporal.ChronoUnit.DAYS.between(d.today, LocalDate.parse(it.day)).toInt() } ?: 0) }
    var period by remember { mutableStateOf(t?.period ?: s.periodAt(d.today, Clock.minuteOfDay(d.now))) }
    var group by remember { mutableStateOf(t?.category ?: "other") }
    val day = d.today.plusDays(dayOffset.toLong())
    // Typed the way it is said («بكرا العصر ...»): fills the choices below, as on the phone.
    var understand by remember { mutableStateOf(true) }
    val parsed = remember(title, d.now / 60_000) { QuickAdd.parse(title, d.today, Clock.minuteOfDay(d.now), if (s.prayerMode) s.periodsOn(d.today) else emptyList()) }
    val quick = if (t == null && understand && parsed.found) parsed else null
    var applied by remember { mutableStateOf<QuickAdd.Parsed?>(null) }
    val firstPeriod = remember { period }
    LaunchedEffect(quick) {
        if (quick?.day != applied?.day) dayOffset = quick?.day?.let { java.time.temporal.ChronoUnit.DAYS.between(d.today, it).toInt() } ?: 0
        if (quick?.minutes != applied?.minutes) minutes = (quick?.minutes ?: 30).toString()
        if (quick?.period != applied?.period || quick?.minute != applied?.minute)
            period = quick?.period ?: quick?.minute?.let { s.periodAt(quick.day ?: d.today, it) } ?: firstPeriod
        applied = quick
    }
    val mins = minutes.toIntOrNull() ?: 0
    val ok = Maths.valid(title.trim(), mins) && applied == quick
    Sheet(if (t == null) "مهمة جديدة" else "تعديل المهمة", close) {
        OutlinedTextField(title, { title = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (t == null) QuickAddNote(title, parsed, understand, d.today) { understand = it }
        OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(4) }, label = { Text("المدة بالدقائق") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("اليوم", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "اليوم", 1 to "بكرا", 2 to "بعد بكرا").forEach { (o, l) -> FilterChip(selected = dayOffset == o, onClick = { dayOffset = o }, label = { Text(l) }) }
        }
        if (dayOffset !in 0..2) Muted(dayLabel(day))
        Text("الوقت", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            s.periodsOn(day).forEach { p -> FilterChip(selected = period == p.key, onClick = { period = p.key }, label = { Text(p.name) }) }
        }
        Text("المجموعة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            s.groups.forEach { g -> FilterChip(selected = group == g.key, onClick = { group = g.key }, label = { Text(g.name) }) }
        }
        Action(if (t == null) "أضف" else "احفظ", {
            val base = (t ?: Task(title = title.trim(), minutes = mins, day = day.toString()))
            val clock = quick?.minute
            val named = base.copy(title = quick?.title ?: title.trim(), minutes = mins, day = day.toString(), period = period, category = group)
            val task = if (clock != null) named.copy(pinned = true, planned = Clock.epoch(day, clock)) else named
            act {
                if (t == null) repo.saveNew(task, emptyList()) else repo.save(task)
                if (task.period.isNotEmpty() && clock == null) repo.assignPeriod(task.id, task.period)
            }
            close()
        }, Modifier.fillMaxWidth(), enabled = ok)
        if (t != null) TextButton(onClick = { act { repo.delete(t.id) }; close() }) { Text("حذف المهمة", color = MaterialTheme.colorScheme.error) }
    }
}

// ---------------------------------------------------------------- Windows notifications

/**
 * Shows a Windows notification when a task's planned time comes, while the app is open (the phone's alarms in
 * spirit; the computer has no alarm clock). Fed by [DesktopPlatform.rescheduleAlarms].
 */
object Notifier {
    @Volatile private var tasks: List<Task> = emptyList()
    @Volatile private var settings: Settings? = null
    private val shown = HashSet<String>()
    private val tray: java.awt.TrayIcon? by lazy {
        if (!java.awt.SystemTray.isSupported()) return@lazy null
        val img = java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB).apply {
            createGraphics().apply {
                setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
                color = java.awt.Color(0x2F, 0x56, 0xD9); fillRoundRect(0, 0, 32, 32, 10, 10)
                color = java.awt.Color(0xFF, 0x8A, 0x3D); fillRoundRect(9, 7, 14, 19, 7, 7)
                dispose()
            }
        }
        runCatching { java.awt.TrayIcon(img, "رحلة اليوم").also { it.isImageAutoSize = true; java.awt.SystemTray.getSystemTray().add(it) } }.getOrNull()
    }

    fun update(list: List<Task>, s: Settings) { tasks = list; settings = s }

    /** When the running focus session ends (0 = none). */
    @Volatile var pomoEnd = 0L

    fun start() {
        Thread({
            while (true) {
                runCatching { tick(System.currentTimeMillis()) }
                Thread.sleep(20_000)
            }
        }, "notifier").apply { isDaemon = true }.start()
    }

    private fun tick(now: Long) {
        val end = pomoEnd
        if (end in 1..now) {
            pomoEnd = 0
            tray?.displayMessage("خلصت جلسة التركيز", "25 دقيقة. خذ استراحة قصيرة.", java.awt.TrayIcon.MessageType.INFO)
            Repository.instance?.let { r -> kotlinx.coroutines.runBlocking { runCatching { r.pomoCheck() } } }
        }
        if (settings?.alarms == false) return
        tasks.filter { it.open && it.planned in (now - 60_000)..now }.forEach { t ->
            val key = "${t.id}@${t.planned}"
            if (shown.add(key)) tray?.displayMessage("هلأ: ${t.title}", durLabel(t.minutes), java.awt.TrayIcon.MessageType.INFO)
        }
    }
}

// ---------------------------------------------------------------- Add / edit a goal

/** New goal ([g] null) or editing one: name, unit, where it is now, the target, and whether less is better. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalEditor(g: Goal?, d: Desk, act: (suspend () -> Unit) -> Unit, close: () -> Unit) {
    val repo = Repository.instance!!
    var name by remember { mutableStateOf(g?.name ?: "") }
    var unit by remember { mutableStateOf(g?.unit ?: "") }
    var current by remember { mutableStateOf(g?.current?.let { num(it) } ?: "0") }
    var target by remember { mutableStateOf(g?.reference?.let { num(it) } ?: "") }
    var lower by remember { mutableStateOf(g?.lower ?: false) }
    var group by remember { mutableStateOf(g?.category?.ifBlank { null } ?: "other") }
    val cur = current.replace(',', '.').toDoubleOrNull()
    val tgt = target.replace(',', '.').toDoubleOrNull()
    val ok = name.isNotBlank() && cur != null && tgt != null && tgt != cur
    Sheet(if (g == null) "هدف جديد" else "تعديل الهدف", close) {
        OutlinedTextField(name, { name = it }, label = { Text("الهدف") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(unit, { unit = it }, label = { Text("الوحدة (صفحة، كغ، حلقة…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(current, { current = it }, label = { Text("وين إنت هلأ") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(target, { target = it }, label = { Text("الهدف النهائي") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        SwitchRow("الأقل أحسن (متل الوزن أو الوقت)", lower) { lower = it }
        Text("المجموعة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            d.settings.groups.forEach { gr -> FilterChip(selected = group == gr.key, onClick = { group = gr.key }, label = { Text(gr.name) }) }
        }
        if (g != null) Muted("تغيير «وين إنت هلأ» بيتسجّل كقراءة جديدة بتاريخ اليوم، فبيبيّن بطريق الهدف.")
        Action(if (g == null) "أضف الهدف" else "احفظ", {
            val c = cur ?: return@Action; val t = tgt ?: return@Action
            act {
                if (g == null) repo.addGoal(Goal(id = java.util.UUID.randomUUID().toString(), name = name.trim(), category = group, current = c, reference = t, unit = unit.trim(), lower = lower), null)
                else repo.goal(g.copy(name = name.trim(), category = group, current = c, reference = t, unit = unit.trim(), lower = lower), logValue = true)
            }
            close()
        }, Modifier.fillMaxWidth(), enabled = ok)
        if (g != null) TextButton(onClick = { act { repo.deleteGoal(g.id) }; close() }) { Text("حذف الهدف", color = MaterialTheme.colorScheme.error) }
    }
}

// ---------------------------------------------------------------- Routine (repeating tasks)

/** Days in the order the week reads here (Friday first), with their bit in Rule.weekdays (bit 0 = Monday). */
private val weekBits = listOf("جمعة" to 4, "سبت" to 5, "أحد" to 6, "اثنين" to 0, "ثلاثاء" to 1, "أربعاء" to 2, "خميس" to 3)

fun repeatLabel(r: Rule): String = when {
    r.weekdays == 0 && r.everyHours == 24 -> "كل يوم"
    r.weekdays == 0 -> if (r.everyHours % 24 == 0) "كل ${r.everyHours / 24} أيام" else "كل ${r.everyHours} ساعة"
    r.weekdays == 0x7F -> "كل يوم"
    else -> weekBits.filter { (_, b) -> r.weekdays and (1 shl b) != 0 }.joinToString("، ") { it.first }
}

/** Every repeating task: what it is, how long, which days; a click edits it. */
@Composable
fun RoutinePanel(d: Desk, act: (suspend () -> Unit) -> Unit, close: () -> Unit) {
    var editing by remember { mutableStateOf<Rule?>(null) }
    var creating by remember { mutableStateOf(false) }
    Sheet("الروتين", close) {
        Muted("المهام اللي بتتكرر. التعديل هون بيتزامن مع الجوال.")
        Action("+ روتين جديد", { creating = true }, Modifier.fillMaxWidth())
        d.rules.sortedWith(compareBy({ !it.active }, { it.title })).forEach { r ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tones.soft).clickable { editing = r }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DomainTile(domainOf(r.category, d.settings.icons[r.id]), 36.dp, done = !r.active)
                Column(Modifier.weight(1f)) {
                    Text(r.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = if (r.active) Tones.ink else Tones.muted)
                    Text(durLabel(r.minutes) + " · " + repeatLabel(r) + if (r.active) "" else " · موقّف", fontSize = 13.sp, color = Tones.muted)
                }
            }
        }
    }
    editing?.let { r -> RuleEditor(d.rules.firstOrNull { it.id == r.id } ?: r, d, act) { editing = null } }
    if (creating) RuleEditor(null, d, act) { creating = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleEditor(r: Rule?, d: Desk, act: (suspend () -> Unit) -> Unit, close: () -> Unit) {
    val repo = Repository.instance!!
    var title by remember { mutableStateOf(r?.title ?: "") }
    var minutes by remember { mutableStateOf((r?.minutes ?: 30).toString()) }
    var days by remember { mutableStateOf(r?.weekdays ?: 0) }
    var group by remember { mutableStateOf(r?.category ?: "other") }
    var active by remember { mutableStateOf(r?.active ?: true) }
    val mins = minutes.toIntOrNull() ?: 0
    val ok = Maths.valid(title.trim(), mins)
    Sheet(if (r == null) "روتين جديد" else "تعديل الروتين", close) {
        OutlinedTextField(title, { title = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(minutes, { minutes = it.filter(Char::isDigit).take(4) }, label = { Text("المدة بالدقائق") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("الأيام", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = days == 0, onClick = { days = 0 }, label = { Text("كل يوم") })
            weekBits.forEach { (name, bit) ->
                val on = days and (1 shl bit) != 0
                FilterChip(selected = on, onClick = { days = days xor (1 shl bit) }, label = { Text(name) })
            }
        }
        if (r != null && r.weekdays == 0 && r.everyHours != 24 && days == 0) Muted("هالروتين بيتكرر ${repeatLabel(r)}، وبيضل هيك إذا ما اخترت أيام.")
        Text("المجموعة", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            d.settings.groups.forEach { g -> FilterChip(selected = group == g.key, onClick = { group = g.key }, label = { Text(g.name) }) }
        }
        SwitchRow("شغّال", active) { active = it }
        Action(if (r == null) "أضف" else "احفظ", {
            val rule = (r ?: Rule(title = title.trim(), minutes = mins, anchorDay = d.today.toString()))
                .copy(title = title.trim(), minutes = mins, weekdays = if (days == 0x7F) 0 else days, category = group, active = active,
                    everyHours = if (days != 0 || r == null) 24 else r.everyHours)
            act { repo.saveRule(rule) }
            close()
        }, Modifier.fillMaxWidth(), enabled = ok)
        if (r != null) TextButton(onClick = { act { repo.deleteRule(r.id) }; close() }) { Text("حذف الروتين", color = MaterialTheme.colorScheme.error) }
    }
}

// ---------------------------------------------------------------- Focus timer (25 minutes)

/** The focus timer: the same 25-minute sessions as the phone, saved in the same place, so both show it. */
@Composable
fun FocusCard(d: Desk, act: (suspend () -> Unit) -> Unit) {
    val repo = Repository.instance!!
    val st = remember(d.meta["pomo"]) { runCatching { org.json.JSONObject(d.meta["pomo"] ?: "{}") }.getOrDefault(org.json.JSONObject()) }
    val end = st.optLong("end"); val left = st.optLong("left", Repository.POMO_MS)
    val running = end > 0
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(running) { while (running) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) } }
    val remaining = if (running) (end - now).coerceAtLeast(0) else left
    val task = st.optString("task").takeIf { it.isNotBlank() }?.let { id -> d.tasks.firstOrNull { it.id == id } }
    val sessions = runCatching { org.json.JSONArray(d.meta["pomo:${d.today}"] ?: "[]").length() }.getOrDefault(0)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surface).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("تركيز", fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            if (sessions > 0) Text("${ar(sessions)} جلسات اليوم", fontSize = 13.sp, color = Tones.muted)
        }
        Text("%02d:%02d".format(remaining / 60_000, (remaining / 1000) % 60), fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp,
            color = if (running) warmText() else Tones.ink)
        if (task != null) Text("على: ${task.title}", fontSize = 14.sp, color = Tones.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (running) Secondary("إيقاف مؤقت", { act { repo.pomo("pause") } }, Modifier.weight(1f))
            else Secondary(if (left < Repository.POMO_MS) "كمّل" else "ابدأ 25 د", { act { repo.pomo("start") } }, Modifier.weight(1f))
            if (running || left < Repository.POMO_MS) Secondary("إنهاء", { act { repo.pomo("reset") } }, Modifier.weight(1f))
        }
    }
}
