package com.imad.planner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.LocalDate

class QuickAddTest {
    /** A Monday. */
    private val today = LocalDate.of(2026, 12, 28)
    private val periods = listOf(Period("fajr", "", 280, 700), Period("dhuhr", "", 700, 865), Period("asr", "", 865, 1007), Period("maghrib", "", 1007, 1085), Period("isha", "", 1085, 1380))
    private fun p(text: String, now: Int = 600) = QuickAdd.parse(text, today, now, periods)
    private fun check(text: String, title: String, day: Int? = null, period: String? = null, minute: Int? = null, minutes: Int? = null, now: Int = 600) =
        assertEquals(text, QuickAdd.Parsed(title, day?.let { today.plusDays(it.toLong()) }, period, minute, minutes), p(text, now))

    @Test fun dayPeriodAndLength() {
        check("بكرا العصر اتصل بأحمد 20 دقيقة", "اتصل بأحمد", 1, "asr", minutes = 20)
        check("اتصل بأحمد بكرة بعد المغرب", "اتصل بأحمد", 1, "maghrib")
        check("قراءة كتاب ٣٠ دقيقة", "قراءة كتاب", minutes = 30)
        check("بعد بكرا الصبح مراجعة", "مراجعة", 2, "fajr")
        check("مراجعة قبل العصر", "مراجعة", period = "dhuhr")
        check("الليلة كتابة المقال", "كتابة المقال", 0, "isha")
        check("بعد 3 أيام دفع الفاتورة", "دفع الفاتورة", 3)
    }

    @Test fun weekdays() {
        check("يوم الخميس زيارة خالي", "زيارة خالي", 3)
        check("زيارة خالي الجمعة الجاي", "زيارة خالي", 4)
        check("الأربعا الظهر سوق", "سوق", 2, "dhuhr")
        check("الاثنين اجتماع", "اجتماع", 7)
    }

    @Test fun clockTimes() {
        check("بكرا الساعة 5 موعد الدكتور", "موعد الدكتور", 1, minute = 17 * 60)
        check("موعد الدكتور الساعة 7:30 الصبح بكرا", "موعد الدكتور", 1, minute = 7 * 60 + 30)
        check("اجتماع الساعة ٤ ونص", "اجتماع", minute = 16 * 60 + 30)
        check("اجتماع الساعة 5 إلا ربع العصر", "اجتماع", minute = 16 * 60 + 45)
        check("اجتماع 17:30 ساعة", "اجتماع", minute = 17 * 60 + 30, minutes = 60)
        check("الساعة 9 بالليل فيلم", "فيلم", minute = 21 * 60)
        check("الساعة 1 الظهر غدا", "الساعة 1 الظهر غدا")
    }

    @Test fun lengths() {
        check("مشي ساعة", "مشي", minutes = 60)
        check("مشي ساعة ونص", "مشي", minutes = 90)
        check("نص ساعة تأمل", "تأمل", minutes = 30)
        check("تصميم 3 ساعات", "تصميم", minutes = 180)
        check("تصميم لمدة ساعتين", "تصميم", minutes = 120)
        check("مونتاج ساعة إلا ربع", "مونتاج", minutes = 45)
    }

    @Test fun wordsThatBelongToTheName() {
        for (t in listOf("سورة الجمعة", "خطبة الجمعة", "صلاة العصر", "تمرين الظهر", "شراء ساعة", "مهام اليوم", "بكرا", "قراءة كتاب", "أذكار الصباح", "تحضير العشا", "")) {
            assertFalse(t, p(t).found); assertEquals(t, p(t).title)
        }
        check("بكرا صلاة العصر بالمسجد", "صلاة العصر بالمسجد", 1)
        check("سورة الكهف يوم الجمعة", "سورة الكهف", 4)
    }

    @Test fun whatIsOverMeansTomorrow() {
        check("اتصل بأحمد الظهر", "اتصل بأحمد", 1, "dhuhr", now = 900)
        check("اتصل بأحمد العصر", "اتصل بأحمد", null, "asr", now = 900)
        check("اتصل الساعة 2", "اتصل", 1, minute = 840, now = 900)
        check("اليوم الظهر اتصل", "اتصل", 0, "dhuhr", now = 900)
    }

    @Test fun label() {
        assertEquals("بكرا · العصر · 20 د", p("بكرا العصر اتصل بأحمد 20 دقيقة").label(today))
        assertEquals("الخميس 31/12", p("الخميس زيارة").label(today))
    }
}
