package com.example.mediagrab

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Runs the queue in the background, several downloads at once, with one summary notification. */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private var lastStartId = 0
    private lateinit var repo: DownloadRepository
    private var lastNotifyAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        repo = DownloadRepository(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // A foreground service must call startForeground quickly after being started.
        ServiceCompat.startForeground(
            this, NOTIF_PROGRESS, buildSummary(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (intent?.action == ACTION_CANCEL_ALL) DownloadCenter.cancelAll()
        if (loop?.isActive != true) loop = scope.launch { runQueue() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun runQueue() {
        while (true) {
            coroutineScope {
                while (true) {
                    val next = if (DownloadCenter.runningCount() < Settings.concurrent.value) {
                        DownloadCenter.nextQueued()
                    } else null
                    if (next != null) {
                        if (Settings.wifiOnly.value && isMetered()) {
                            DownloadCenter.setFailed(next.id, "Wi-Fi only is on. Connect to Wi-Fi and tap Retry.")
                            continue
                        }
                        DownloadCenter.setRunning(next.id)       // so it is never picked twice
                        launch { process(next) }
                        continue
                    }
                    if (!DownloadCenter.hasActive()) break
                    notifyNow(force = false)
                    delay(300)
                }
            }
            // false means a newer start request arrived while we were finishing: keep going.
            if (stopSelfResult(lastStartId)) break
        }
    }

    private suspend fun process(item: DownloadItem) {
        try {
            val uri = repo.download(item, Settings.options()) { p, eta ->
                DownloadCenter.setProgress(item.id, p, eta)
            }
            if (DownloadCenter.get(item.id)?.status == Status.RUNNING) {
                DownloadCenter.setDone(item.id, uri)
                notifyDone(item, true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (DownloadCenter.get(item.id)?.status == Status.RUNNING) {
                DownloadCenter.setFailed(item.id, friendlyError(t))
                notifyDone(item, false)
            }
        }
    }

    // ---------------------------------------------------------- notifications

    private fun openAppIntent(): PendingIntent {
        val i = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun buildSummary(): Notification {
        val items = DownloadCenter.items.value
        val running = items.filter { it.status == Status.RUNNING }
        val queued = items.count { it.status == Status.QUEUED }
        val text = buildString {
            append("${running.size} downloading")
            if (queued > 0) append("  ·  $queued waiting")
        }
        val avg = if (running.isEmpty()) 0f else running.map { it.progress }.average().toFloat()
        val cancelAll = PendingIntent.getService(
            this, 1,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("MediaGrab")
            .setContentText(text)
            .setSubText(running.firstOrNull()?.title)
            .setProgress(100, (avg * 100).toInt(), running.isEmpty())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(0, "Cancel all", cancelAll)
            .build()
    }

    private fun notifyNow(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotifyAt < 800) return
        lastNotifyAt = now
        getSystemService(NotificationManager::class.java).notify(NOTIF_PROGRESS, buildSummary())
    }

    private fun notifyDone(item: DownloadItem, ok: Boolean) {
        val n = NotificationCompat.Builder(this, CH_DONE)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(if (ok) "Download complete" else "Download failed")
            .setContentText(item.title)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()
        // Unique id per item so several finished downloads each keep their own notification.
        getSystemService(NotificationManager::class.java).notify(item.id.hashCode(), n)
    }

    private fun isMetered(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    companion object {
        private const val CH_PROGRESS = "progress"
        private const val CH_DONE = "done"
        private const val NOTIF_PROGRESS = 1001
        private const val ACTION_CANCEL_ALL = "com.example.mediagrab.CANCEL_ALL"

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_PROGRESS, "Downloads in progress", NotificationManager.IMPORTANCE_LOW),
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }

        /** Turns yt-dlp's technical errors into something a person can act on. */
        fun friendlyError(t: Throwable): String {
            val raw = (t.message ?: t.toString()).trim()
            val m = raw.lowercase()
            return when {
                "unsupported url" in m -> "This link is not supported."
                "private video" in m || "sign in" in m || "login" in m || "log in" in m ->
                    "This video is private or needs a login."
                "age" in m && "restrict" in m -> "This video is age restricted."
                "video unavailable" in m || "not available" in m && "format" !in m ->
                    "This video is not available."
                "requested format is not available" in m -> "That quality is not available. Pick another one."
                "http error 403" in m || "forbidden" in m -> "The site refused the download (403). Try again later."
                "http error 429" in m || "too many requests" in m -> "Too many requests. Wait a few minutes and retry."
                "name resolution" in m || "unable to download webpage" in m || "timed out" in m ||
                    "network is unreachable" in m || "urlopen error" in m ->
                    "No internet connection or the site is not reachable."
                "no space left" in m -> "Your phone is out of storage."
                else -> raw.lineSequence().lastOrNull { it.isNotBlank() }
                    ?.removePrefix("ERROR:")?.trim()?.take(200) ?: "Download failed"
            }
        }
    }
}
