package com.imad.planner

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.launch

/** Home-screen widget: the current prayer period and its open tasks, each with a start and a done button. */
class PlannerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        Alarms.scope.launch {
            try { Repository.get(context).refreshWidget() } finally { pending.finish() }
        }
    }

    companion object {
        const val FIRST_ID = 9000
        private val dones = listOf(R.id.done0, R.id.done1, R.id.done2, R.id.done3)
        private val rows = listOf(
            Triple(R.id.row0, R.id.name0, R.id.start0), Triple(R.id.row1, R.id.name1, R.id.start1),
            Triple(R.id.row2, R.id.name2, R.id.start2), Triple(R.id.row3, R.id.name3, R.id.start3),
        )

        fun update(context: Context, todays: List<Task>, s: Settings) {
            Wall.request(context) // the wallpaper shows the same tasks
            val manager = AppWidgetManager.getInstance(context)
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, PlannerWidget::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, views(context, todays, s))
        }

        /** What the widget shows (also drawn inside the app when checking it on the emulator). */
        fun views(context: Context, todays: List<Task>, s: Settings): RemoteViews {
            val now = System.currentTimeMillis()
            val minute = Clock.minuteOfDay(now)
            val today = Clock.today()
            val v = RemoteViews(context.packageName, R.layout.widget)
            v.setOnClickPendingIntent(R.id.root, Alarms.openApp(context))
            val running = todays.firstOrNull { it.running }
            val list: List<Task>
            if (s.prayerMode) {
                val key = s.periodAt(today, minute)
                v.setTextViewText(R.id.title, "فترة ${Prayer.names[key]}")
                list = todays.filter { it.open && it.period == key }.sortedBy { if (it.running) 0L else if (it.planned == 0L) Long.MAX_VALUE else it.planned }
            } else {
                v.setTextViewText(R.id.title, "مهام اليوم")
                list = todays.filter { it.open }.sortedBy { if (it.planned == 0L) Long.MAX_VALUE else it.planned }
            }
            v.setTextViewText(R.id.sub, when {
                s.isNight(minute) -> "وقت النوم"
                running != null -> "شغّالة: ${running.title}"
                list.isEmpty() && s.prayerMode -> s.periodAt(today, minute).let { key ->
                    DayTalk.period(Prayer.names[key] ?: "", todays.filter { it.period == key && it.state != "skipped" }).title
                }
                list.isEmpty() -> if (todays.any { it.done }) "خلصت مهام اليوم ✓" else "ما في مهام اليوم"
                else -> "باقي ${DayTalk.tasks(list.size)}"
            })
            rows.forEachIndexed { i, (row, name, start) ->
                val t = list.getOrNull(i)
                if (t == null || s.isNight(minute)) { v.setViewVisibility(row, View.GONE); return@forEachIndexed }
                v.setViewVisibility(row, View.VISIBLE)
                v.setTextViewText(name, (if (t.running) "▶ " else "") + t.title + " · " + durLabel(t.minutes))
                v.setViewVisibility(start, if (t.running) View.GONE else View.VISIBLE)
                v.setOnClickPendingIntent(start, ActionReceiver.intent(context, ActionReceiver.START, t.id, FIRST_ID + i))
                v.setOnClickPendingIntent(dones[i], ActionReceiver.intent(context, ActionReceiver.DONE, t.id, FIRST_ID + i))
            }
            return v
        }
    }
}
