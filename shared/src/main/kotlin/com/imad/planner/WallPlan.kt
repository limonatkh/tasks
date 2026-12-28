package com.imad.planner

/** What the phone wallpaper says: today's tasks by prayer period, cut to the lines that fit. */
object WallPlan {
    /** A period's name ([head]) or a task. */
    data class Line(val text: String, val head: Boolean = false, val done: Boolean = false, val minutes: Int = 0, val at: Int = -1)
    /** [more] = open tasks that did not fit. */
    data class Page(val total: Int, val done: Int, val lines: List<Line>, val more: Int = 0) {
        val summary: String get() = when {
            total == 0 -> "ما في مهام اليوم"
            done == total -> "خلصت مهام اليوم ✓"
            done == 0 -> DayTalk.tasks(total)
            else -> "خلّصت $done من $total"
        }
    }

    /** [periods] = today's periods, empty when the day goes by hours. Tasks closed undone are left out. */
    fun page(todays: List<Task>, periods: List<Period>, max: Int): Page {
        val list = todays.filter { it.state != "skipped" }.sortedBy { if (it.planned == 0L) Long.MAX_VALUE else it.planned }
        fun lines(l: List<Task>): List<Line> {
            fun line(t: Task) = Line(t.title, done = t.done, minutes = t.minutes, at = if (t.pinned && t.planned > 0) Clock.minuteOfDay(t.planned) else -1)
            if (periods.isEmpty()) return l.map(::line)
            val known = periods.map { it.key }.toSet()
            return periods.flatMap { p -> l.filter { it.period == p.key }.let { g -> if (g.isEmpty()) emptyList() else listOf(Line(p.name, head = true)) + g.map(::line) } } +
                l.filter { it.period !in known }.let { g -> if (g.isEmpty()) emptyList() else listOf(Line("خلال اليوم", head = true)) + g.map(::line) }
        }
        val done = list.count { it.done }
        val all = lines(list)
        if (all.size <= max) return Page(list.size, done, all)
        // Too long: first without what is done (the summary still counts it), then cut.
        val open = list.filter { !it.done }
        val left = lines(open)
        if (left.size <= max) return Page(list.size, done, left)
        val cut = left.take((max - 1).coerceAtLeast(0)).dropLastWhile { it.head }
        return Page(list.size, done, cut, open.size - cut.count { !it.head })
    }
}
