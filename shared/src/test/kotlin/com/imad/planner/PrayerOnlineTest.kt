package com.imad.planner

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Reading the prayer-times service's answer, and matching it to the user's own sheet. */
class PrayerOnlineTest {
    // Shape of api.aladhan.com/v1/calendar (trimmed): times carry the zone name after a space.
    private val sample = """
        {"code":200,"status":"OK","data":[
          {"timings":{"Fajr":"04:50 (EET)","Sunrise":"06:23 (EET)","Dhuhr":"11:31 (EET)","Asr":"14:20 (EET)","Sunset":"16:39 (EET)","Maghrib":"16:39 (EET)","Isha":"18:02 (EET)"},
           "date":{"gregorian":{"date":"01-12-2026"}}},
          {"timings":{"Fajr":"04:51 (EET)","Sunrise":"06:24 (EET)","Dhuhr":"11:31 (EET)","Asr":"14:20 (EET)","Sunset":"16:39 (EET)","Maghrib":"16:39 (EET)","Isha":"18:02 (EET)"},
           "date":{"gregorian":{"date":"02-12-2026"}}}
        ]}
    """.trimIndent()

    @Test fun readsTheServiceAnswer() {
        val days = PrayerOnline.parse(sample)
        assertEquals(2, days.size)
        val d = days[0]
        assertEquals(LocalDate.of(2026, 12, 1), d.date)
        assertEquals(4 * 60 + 50, d.fajr)
        assertEquals(11 * 60 + 31, d.dhuhr)
        assertEquals(16 * 60 + 39, d.maghrib)
        assertEquals(18 * 60 + 2, d.isha)
    }

    @Test fun learnsHowTheLocalSheetDiffers() {
        val online = PrayerOnline.parse(sample)
        // The local sheet: maghrib 3 minutes later, isha 2 later, one typo (2 hours) that must be ignored.
        val sheet = online.map { it.copy(maghrib = it.maghrib + 3, isha = it.isha + 2, source = "table") }
            .mapIndexed { i, d -> if (i == 1) d.copy(asr = d.asr + 120) else d }
        val cal = PrayerOnline.calibrate(online, sheet)
        assertEquals(mapOf("maghrib" to 3, "isha" to 2), cal)
        val fixed = PrayerOnline.apply(online, cal)
        assertEquals(online[0].maghrib + 3, fixed[0].maghrib)
        assertEquals(PrayerOnline.decodeCal(PrayerOnline.encodeCal(cal)), cal)
    }

    @Test fun asksForGazaWithTheSameRules() {
        val u = PrayerOnline.url(YearMonth.of(2027, 1))
        assert(u.contains("/calendar/2027/1?") && u.contains("method=5") && u.contains("school=0") && u.contains("Asia%2FGaza"))
    }
}
