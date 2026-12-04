package com.cvlvky.cloudroll.widget

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.cvlvky.cloudroll.MainActivity
import com.cvlvky.cloudroll.R
import com.cvlvky.cloudroll.data.Prefs
import com.cvlvky.cloudroll.gallery.GalleryDb
import com.cvlvky.cloudroll.gallery.IndexSync
import com.cvlvky.cloudroll.tg.Tg
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.MessagePhoto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/** The "On this day" home-screen widget. Android asks it to refresh every few hours. */
class OnThisDayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        Widgets.refresh(context)
    }

    override fun onEnabled(context: Context) {
        Widgets.refresh(context)
    }
}

/** Picks the widget's photo: this day in an earlier year, else a starred photo, else a recent one. */
object Widgets {
    private const val JOB_ID = 4202
    private const val TAG = "Widgets"

    /** A photo for the widget, and the words under it. */
    data class Pick(val chatId: Long, val msgId: Long, val date: Int, val title: String, val subtitle: String)

    fun ids(ctx: Context): IntArray =
        runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, OnThisDayWidget::class.java)) }.getOrDefault(IntArray(0))

    /** Asks for a new photo (in the background, when there is a network). */
    fun refresh(ctx: Context) {
        if (ids(ctx).isEmpty()) return
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        runCatching {
            js.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(ctx, WidgetJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setOverrideDeadline(60_000)
                    .build(),
            )
        }
    }

    /** "3 years ago" for a photo sent on [date] (Unix seconds), seen [today]. */
    fun yearsAgo(date: Int, today: LocalDate): String {
        val then = Instant.ofEpochSecond(date.toLong()).atZone(ZoneId.systemDefault()).toLocalDate()
        val years = today.year - then.year
        return when {
            years <= 0 -> "This year"
            years == 1 -> "1 year ago"
            else -> "$years years ago"
        }
    }

    /** The photo to show today (the same one all day, a different one each day). */
    fun pick(today: LocalDate = LocalDate.now()): Pick? {
        if (!GalleryDb.ready || !IndexSync.usable()) return null
        val hidden = Prefs.hiddenChats.value.mapNotNull { it.toLongOrNull() }.toSet()
        val seed = Random(today.toEpochDay())
        val before = today.minusDays(300).atStartOfDay(ZoneId.systemDefault()).toEpochSecond().toInt()
        val day = runCatching { GalleryDb.onThisDay(today.format(DateTimeFormatter.ofPattern("MM-dd")), before, hidden, 40) }.getOrNull()
        if (day != null && day.size > 0) {
            val i = seed.nextInt(day.size)
            return Pick(day.chatIds[i], day.msgIds[i], day.dates[i], "On this day", yearsAgo(day.dates[i], today) + " · " + Tg.chatTitle(day.chatIds[i]))
        }
        val starred = Prefs.starred.value.mapNotNull { k ->
            val c = k.substringBefore(':').toLongOrNull()
            val m = k.substringAfter(':').toLongOrNull()
            if (c == null || m == null || c in hidden) null else c to m
        }
        if (starred.isNotEmpty()) {
            val (c, m) = starred[seed.nextInt(starred.size)]
            return Pick(c, m, 0, "From your starred", Tg.chatTitle(c))
        }
        return null
    }

    /** Draws every widget: the photo, or a note when there is none (or the app is locked). */
    suspend fun draw(ctx: Context) {
        val ids = ids(ctx)
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(ctx)
        if (Prefs.appLock.value) {
            // App lock on: no photos on the home screen.
            ids.forEach { manager.updateAppWidget(it, views(ctx, it, null, "CloudRoll is locked", "Open the app to see your photos", null)) }
            return
        }
        val p = withContext(Dispatchers.IO) { pick() }
        val bitmap = p?.let { photo(it.chatId, it.msgId) }
        ids.forEach { id ->
            val v = if (p == null || bitmap == null) {
                views(ctx, id, null, "On this day", "Photos from your chats show up here", null)
            } else {
                views(ctx, id, bitmap, p.title, p.subtitle, p)
            }
            manager.updateAppWidget(id, v)
        }
    }

    private suspend fun photo(chatId: Long, msgId: Long): Bitmap? {
        val c = Tg.client ?: return null
        val msg = (c.getMessage(chatId = chatId, messageId = msgId) as? TdlResult.Success)?.result ?: return null
        val sizes = (msg.content as? MessagePhoto)?.photo?.sizes ?: return null
        val size = sizes.filter { maxOf(it.width, it.height) >= 320 }.minByOrNull { it.width * it.height } ?: sizes.maxByOrNull { it.width * it.height } ?: return null
        val path = withTimeoutOrNull(40_000) { Tg.localPath(size.photo, 8) } ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 420) sample *= 2
                // Small and 16-bit: a widget's picture travels to the launcher in one go.
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                })
            }.getOrNull()
        }
    }

    internal fun views(ctx: Context, widgetId: Int, bitmap: Bitmap?, title: String, subtitle: String, p: Pick?): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_on_this_day)
        if (bitmap != null) {
            v.setImageViewBitmap(R.id.widget_photo, bitmap)
            v.setViewVisibility(R.id.widget_photo, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.widget_photo, View.INVISIBLE)
        }
        v.setTextViewText(R.id.widget_title, title)
        v.setTextViewText(R.id.widget_subtitle, subtitle)
        // Each widget has its own request code, so taps never mix up.
        val intent = Intent(ctx, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = if (p != null) Uri.parse("cloudroll://photo?chat=${p.chatId}&msg=${p.msgId}") else Uri.parse("cloudroll://gallery")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(ctx, 7_000 + widgetId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        v.setOnClickPendingIntent(R.id.widget_root, pi)
        return v
    }

    internal fun log(e: Throwable) = Log.w(TAG, "Widget update failed", e)
}

/** Fetches the widget's photo through Telegram and draws it. */
class WidgetJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            try {
                Tg.init(applicationContext)
                Tg.awaitReady(45_000)
                Widgets.draw(applicationContext)
            } catch (e: Exception) {
                Widgets.log(e)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }
}
