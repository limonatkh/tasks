package com.imad.planner

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Reads the day, the prayer period, the clock time and the length out of a task typed the way it is said:
 * «بكرا العصر اتصل بأحمد 20 دقيقة». What was understood is always shown before saving and can be turned off,
 * so when a word can also be part of the name («سورة الجمعة», «تمرين الظهر») it is left in the name.
 */
object QuickAdd {
    data class Parsed(
        /** The name without the words that were understood. */
        val title: String,
        val day: LocalDate? = null,
        val period: String? = null,
        /** Clock time (minute of day). */
        val minute: Int? = null,
        /** Length in minutes. */
        val minutes: Int? = null,
    ) {
        val found get() = day != null || period != null || minute != null || minutes != null

        /** «بكرا · العصر · 20 د» */
        fun label(today: LocalDate): String = listOfNotNull(
            day?.let {
                when (ChronoUnit.DAYS.between(today, it)) {
                    0L -> "اليوم"; 1L -> "بكرا"
                    else -> "${dayNames.getValue(it.dayOfWeek)} ${it.dayOfMonth}/${it.monthValue}"
                }
            },
            period?.let { Prayer.periodNames[it] }, minute?.let { "الساعة ${fmt12(it)}" }, minutes?.let { durLabel(it) },
        ).joinToString(" · ")
    }

    private val dayNames = mapOf(
        DayOfWeek.SATURDAY to "السبت", DayOfWeek.SUNDAY to "الأحد", DayOfWeek.MONDAY to "الاثنين", DayOfWeek.TUESDAY to "الثلاثاء",
        DayOfWeek.WEDNESDAY to "الأربعاء", DayOfWeek.THURSDAY to "الخميس", DayOfWeek.FRIDAY to "الجمعة",
    )

    /** Same letter for the ways it is written; no vowels, no punctuation at the ends. */
    internal fun norm(w: String): String = w.filter { it !in '\u064B'..'\u0652' && it != 'ـ' }
        .map { c -> when (c) { 'أ', 'إ', 'آ' -> 'ا'; 'ة' -> 'ه'; 'ى' -> 'ي'; else -> if (Character.isDigit(c)) '0' + Character.getNumericValue(c) else c } }
        .joinToString("").trim('،', ',', '.', '؛', ':', '!', '-', '(', ')')

    private fun set(s: String) = s.split(' ').toSet()
    private val tomorrow = set("بكرا بكره بكري غدا")
    private val weekdays = mapOf(
        "السبت" to DayOfWeek.SATURDAY, "الاحد" to DayOfWeek.SUNDAY, "الاثنين" to DayOfWeek.MONDAY, "الاتنين" to DayOfWeek.MONDAY, "التنين" to DayOfWeek.MONDAY,
        "الثلاثاء" to DayOfWeek.TUESDAY, "الثلاثا" to DayOfWeek.TUESDAY, "التلاتا" to DayOfWeek.TUESDAY, "التلات" to DayOfWeek.TUESDAY, "الثلاث" to DayOfWeek.TUESDAY,
        "الاربعاء" to DayOfWeek.WEDNESDAY, "الاربعا" to DayOfWeek.WEDNESDAY, "الاربع" to DayOfWeek.WEDNESDAY,
        "الخميس" to DayOfWeek.THURSDAY, "الجمعه" to DayOfWeek.FRIDAY,
    )
    private val periods = mapOf(
        "الفجر" to "fajr", "الصبح" to "fajr", "الصباح" to "fajr", "الظهر" to "dhuhr", "الضهر" to "dhuhr", "العصر" to "asr", "المغرب" to "maghrib",
        "العشا" to "isha", "العشاء" to "isha", "بالليل" to "isha", "المسا" to "isha", "المساء" to "isha",
    )
    /** After these, a day or a prayer is part of the name. */
    private val names = set("صلاه سوره خطبه اذان سنه سنن فرض ملخص اخبار تقرير خطه مهام كل تمرين تمارين عضلات عضله وجع الم تقويه اطاله اطالات مساج تحضير طبخ وجبه عمل اذكار ورد دوام")
    private val next = set("الجاي الجايه القادم القادمه")
    private val numbers = mapOf("خمس" to 5, "عشر" to 10, "تلت" to 20, "ثلث" to 20, "نص" to 30, "نصف" to 30, "ربع" to 15)
    private val minuteWords = set("دقيقه دقايق دقائق دقيقة د")
    private val hourWords = set("ساعات ساعه س")
    private val am = set("ص صباحا الصبح الفجر")
    private val pm = set("م مساء المسا بالليل العصر المغرب العشا العشاء")

