package com.imad.planner

import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.util.DisplayMetrics
import android.view.Display
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate

/**
 * The phone's wallpaper with today's tasks, off until the user chooses a screen. Kept on this phone only.
 * It is changed while the app is not on screen (after leaving it, from the widget and notifications, on a new day and
 * after the hourly sync). A wallpaper the user put meanwhile is never covered: that screen is switched off instead.
 */
object Wall {
    const val HOME = 1
    const val LOCK = 2
    private val screens = listOf(HOME to WallpaperManager.FLAG_SYSTEM, LOCK to WallpaperManager.FLAG_LOCK)
    private val lock = Mutex()
    private var job: Job? = null
    /** The app is on screen: the change waits until it is left (nobody sees the wallpaper before that). */
    @Volatile var inApp = false
    /** Goes up when something here changed (settings screen). */
    val changes = mutableIntStateOf(0)

    private fun prefs(c: Context) = c.getSharedPreferences("wall", Context.MODE_PRIVATE)
    fun where(c: Context) = prefs(c).getInt("where", 0)
    /** Screens switched off because the user put another wallpaper there. */
    fun stopped(c: Context) = prefs(c).getInt("stopped", 0)
    fun hasPhoto(c: Context) = prefs(c).getBoolean("photo", false) && photo(c).exists()
    fun error(c: Context) = prefs(c).getString("error", "").orEmpty()
    fun allowed(c: Context) = WallpaperManager.getInstance(c).let { it.isWallpaperSupported && it.isSetWallpaperAllowed }
    private fun photo(c: Context) = File(c.filesDir, "wall_photo.jpg")
    private fun held(c: Context, screen: Int) = prefs(c).getInt("id$screen", 0)

    fun choose(c: Context, where: Int) {
        prefs(c).edit().putInt("where", where).putInt("stopped", stopped(c) and where.inv()).putString("error", "").apply()
        SyncJob.plan(c); changes.intValue++
    }

