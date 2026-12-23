package com.imad.planner

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Once a week the same file as «تصدير نسخة احتياطية» goes to Downloads/SmartLifePlanner, by itself. The last
 * [KEEP] stay; only files this app made here are ever removed. Needs Android 10 (no permission asked there).
 */
object AutoBackup {
    const val EVERY_DAYS = 7L
    const val KEEP = 4
    val supported get() = Build.VERSION.SDK_INT >= 29
    private val lock = Mutex()
    private fun prefs(c: Context) = c.getSharedPreferences("autoBackup", Context.MODE_PRIVATE)

    fun lastDay(context: Context): LocalDate? = prefs(context).getString("day", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Due when a week passed, and also when the clock was set back before the last one. */
    fun due(last: LocalDate?, today: LocalDate) = last == null || ChronoUnit.DAYS.between(last, today).let { it >= EVERY_DAYS || it < 0 }

    /** Which saved files go when a new one is added ([saved] oldest first). */
    fun tooOld(saved: List<String>) = saved.dropLast(KEEP)

    suspend fun ifDue(context: Context, repo: Repository): Boolean = lock.withLock {
        val today = Clock.today()
        if (Build.VERSION.SDK_INT < 29 || !due(lastDay(context), today)) return@withLock false
        // Nothing to keep yet (a fresh install must not push real copies out).
        if (repo.store.allTasks().isEmpty() && repo.store.allGoals().isEmpty()) return@withLock false
        val text = repo.backup()
        withContext(Dispatchers.IO) {
            val cr = context.contentResolver
            val uri = cr.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "planner-backup-$today.json")
                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/SmartLifePlanner")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }) ?: error("no place to save")
            try {
                (cr.openOutputStream(uri) ?: error("cannot write")).use { it.write(text.toByteArray()) }
                cr.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) { runCatching { cr.delete(uri, null, null) }; throw e }
            val saved = prefs(context).getString("files", "").orEmpty().split('\n').filter { it.isNotBlank() } + uri.toString()
            val old = tooOld(saved)
            old.forEach { runCatching { cr.delete(Uri.parse(it), null, null) } }
            prefs(context).edit().putString("day", today.toString()).putString("files", (saved - old.toSet()).joinToString("\n")).apply()
        }
        true
    }
}
