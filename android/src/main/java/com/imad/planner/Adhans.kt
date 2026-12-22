package com.imad.planner

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Adhan recordings of the Makkah Haram, fetched once from archive.org (docs/SOUNDS.md) and then played without
 * internet. They are not in the APK: this repository is public and the recordings carry no licence to republish them.
 * Each file is checked against its known SHA-256, so what rings is exactly the recording that was chosen, whole.
 * It is saved among the phone's own alarm tones, where the system can read it to ring it.
 */
object Adhans {
    class Rec(val key: String, val name: String, val file: String, val url: String, val size: Long, val sha: String)

    const val MAKKAH = "net:makkah"
    const val MAKKAH_FAJR = "net:makkah-fajr"
    private const val AT = "https://archive.org/download"

    val all = listOf(
        Rec(MAKKAH, "الحرم المكي (الشيخ خوجة)", "adhan-makkah-khoja.mp3",
            "$AT/2913MakkahMaghribAdhanSheikhKhoja/2-9-13%20Makkah%20Maghrib%20Adhan%20Sheikh%20Khoja.mp3",
            2_494_936, "0ecbc89460daedcb219e00e85e51b78fe23ace9939970995140f026d8b5add69"),
        Rec("net:makkah-esam", "الحرم المكي (الشيخ عصام علي خان)", "adhan-makkah-esam.mp3",
            "$AT/3913MakkahDuhurAdhanBySheikhEsamAliKhan/3-9-13%20Makkah%20Duhur%20Adhan%20by%20Sheikh%20Esam%20Ali%20Khan.mp3",
            2_691_481, "9449c17e49b42a57bca6eb13ed3863f711a6c3c9f576e4d8cf19257e2b7a68b3"),
        Rec(MAKKAH_FAJR, "فجر الحرم المكي (الشيخ علي ملا)", "adhan-makkah-fajr-mullah.mp3",
            "$AT/MakkahFajrAdhan6913SheikhAliMullah/Makkah%20Fajr%20Adhan%206-9-13%20Sheikh%20Ali%20Mullah.mp3",
            2_911_537, "da68a48100834caa577eee544fd367380d1a74494c3f2fc23e2c3e3b2b67a9ec"),
    )

    /** Saving among the phone's tones without asking for a permission needs Android 10. */
    val supported get() = Build.VERSION.SDK_INT >= 29

    /** What the settings show while fetching: percent, or -1 when the last try failed. Absent = nothing going on. */
    val progress = mutableStateMapOf<String, Int>()
    private val lock = Mutex()
    private fun prefs(c: Context) = c.getSharedPreferences("adhans", Context.MODE_PRIVATE)

    /** The saved recording, or null when it was not fetched yet (or was deleted from the phone). */
    fun uri(context: Context, key: String): Uri? {
        val saved = prefs(context).getString(key, null)?.let(Uri::parse) ?: return null
        val there = runCatching { context.contentResolver.openFileDescriptor(saved, "r")?.use { it.statSize > 0 } }.getOrNull() == true
        return saved.takeIf { there }
    }

    /** Fetches what is missing of [keys]; true when all are on the phone. A cut download goes on where it stopped. */
    suspend fun ensure(context: Context, keys: Collection<String>): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            var ok = true
            for (r in all.filter { it.key in keys }) {
                if (uri(context, r.key) != null) { progress.remove(r.key); continue }
                if (Build.VERSION.SDK_INT < 29) { ok = false; continue }
                progress[r.key] = 0
                val saved = runCatching { save(context, r, fetch(context, r)) }.getOrNull()
                if (saved == null) { progress[r.key] = -1; ok = false }
                else { prefs(context).edit().putString(r.key, saved.toString()).apply(); progress.remove(r.key); Alarms.channels(context) }
            }
            ok
        }
    }

    private fun fetch(context: Context, r: Rec): File {
        val part = File(context.filesDir, r.file + ".part")
        var problem: Exception? = null
        for (attempt in 1..4) {
            if (part.length() > r.size) part.delete()
            if (part.length() < r.size) try { read(part, r) } catch (e: Exception) { problem = e; Thread.sleep(2_000L * attempt); continue }
            if (part.length() == r.size) {
                if (sha(part) == r.sha) return part
                part.delete()
            }
        }
        throw problem ?: IllegalStateException("not the expected recording")
    }

    private fun read(part: File, r: Rec) {
        val from = part.length()
        val c = (URL(r.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 30_000
            if (from > 0) setRequestProperty("Range", "bytes=$from-")
        }
        try {
            check(c.responseCode in 200..299) { "HTTP ${c.responseCode}" }
            val append = c.responseCode == 206
            var got = if (append) from else 0L
            java.io.FileOutputStream(part, append).use { out ->
                c.inputStream.use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); got += n
                        progress[r.key] = (got * 100 / r.size).toInt().coerceIn(0, 100)
                    }
                }
            }
        } finally { c.disconnect() }
    }

    private fun sha(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(32 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    @androidx.annotation.RequiresApi(29)
    private fun save(context: Context, r: Rec, f: File): Uri {
        val cr = context.contentResolver
        val row = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, r.file)
            put(MediaStore.Audio.Media.TITLE, "أذان " + r.name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Alarms/SmartLifePlanner")
            put(MediaStore.Audio.Media.IS_ALARM, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), row) ?: error("no place to save")
        try {
            (cr.openOutputStream(uri) ?: error("cannot write")).use { out -> f.inputStream().use { it.copyTo(out) } }
            cr.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { runCatching { cr.delete(uri, null, null) }; throw e }
        f.delete()
        return uri
    }
}