    /** The app's colours behind the tasks ([uri] null) or a copy of a picture of the user's. */
    suspend fun background(c: Context, uri: Uri?): Boolean = withContext(Dispatchers.IO) {
        val ok = if (uri == null) true else runCatching {
            val (w, h) = size(c)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
            val turn = runCatching { c.contentResolver.openInputStream(uri)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)
            var b = c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }!!
            val deg = when (turn) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
            if (deg != 0f) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(deg) }, true)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val k = maxOf(w / b.width.toFloat(), h / b.height.toFloat())
            val bw = b.width * k; val bh = b.height * k
            Canvas(out).drawBitmap(b, null, RectF((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            val tmp = File(c.filesDir, "wall_photo.tmp")
            tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            check(tmp.renameTo(photo(c)))
        }.isSuccess
        if (ok) { prefs(c).edit().putBoolean("photo", uri != null).putLong("photoAt", System.currentTimeMillis()).apply(); withContext(Dispatchers.Main) { changes.intValue++ } }
        ok
    }

    // ---------------- When ----------------

    /** The tasks may have changed. */
    fun request(context: Context) {
        val c = context.applicationContext
        if (inApp || !busy(c)) return
        synchronized(this) {
            job?.cancel()
            job = Alarms.scope.launch { delay(1_200); runCatching { sync(c) } }
        }
    }

    /** The same, waited for: from a receiver or a job, whose process may be stopped right after. */
    suspend fun settle(context: Context) {
        val c = context.applicationContext
        if (inApp || !busy(c)) return
        synchronized(this) { job?.cancel(); job = null }
        withTimeoutOrNull(7_000) { runCatching { sync(c) } }
    }

    private fun busy(c: Context) = where(c) != 0 || screens.any { held(c, it.first) != 0 }

    /** Makes the two screens what the user chose. Does nothing when they already are. */
    private suspend fun sync(c: Context) = lock.withLock { withContext(Dispatchers.IO) {
        val wm = WallpaperManager.getInstance(c)
        val (w, h) = size(c)
        val sig = signature(c, w, h)
        var picture: Bitmap? = null
        var changed = false
        for ((screen, flag) in screens) {
            val held = held(c, screen)
            val ours = held != 0 && wm.getWallpaperId(flag) == held
            val p = prefs(c)
            if (where(c) and screen == 0) {
                if (held == 0) continue
                if (ours) runCatching { wm.clear(flag) }
                p.edit().putInt("id$screen", 0).remove("sig$screen").apply(); changed = true
                continue
            }
            if (held != 0 && !ours) {
                p.edit().putInt("where", where(c) and screen.inv()).putInt("stopped", stopped(c) or screen).putInt("id$screen", 0).remove("sig$screen").apply()
                changed = true
                continue
            }
            if (ours && p.getString("sig$screen", null) == sig) continue
            val r = runCatching {
                val b = picture ?: draw(c, w, h).also { picture = it }
                wm.setBitmap(b, null, false, flag).also { check(it != 0) { "الجوال رفض الخلفية" } }
            }
            r.onSuccess { p.edit().putInt("id$screen", it).putString("sig$screen", sig).putString("error", "").apply() }
                .onFailure { p.edit().putString("error", it.message ?: it.javaClass.simpleName).apply() }
            android.util.Log.i("Wall", "screen=$screen ok=${r.isSuccess}")
            changed = true
        }
        if (changed) withContext(Dispatchers.Main) { changes.intValue++ }
        SyncJob.plan(c)
    } }

    // ---------------- What ----------------

    private suspend fun data(c: Context): Pair<List<Task>, Settings> {
        val store = Repository.get(c).store
        return store.tasksOn(Clock.today().toString()) to Settings.from(Settings.KEYS.mapNotNull { k -> store.meta(k)?.let { k to it } }.toMap())
    }

    private fun periods(s: Settings, day: LocalDate) = if (s.prayerMode) s.periodsOn(day) else emptyList()

    private suspend fun signature(c: Context, w: Int, h: Int): String {
        val (tasks, s) = data(c)
        val day = Clock.today()
        return "1|$day|$w|$h|${hasPhoto(c)}|${prefs(c).getLong("photoAt", 0)}|" + WallPlan.page(tasks, periods(s, day), 200)
    }

    private fun size(c: Context): Pair<Int, Int> {
        val m = DisplayMetrics()
        @Suppress("DEPRECATION")
        c.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m)
        return minOf(m.widthPixels, m.heightPixels) to maxOf(m.widthPixels, m.heightPixels)
    }

    /** A small one for the settings screen. */
    suspend fun preview(c: Context): Bitmap = withContext(Dispatchers.Default) { val (w, h) = size(c); draw(c, 540, 540 * h / w) }

    private suspend fun draw(c: Context, w: Int, h: Int): Bitmap {
        val (tasks, s) = data(c)
        val day = Clock.today()
        val u = w / 1080f
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val own = if (hasPhoto(c)) BitmapFactory.decodeFile(photo(c).path) else null
        if (own != null) cv.drawBitmap(own, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), fill)
        else {
            fill.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF2B4FCB.toInt(), 0xFF141F55.toInt(), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fill); fill.shader = null
            // The day's arc, as on the Today screen.
            val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 12 * u; strokeCap = Paint.Cap.ROUND; color = 0x33FFFFFF }
            cv.drawPath(Path().apply { moveTo(90 * u, h * .335f); quadTo(w / 2f, h * .255f, w - 90 * u, h * .335f) }, arc)
        }
        // Between the lock screen's clock and its shortcuts.
        val left = 56 * u; val right = w - 56 * u; val top = h * .36f; val bottom = h * .845f
        val pad = 44 * u; val head = 168 * u; val row = 78 * u
        val fit = ((bottom - top - head - pad) / row).toInt().coerceAtLeast(3)
        val page = WallPlan.page(tasks, periods(s, day), fit)
        val rows = page.lines.size + if (page.more > 0) 1 else 0
        val panel = RectF(left, top, right, top + head + (if (rows == 0) 0f else rows * row) + pad * .7f)
        fill.color = if (own != null) 0xB30D1538.toInt() else 0x33000000
        cv.drawRoundRect(panel, 48 * u, 48 * u, fill)

        val bold = ResourcesCompat.getFont(c, R.font.baloo_bold) ?: Typeface.DEFAULT_BOLD
        val body = ResourcesCompat.getFont(c, R.font.plex_regular) ?: Typeface.DEFAULT
        val semi = ResourcesCompat.getFont(c, R.font.plex_semibold) ?: Typeface.DEFAULT_BOLD
        fun paint(size: Float, color: Int, face: Typeface) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * u; this.color = color; typeface = face }
        /** One line between [x0] and [x1], centred on [y]; [end] puts it on the left side. */
        fun text(t: String, p: TextPaint, x0: Float, x1: Float, y: Float, end: Boolean = false) {
            val l = StaticLayout.Builder.obtain(t, 0, t.length, p, (x1 - x0).toInt().coerceAtLeast(1))
                .setTextDirection(TextDirectionHeuristics.RTL).setAlignment(if (end) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
                .setMaxLines(1).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
            cv.save(); cv.translate(x0, y - l.height / 2f); l.draw(cv); cv.restore()
        }
        val x0 = left + pad; val x1 = right - pad
        text("مهام اليوم", paint(58f, 0xFFFFFFFF.toInt(), bold), x0, x1, top + 62 * u)
        text(dayLabel(day), paint(34f, 0xCCFFFFFF.toInt(), body), x0, x1, top + 122 * u)
        text(page.summary, paint(36f, 0xFFFFD25A.toInt(), semi), x0, x0 + (x1 - x0) * .5f, top + 62 * u, end = true)
        var y = top + head + row / 2
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4.5f * u; color = 0xAAFFFFFF.toInt() }
        for (l in page.lines) {
            if (l.head) text(l.text, paint(34f, 0xFFFFD25A.toInt(), semi), x0, x1, y + 6 * u)
            else {
                val r = 19 * u; val cx = x1 - r
                if (l.done) {
                    fill.color = 0xFF3DBB85.toInt(); cv.drawCircle(cx, y, r + 2 * u, fill)
                    ring.color = 0xFFFFFFFF.toInt()
                    cv.drawPath(Path().apply { moveTo(cx - 9 * u, y + 1 * u); lineTo(cx - 2 * u, y + 8 * u); lineTo(cx + 10 * u, y - 7 * u) }, ring)
                    ring.color = 0xAAFFFFFF.toInt()
                } else cv.drawCircle(cx, y, r, ring)
                val side = 190 * u
                text(l.text, paint(39f, if (l.done) 0x99FFFFFF.toInt() else 0xFFFFFFFF.toInt(), body), x0 + side, x1 - 60 * u, y)
                text(if (l.at >= 0) fmt12(l.at) else durLabel(l.minutes), paint(31f, 0xB3FFFFFF.toInt(), body), x0, x0 + side - 14 * u, y, end = true)
            }
            y += row
        }
        if (page.more > 0) text("و${DayTalk.tasks(page.more)} غيرها", paint(34f, 0xCCFFFFFF.toInt(), body), x0, x1, y)
        return bmp
    }
}

/**
 * While the wallpaper is on and the phone is linked to the computer: a sync about every hour, so tasks sent from the
 * computer reach the wallpaper without opening the app. Nothing is scheduled otherwise.
 */
class SyncJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = Alarms.scope.launch {
            val repo = Repository.get(applicationContext)
            val r = PhoneSync.syncNow(applicationContext, repo)
            android.util.Log.i("Wall", "hourly sync=$r")
            Wall.settle(applicationContext)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return false }

    companion object {
        private const val ID = 72

        fun plan(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (Wall.where(context) == 0 || PhoneSync.owner(context) == null) { js.cancel(ID); return }
            if (js.getPendingJob(ID) != null) return
            js.schedule(JobInfo.Builder(ID, ComponentName(context, SyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(60 * 60_000L).setPersisted(true).build())
        }
    }
}
