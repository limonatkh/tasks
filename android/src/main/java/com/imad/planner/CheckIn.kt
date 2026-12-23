package com.imad.planner

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * «شو خلّصت اليوم؟»: today's open tasks in one list; tick what was done, one button saves them together.
 * [only] = the tasks a period's notification asked about (all of today's when they are no longer open).
 */
@Composable
fun CheckInSheet(s: Snapshot, only: Set<String>, close: () -> Unit, save: (List<String>) -> Unit) {
    val todays = todayTasks(s)
    val allOpen = todays.filter { it.open }
    val open = allOpen.filter { it.id in only }.ifEmpty { allOpen }
    val done = todays.count { it.done }
    val picked = remember { mutableStateListOf<String>() }
    val chosen = open.map { it.id }.filter { it in picked }
    Sheet("شو خلّصت اليوم؟", close) {
        if (open.isEmpty()) {
            NourNote(if (done > 0) NourMood.Happy else NourMood.Awake, if (done > 0) "كل مهام اليوم متعلّمة ✓" else "ما في مهام مفتوحة اليوم")
            return@Sheet
        }
        Muted("علّم اللي خلّصته، واكبس الزر مرة وحدة." + if (done > 0) " متعلّم من قبل: $done." else "")
        Panel {
            open.forEach { t ->
                val on = t.id in picked
                val flip = { if (on) picked.remove(t.id) else picked.add(t.id); Unit }
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = flip), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(checked = on, onCheckedChange = { flip() })
                    Column(Modifier.weight(1f)) {
                        Text(t.title, style = MaterialTheme.typography.bodyLarge)
                        Muted(listOfNotNull(Prayer.names[t.period].takeIf { s.settings.prayerMode }, durLabel(t.minutes)).joinToString(" · "))
                    }
                }
            }
        }
        Action(if (chosen.isEmpty()) "علّم مهمة بالأول" else "سجّل إني خلّصت ${DayTalk.tasks(chosen.size)}", { save(chosen) }, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty())
        Muted("اللي ما علّمته بضل مفتوح زي ما هو.")
    }
}
