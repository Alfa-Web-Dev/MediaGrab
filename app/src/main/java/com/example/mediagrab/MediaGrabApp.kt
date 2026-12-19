package com.example.mediagrab

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class MediaGrabApp : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _engineReady = MutableStateFlow(false)
    val engineReady: StateFlow<Boolean> = _engineReady

    private val _engineError = MutableStateFlow<String?>(null)
    val engineError: StateFlow<String?> = _engineError

    override fun onCreate() {
        super.onCreate()
        instance = this
        Settings.init(this)
        DownloadCenter.init(this)
        DownloadService.createChannels(this)

        // Unpacking Python + yt-dlp + ffmpeg takes a moment on first launch, so do it off the main thread.
        scope.launch {
            try {
                YoutubeDL.getInstance().init(this@MediaGrabApp)
                FFmpeg.getInstance().init(this@MediaGrabApp)
                _engineReady.value = true
            } catch (t: Throwable) {
                _engineError.value = "Engine failed to start: ${t.message}"
            }
            maybeUpdateEngine()
        }
    }

    /** Refreshes yt-dlp at most once a day, so downloads keep working when sites change. */
    private fun maybeUpdateEngine() {
        if (!_engineReady.value || !Settings.autoUpdateEngine.value) return
        val now = System.currentTimeMillis()
        if (now - Settings.lastEngineUpdate() < ONE_DAY_MS) return
        if (DownloadCenter.hasActive()) return                     // never swap files mid-download
        if (Settings.wifiOnly.value && isMetered()) return
        runCatching { YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE) }
            .onSuccess { Settings.setLastEngineUpdate(now) }
    }

    private fun isMetered(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    companion object {
        private const val ONE_DAY_MS = 24L * 60 * 60 * 1000

        lateinit var instance: MediaGrabApp
            private set
    }
}
