package com.imad.planner

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Prayer times from the internet (api.aladhan.com, free, no key), so nobody has to photograph a sheet each month.
 * - Place: Gaza ([Prayer.LAT], [Prayer.LON]), time zone Asia/Gaza (summer time handled by the service).
 * - Method 5 (Egyptian General Authority: fajr 19.5°, isha 17.5°), Shafi'i asr: the same rules as the app's own
 *   calculation.
 * - Calibration: the first time, the service's times are compared with the sheet days the user already saved, and the
 *   average difference per prayer is kept ([calibrate]), so the times keep matching the local sheet.
 */
object PrayerOnline {
    private val dmy = DateTimeFormatter.ofPattern("dd-MM-yyyy")
    val keys = listOf("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha")

    fun url(month: YearMonth): String =
        "https://api.aladhan.com/v1/calendar/${month.year}/${month.monthValue}?latitude=${Prayer.LAT}&longitude=${Prayer.LON}" +
            "&method=5&school=0&timezonestring=Asia%2FGaza"

    /** The service's answer for one month → one [PrayerDay] per day ("HH:mm (EET)" → minutes). */
    fun parse(json: String): List<PrayerDay> {
        val root = JSONObject(json)
        require(root.optInt("code") == 200) { "رد غير متوقع من خدمة المواقيت" }
        val a = root.getJSONArray("data")
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val t = o.getJSONObject("timings")
            fun m(k: String) = Prayer.hm(t.getString(k).substringBefore(' ').trim())
            val date = runCatching { LocalDate.parse(o.getJSONObject("date").getJSONObject("gregorian").getString("date"), dmy) }.getOrNull()
                ?: return@mapNotNull null
            PrayerDay(date, m("Fajr") ?: return@mapNotNull null, m("Sunrise") ?: return@mapNotNull null, m("Dhuhr") ?: return@mapNotNull null,
                m("Asr") ?: return@mapNotNull null, m("Maghrib") ?: return@mapNotNull null, m("Isha") ?: return@mapNotNull null, source = "online")
        }
    }

    /** Downloads one month (blocking; call off the main thread). */
    fun fetch(month: YearMonth): List<PrayerDay> {
        val c = (URL(url(month)).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = c.responseCode
            check(code == 200) { "خدمة المواقيت ردّت برقم $code" }
            return parse(c.inputStream.bufferedReader(Charsets.UTF_8).readText())
        } finally { c.disconnect() }
    }

    /**
     * Minutes to add to the service's times so they match the user's own sheet: the average difference on the days
     * both have, per prayer. Differences over 30 minutes (a typo, or a different summer-time rule) are left out.
     */
    fun calibrate(online: List<PrayerDay>, sheet: List<PrayerDay>): Map<String, Int> {
        val both = online.mapNotNull { o -> sheet.firstOrNull { it.date == o.date }?.let { o to it } }
        if (both.isEmpty()) return emptyMap()
        return keys.associateWith { k ->
            val diffs = both.map { (o, s) -> s.at(k) - o.at(k) }.filter { abs(it) <= 30 }
            if (diffs.isEmpty()) 0 else diffs.average().roundToInt()
        }.filterValues { it != 0 }
    }

    fun apply(days: List<PrayerDay>, cal: Map<String, Int>): List<PrayerDay> = days.map { d ->
        fun c(k: String) = d.at(k) + (cal[k] ?: 0)
        d.copy(fajr = c("fajr"), sunrise = c("sunrise"), dhuhr = c("dhuhr"), asr = c("asr"), maghrib = c("maghrib"), isha = c("isha"))
    }

    fun encodeCal(cal: Map<String, Int>): String = JSONObject(cal as Map<*, *>).toString()
    fun decodeCal(text: String?): Map<String, Int>? = text?.let { t ->
        runCatching { JSONObject(t).let { o -> o.keys().asSequence().associateWith { o.getInt(it) } } }.getOrNull()
    }
}
