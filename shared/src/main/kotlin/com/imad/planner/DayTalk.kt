package com.imad.planner

/** What the app says about a part of the day: only what was really recorded, never "finished" when nothing was. */
object DayTalk {
    data class Say(val finished: Boolean, val title: String)

    /** [list] = the period's tasks without the ones closed undone. Said when none of them can be started now. */
    fun period(name: String, list: List<Task>): Say {
        val done = list.count { it.done }
        return when {
            list.isEmpty() -> Say(false, "ما في مهام بفترة $name")
            done == list.size -> Say(true, "خلصت مهام $name ✓")
            done == 0 -> Say(false, "لسا ما تعلّم إشي بفترة $name")
            else -> Say(false, "خلّصت $done من ${list.size} بفترة $name")
        }
    }

    /** Open tasks of the periods before [nowKey]: done and not marked, or not done. The user is asked, not told. */
    fun waiting(todays: List<Task>, periods: List<Period>, nowKey: String): List<Task> {
        val before = periods.takeWhile { it.key != nowKey }.map { it.key }.toSet()
        return if (periods.none { it.key == nowKey }) emptyList() else todays.filter { it.open && !it.running && it.period in before }
    }

    fun tasks(n: Int): String = when {
        n == 1 -> "مهمة وحدة"
        n == 2 -> "مهمتين"
        n in 3..10 -> "$n مهام"
        else -> "$n مهمة"
    }
}
