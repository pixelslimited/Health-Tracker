package ng.pixelslimited.health.update

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.runBlocking
import ng.pixelslimited.health.R
import java.io.File
import kotlin.concurrent.thread

/** Download state for the whole app process: leaving the update card, or the app, does not lose it. */
object UpdateJob {
    var running by mutableStateOf(false)
        internal set
    var progress by mutableFloatStateOf(0f)
        internal set
    var apk by mutableStateOf<File?>(null)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    @Volatile internal var pending: Updater.Release? = null

    /** Starts the download in a foreground service so it carries on after the person leaves the screen. */
    fun start(ctx: Context, rel: Updater.Release) {
        if (running) return
        val app = ctx.applicationContext
        pending = rel
        error = null
        apk = null
        progress = 0f
        running = true
        runCatching { app.startForegroundService(Intent(app, UpdateService::class.java)) }
            .onFailure { running = false; error = "The download could not start. Open the app and try again." }
    }

    fun clearError() { error = null }
}

object UpdateNotice {
    private const val CH_NEW = "update_new"
    private const val CH_DL = "update_download"
    const val ID_NEW = 4101
    const val ID_DL = 4102

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_NEW, "New versions", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_DL, "Update download", NotificationManager.IMPORTANCE_LOW))
    }

    private fun open(ctx: Context): PendingIntent? {
        val i = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return null
        return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun install(ctx: Context, apk: File): PendingIntent {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, 1, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    @SuppressLint("MissingPermission")
    fun post(ctx: Context, id: Int, n: Notification): Boolean {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return false
        return runCatching { nm.notify(id, n) }.isSuccess
    }

    private fun base(ctx: Context, channel: String, title: String) =
        NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentIntent(open(ctx))

    fun progress(ctx: Context, percent: Int): Notification {
        channels(ctx)
        return base(ctx, CH_DL, "Downloading Health Tracker update").setOngoing(true).setOnlyAlertOnce(true).setProgress(100, percent, percent < 0).build()
    }

    fun available(ctx: Context, rel: Updater.Release): Boolean {
        channels(ctx)
        return post(ctx, ID_NEW, base(ctx, CH_NEW, "A new version of Health Tracker is ready")
            .setContentText("Version ${rel.code}. Open the app and tap Update.").setAutoCancel(true).build())
    }

    fun ready(ctx: Context, apk: File) {
        channels(ctx)
        post(ctx, ID_NEW, base(ctx, CH_NEW, "Health Tracker update is ready to install")
            .setContentText("Tap to install. Your data is kept.").setContentIntent(install(ctx, apk)).setAutoCancel(true).build())
    }

    fun failed(ctx: Context) {
        channels(ctx)
        post(ctx, ID_NEW, base(ctx, CH_NEW, "Health Tracker update could not be downloaded")
            .setContentText("Open the app to try again.").setAutoCancel(true).build())
    }
}

/** About every 15 minutes: reads the public release and posts one notice per new version. */
class UpdateCheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (UpdateJob.running || UpdateJob.apk != null) return Result.success()
        val rel = Updater.check() ?: return Result.success()
        val prefs = ctx.getSharedPreferences("update_watch", Context.MODE_PRIVATE)
        if (rel.code.toLong() <= prefs.getLong("notified", 0L)) return Result.success()
        if (UpdateNotice.available(ctx, rel)) prefs.edit().putLong("notified", rel.code.toLong()).apply()
        return Result.success()
    }
}

fun scheduleUpdateWatch(ctx: Context) {
    androidx.work.WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
        "update-watch", androidx.work.ExistingPeriodicWorkPolicy.KEEP,
        androidx.work.PeriodicWorkRequestBuilder<UpdateCheckWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .build(),
    )
}

/** Downloads the pending version with progress, retries dropped connections, and announces the result. */
class UpdateService : Service() {
    @Volatile private var working = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val rel = UpdateJob.pending
        if (rel == null) { stopSelf(); return START_NOT_STICKY }
        ServiceCompat.startForeground(this, UpdateNotice.ID_DL, UpdateNotice.progress(this, 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (working) return START_NOT_STICKY
        working = true
        thread {
            var file: File? = null
            var last = -2
            for (attempt in 0 until 3) {
                file = runBlocking {
                    Updater.download(this@UpdateService, rel.url) { p ->
                        UpdateJob.progress = p
                        val pct = (p * 100).toInt()
                        if (pct != last) { last = pct; UpdateNotice.post(this@UpdateService, UpdateNotice.ID_DL, UpdateNotice.progress(this@UpdateService, pct)) }
                    }
                }
                if (file != null) break
                Thread.sleep(4_000L * (attempt + 1))
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            val apk = file
            if (apk != null) {
                UpdateJob.apk = apk
                UpdateJob.running = false
                UpdateNotice.ready(this, apk)
            } else {
                UpdateJob.error = "Download failed"
                UpdateJob.running = false
                UpdateNotice.failed(this)
            }
            working = false
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
