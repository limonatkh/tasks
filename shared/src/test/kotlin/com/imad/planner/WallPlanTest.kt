package com.imad.planner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallPlanTest {
    private val periods = listOf(Period("fajr", "الفجر", 280, 700), Period("asr", "العصر", 865, 1007))
    private fun t(title: String, period: String = "", state: String = "planned", planned: Long = 0) =
        Task(title = title, minutes = 30, day = "2026-12-28", period = period, state = state, planned = planned)

    @Test fun groupedByPeriodInOrder() {
        val p = WallPlan.page(listOf(t("ب", "asr"), t("أ", "fajr", "done"), t("ج"), t("سكّرتها", "fajr", "skipped")), periods, 20)
        assertEquals(listOf("الفجر", "أ", "العصر", "ب", "خلال اليوم", "ج"), p.lines.map { it.text })
        assertEquals("خلّصت 1 من 3", p.summary)
        assertTrue(p.lines[1].done)
        assertEquals(0, p.more)
    }

    @Test fun byHoursHasNoHeads() {
        val p = WallPlan.page(listOf(t("ثاني", planned = 2000), t("أول", planned = 1000), t("بدون وقت")), emptyList(), 20)
        assertEquals(listOf("أول", "ثاني", "بدون وقت"), p.lines.map { it.text })
    }

    @Test fun tooLongDropsDoneFirstThenCuts() {
        val done = (1..6).map { t("خالص $it", "fajr", "done") }
        val open = (1..4).map { t("مفتوحة $it", "asr") }
        val a = WallPlan.page(done + open, periods, 6)
        assertEquals(5, a.lines.size); assertEquals(0, a.more); assertEquals("خلّصت 6 من 10", a.summary)
        val b = WallPlan.page(done + open, periods, 4)
        assertEquals(listOf("العصر", "مفتوحة 1", "مفتوحة 2"), b.lines.map { it.text }); assertEquals(2, b.more)
        // Never a period's name alone at the end.
        val c = WallPlan.page(listOf(t("أ", "fajr"), t("ب", "asr"), t("ج", "asr")), periods, 4)
        assertEquals(listOf("الفجر", "أ"), c.lines.map { it.text }); assertEquals(2, c.more)
    }

    @Test fun summaries() {
        assertEquals("ما في مهام اليوم", WallPlan.page(emptyList(), periods, 5).summary)
        assertEquals("خلصت مهام اليوم ✓", WallPlan.page(listOf(t("أ", "fajr", "done")), periods, 5).summary)
        assertEquals("مهمة وحدة", WallPlan.page(listOf(t("أ", "fajr")), periods, 5).summary)
    }
}
