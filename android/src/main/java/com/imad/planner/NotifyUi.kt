package com.imad.planner

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Every alarm and notification of the app in one place: a switch for all of them, tasks, prayers (reminder before,
 * adhan at the time, each with its own sound), and the summaries. Sounds are kept on this phone only.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotificationsSheet(s: Settings, close: () -> Unit, set: (String, String) -> Unit, openPrayers: () -> Unit, test: () -> Unit) {
    val context = LocalContext.current
    var adhan by remember { mutableStateOf(Alarms.adhanKey(context)) }
    var fajr by remember { mutableStateOf(Alarms.fajrKey(context)) }
    var reminder by remember { mutableStateOf(Alarms.reminderKey(context)) }
    var taskSound by remember { mutableStateOf(soundTitle(context)) }
    var playing by remember { mutableStateOf<String?>(null) }
    // Which sound the phone's tone picker is choosing: "task", "adhan" or "reminder".
    var picking by remember { mutableStateOf("task") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Fetches a chosen recording that is not on the phone yet.
    fun fetch(key: String) { if (key.startsWith("net:")) scope.launch { if (!Adhans.ensure(context.applicationContext, listOf(key))) AdhanJob.plan(context.applicationContext, true) } }
    DisposableEffect(Unit) { onDispose { Alarms.stopPreview() } }
    val tonePicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { res ->
        @Suppress("DEPRECATION")
        val uri = res.data?.getParcelableExtra<Uri>(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (res.resultCode != android.app.Activity.RESULT_OK || uri == null) return@rememberLauncherForActivityResult
        when (picking) {
            "adhan" -> { Alarms.setAdhan(context, uri.toString()); adhan = uri.toString() }
            "fajr" -> { Alarms.setFajr(context, uri.toString()); fajr = uri.toString() }
            "reminder" -> { Alarms.setReminder(context, uri.toString()); reminder = uri.toString() }
            else -> { Alarms.setSound(context, uri); taskSound = soundTitle(context) }
        }
    }
    fun pickTone(what: String, title: String, current: Uri?) {
        picking = what
        tonePicker.launch(Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALL)
            .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, title)
            .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current))
    }

    /** One row of sound choices: tap a chip to choose it, ▶ to listen. */
    @Composable fun SoundChoice(options: List<Alarms.Sound>, chosen: String, choose: (String) -> Unit, pickWhat: String, pickTitle: String) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o -> FilterChip(selected = chosen == o.key, onClick = { choose(o.key) }, label = { Text(o.name) }) }
            val own = options.none { it.key == chosen }
            FilterChip(selected = own, onClick = { pickTone(pickWhat, pickTitle, Alarms.uriOf(context, chosen)) },
                label = { Text(if (own) Alarms.soundName(context, chosen) else "نغمة من الجوال…") })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("المختار: ${Alarms.soundName(context, chosen)}")
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            if (playing == pickWhat) TextButton(onClick = { Alarms.stopPreview(); playing = null }) { Text("■ وقّف") }
            else TextButton(onClick = {
                scope.launch {
                    if (!chosen.startsWith("net:") || Adhans.ensure(context.applicationContext, listOf(chosen))) { Alarms.play(context, chosen); playing = pickWhat }
                }
            }) { Text("▶ اسمع") }
        }
        if (chosen.startsWith("net:")) {
            val p = Adhans.progress[chosen]
            when {
                p == -1 -> Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { Muted("ما نزل الأذان. بنجرّب لحالنا لما يرجع النت، ولحد ما ينزل بيرن صوت منبه الجوال.") }
                    TextButton(onClick = { fetch(chosen) }) { Text("جرّب كمان مرة") }
                }
                p != null -> Muted("عم ينزل الأذان: $p٪ (مرة وحدة بس)")
                Adhans.uri(context, chosen) != null -> Muted("نازل على الجوال ✓ بيشتغل بدون نت.")
                else -> Muted("بينزل مرة وحدة من النت (حوالي ٣ ميجا)، وبعدها بيشتغل بدون نت.")
            }
        }
    }

    Sheet("الإشعارات والأصوات", close) {
        Panel {
            SwitchRow("كل التنبيهات", s.notifyAll) { set("notifyAll", if (it) "1" else "0") }
            Muted(if (s.notifyAll) "إطفاؤها بيسكّت التطبيق كله (مهام وصلاة وملخصات) لحد ما ترجّعها." else "التطبيق ساكت هلأ: ولا منبه ولا إشعار.")
        }
        if (s.notifyAll) {
            Panel {
                Text("الصلاة", style = MaterialTheme.typography.titleMedium)
                val anyBefore = Prayer.keys.any { s.alarmBefore(it) > 0 }
                val anyAdhan = Prayer.keys.any { it != "sunrise" && s.alarmAtAdhan(it) }
                Muted(when {
                    anyBefore && anyAdhan -> "شغّالة: تذكير قبل الصلاة، والأذان مع وقتها."
                    anyAdhan -> "شغّال: الأذان مع وقت الصلاة."
                    anyBefore -> "شغّال: تذكير قبل الصلاة."
                    else -> "مطفّية كلها."
                })
                // One tap for the usual choice: a reminder 10 minutes before and the adhan, for the five prayers.
                Secondary("تشغيل للخمس صلوات: تذكير قبل ١٠ د + أذان", {
                    val o = JSONObject(s.prayerAlarms.toMap())
                    Prayer.keys.filter { it != "sunrise" }.forEach { o.put(it, "10,1") }
                    set("prayerAlarms", o.toString())
                    fetch(adhan); fetch(fajr)
                }, Modifier.fillMaxWidth())
                Secondary("لكل صلاة لحال (الأوقات والتذكير)", openPrayers, Modifier.fillMaxWidth())
                if (anyBefore || anyAdhan) TextButton(onClick = {
                    set("prayerAlarms", JSONObject(Prayer.keys.associateWith { "0,0" }).toString())
                }) { Text("إطفاء منبهات الصلاة كلها") }
                Text("صوت الأذان", style = MaterialTheme.typography.labelLarge)
                SoundChoice(Alarms.adhans, adhan, { Alarms.setAdhan(context, it); adhan = it; fetch(it) }, "adhan", "صوت الأذان")
                Text("صوت أذان الفجر", style = MaterialTheme.typography.labelLarge)
                SoundChoice(Alarms.fajrAdhans, fajr, { Alarms.setFajr(context, it); fajr = it; fetch(it) }, "fajr", "صوت أذان الفجر")
                Muted("الأذان بيرن مرة لآخره، وزر «إيقاف» بالإشعار بيوقفه.")
                Text("صوت التذكير قبل الصلاة", style = MaterialTheme.typography.labelLarge)
                SoundChoice(Alarms.reminders, reminder, { Alarms.setReminder(context, it); reminder = it }, "reminder", "صوت التذكير قبل الصلاة")
            }
            Panel {
                Text("المهام", style = MaterialTheme.typography.titleMedium)
                SwitchRow("المنبه عند انتهاء وبدء المهام", s.alarms) { set("alarms", if (it) "1" else "0") }
                if (s.alarms) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("الصوت: $taskSound", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = { pickTone("task", "صوت تنبيه المهام", Alarms.soundUri(context)) }) { Text("اختيار") }
                    }
                    Muted("بيرن ويرجّ لحد دقيقة ونص كحد أقصى، وبعدها بيطفي لحاله.")
                    Secondary("تجربة منبه المهام", test, Modifier.fillMaxWidth())
                }
            }
            Panel {
                Text("ملخصات وتذكيرات", style = MaterialTheme.typography.titleMedium)
                SwitchRow("إشعار الصبح بخطة اليوم", s.morningNote) { set("morningNote", if (it) "1" else "0") }
                SwitchRow("تذكير آخر كل فترة فيها مهام باقية", s.periodNote) { set("periodNote", if (it) "1" else "0") }
                SwitchRow("سؤال المسا «شو خلّصت اليوم؟»", s.eveningNote) { set("eveningNote", if (it) "1" else "0") }
                Muted("قبل نومك بساعة، بس إذا ضل مهام مش متعلّمة.")
                SwitchRow("تذكير التخطيط (الشهر، الأسبوع، بكرا)", s.planNotes) { set("planNotes", if (it) "1" else "0") }
                if (!s.prayerMode) Muted("إشعار الصبح وتذكير الفترات بيشتغلوا بطريقة «اليوم حسب الصلاة».")
            }
        }
        Panel {
            Text("الجوال", style = MaterialTheme.typography.titleMedium)
            if (!Alarms.canExact(context)) {
                Text("المنبه الدقيق غير مسموح، قد يتأخر الرنين.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge)
                Secondary("السماح بالمنبه الدقيق", {
                    if (Build.VERSION.SDK_INT >= 31) context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName)))
                }, Modifier.fillMaxWidth())
            }
            Secondary("إعدادات الإشعارات بالجوال", {
                context.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName))
            }, Modifier.fillMaxWidth())
            Secondary("استثناء من توفير البطارية", {
                context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }, Modifier.fillMaxWidth())
            Muted("تسجيلات الأذان من الحرم المكي (٢٠١٣)، من موقع archive.org.")
        }
    }
}