    /**
     * [today] and [nowMinute] = now; [periodsToday] = today's periods. A period or time that is already over, typed
     * without a day, means tomorrow.
     */
    fun parse(text: String, today: LocalDate, nowMinute: Int, periodsToday: List<Period> = emptyList()): Parsed {
        val raw = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val w = raw.map(::norm)
        val used = BooleanArray(w.size)
        fun at(i: Int) = w.getOrNull(i) ?: ""
        fun free(i: Int, n: Int = 1) = (i until i + n).all { it in w.indices && !used[it] }
        fun use(i: Int, n: Int = 1) { for (k in i until i + n) used[k] = true }
        fun num(s: String) = s.toIntOrNull()
        var day: LocalDate? = null; var period: String? = null; var minute: Int? = null; var minutes: Int? = null

        // Length: «20 دقيقة», «ساعة ونص», «نص ساعة», «ساعتين», «3 ساعات»; «ساعة» alone only as the last word («مشي ساعة»).
        for (i in w.indices) {
            if (minutes != null) break
            val n = num(at(i))
            var len = 0; var m = 0
            if (n != null && n > 0 && at(i + 1) in minuteWords && at(i - 1) != "الساعه") { m = n; len = 2 }
            else if (n != null && n in 1..24 && at(i + 1) in hourWords && at(i - 1) != "الساعه") { m = n * 60; len = 2 }
            else if (at(i) in setOf("نص", "نصف", "ربع", "ثلث", "تلت") && at(i + 1) == "ساعه") { m = numbers.getValue(at(i)); len = 2 }
            else if (at(i) == "ساعتين") { m = 120; len = 1 }
            else if (at(i) == "ساعه" && (at(i + 1) in setOf("ونص", "ونصف", "وربع", "وثلث", "وتلت") || at(i + 1) == "الا" || at(i - 1) in setOf("لمده", "مده") ||
                    (i == w.lastIndex && i > 0 && at(i - 1) !in set("شراء اشتري تصليح صلح بطاريه جيب")))) { m = 60; len = 1 }
            if (len == 0) continue
            if (m >= 60) {
                val a = at(i + len)
                if (a.startsWith("و") && a.drop(1) in numbers) { m += numbers.getValue(a.drop(1)); len++ }
                else if (a == "الا" && at(i + len + 1) in numbers) { m -= numbers.getValue(at(i + len + 1)); len += 2 }
            }
            if (m !in 1..1440) continue
            minutes = m; use(i, len)
            if (i > 0 && at(i - 1) in setOf("لمده", "مده")) use(i - 1)
        }

        // Clock: «الساعة 5», «الساعة 5 ونص», «الساعة 7:30 الصبح», «17:30».
        for (i in w.indices) {
            if (minute != null || used[i]) continue
            val word = at(i) in setOf("الساعه", "عالساعه", "ساعه")
            val k = if (word) i + 1 else i
            if (!free(k)) continue
            val hm = Regex("(\\d{1,2}):(\\d{2})").matchEntire(at(k))
            var h: Int; var mm = 0
            if (hm != null) { h = hm.groupValues[1].toInt(); mm = hm.groupValues[2].toInt() }
            else if (word && at(i) != "ساعه") h = num(at(k)) ?: continue
            else continue
            if (h !in 0..23 || mm !in 0..59) continue
            var end = k + 1
            var back = 0
            if (hm == null) {
                val a = at(end)
                if (free(end) && a.startsWith("و") && a.drop(1) in numbers) { mm = numbers.getValue(a.drop(1)); end++ }
                else if (free(end, 2) && a == "الا" && at(end + 1) in numbers) { back = numbers.getValue(at(end + 1)); end += 2 }
            }
            val mark = at(end).takeIf { free(end) }
            when {
                h > 12 || h == 0 -> {}
                mark != null && mark in am -> { h %= 12; end++ }
                mark != null && (mark == "الظهر" || mark == "الضهر") -> { if (h in 1..4) h += 12; end++ }
                mark != null && mark in pm -> { h = h % 12 + 12; end++ }
                h in 1..6 -> h += 12
            }
            val t = h * 60 + mm - back
            if (t !in 0..1439) continue
            minute = t
            val from = if (word && i > 0 && at(i - 1) in setOf("ع", "علي", "تمام")) i - 1 else i
            use(from, end - from)
        }

        // Day.
        for (i in w.indices) {
            if (day != null || used[i] || at(i - 1) in names) continue
            val a = at(i)
            val afterWord = a == "بعد"
            when {
                afterWord && free(i, 2) && (at(i + 1) in tomorrow || at(i + 1) == "غد") -> { day = today.plusDays(2); use(i, 2) }
                afterWord && free(i, 2) && at(i + 1) == "يومين" -> { day = today.plusDays(2); use(i, 2) }
                afterWord && free(i, 2) && at(i + 1) == "اسبوع" -> { day = today.plusDays(7); use(i, 2) }
                afterWord && free(i, 3) && num(at(i + 1)) in 1..60 && at(i + 2) in setOf("ايام", "يوم") -> { day = today.plusDays(num(at(i + 1))!!.toLong()); use(i, 3) }
                a in tomorrow -> { day = today.plusDays(1); use(i) }
                a == "اليوم" -> { day = today; use(i) }
                a == "الليله" -> { day = today; period = "isha"; use(i) }
                a in weekdays -> {
                    val d = weekdays.getValue(a)
                    var n = (d.value - today.dayOfWeek.value + 7) % 7
                    if (n == 0) n = 7
                    day = today.plusDays(n.toLong())
                    val from = if (at(i - 1) == "يوم" && free(i - 1)) { if (at(i - 2) in names) { day = null; continue }; i - 1 } else i
                    use(from, i - from + 1)
                    if (free(i + 1) && at(i + 1) in next) use(i + 1)
                }
            }
        }

        // Period: only when no clock time says it better.
        if (minute == null && period == null) for (i in w.indices) {
            val a = at(i)
            val key = periods[if (a.startsWith("عال")) a.drop(1) else a] ?: continue
            if (used[i]) continue
            val before = at(i - 1).takeIf { free(i - 1) && it in setOf("بعد", "قبل", "وقت", "ع", "علي", "فتره", "بفتره") }
            if (at(if (before != null) i - 2 else i - 1) in names) continue
            val order = Prayer.keys
            val k = if (before == "قبل") order.getOrNull(order.indexOf(key) - 1) ?: continue else key
            period = k
            if (before != null) use(i - 1, 2) else use(i)
            break
        }

        val title = raw.filterIndexed { i, _ -> !used[i] }.joinToString(" ").trim(' ', '،', ',', '-')
        // Nothing left to call the task: the words were its name.
        if (title.isEmpty()) return Parsed(text.trim())
        if (day == null) {
            val over = period?.let { p -> periodsToday.firstOrNull { it.key == p }?.let { it.end <= nowMinute } } ?: false
            if (over || minute?.let { it <= nowMinute } == true) day = today.plusDays(1)
        }
        return Parsed(title, day, period, minute, minutes)
    }
}
