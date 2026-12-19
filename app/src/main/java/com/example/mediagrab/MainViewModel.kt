package com.example.mediagrab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val url: String = "",
    val loadingInfo: Boolean = false,
    val info: MediaInfo? = null,
    val playlist: PlaylistInfo? = null,
    val selectedPreset: Preset? = null,
    val selectedEntries: Set<Int> = emptySet(),
    val message: String? = null,
    val updatingEngine: Boolean = false,
    val engineMessage: String? = null,
    val clipLink: String? = null,
)

class MainViewModel : ViewModel() {

    private val app = MediaGrabApp.instance
    private val repo = DownloadRepository(app)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** 0 = Home, 1 = Browser, 2 = Downloads, 3 = Settings */
    val tab = MutableStateFlow(0)

    val engineReady = app.engineReady
    val engineError = app.engineError

    private var fetchJob: Job? = null
    private var lastHandledClip: String? = null

    fun onUrlChange(url: String) = _state.update { it.copy(url = url, message = null) }

    fun onPresetSelected(p: Preset) = _state.update { it.copy(selectedPreset = p) }

    /** Fetch info for a link typed on Home or for the page open in the browser. */
    fun fetch(url: String = _state.value.url) {
        val clean = extractUrl(url)
        if (clean == null) {
            _state.update { it.copy(message = "Please paste a valid link (it should start with http)") }
            return
        }
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _state.update {
                it.copy(url = clean, loadingInfo = true, info = null, playlist = null, message = null, clipLink = null)
            }
            runCatching { repo.fetchInfo(clean) }
                .onSuccess { result ->
                    when (result) {
                        is FetchResult.Single -> _state.update {
                            it.copy(
                                loadingInfo = false,
                                info = result.info,
                                selectedPreset = pickPreset(result.info.presets, Settings.defaultQuality.value),
                            )
                        }
                        is FetchResult.Playlist -> _state.update {
                            it.copy(
                                loadingInfo = false,
                                playlist = result.info,
                                selectedPreset = pickPreset(PLAYLIST_PRESETS, Settings.defaultQuality.value),
                                selectedEntries = result.info.entries.indices.toSet(),
                            )
                        }
                    }
                }
                .onFailure { e ->
                    if (e is CancellationException) return@onFailure
                    _state.update { it.copy(loadingInfo = false, message = DownloadService.friendlyError(e)) }
                }
        }
    }

    fun dismissInfo() {
        fetchJob?.cancel()
        _state.update { it.copy(info = null, playlist = null, loadingInfo = false) }
    }

    // ---- playlist selection ----

    fun togglePlaylistEntry(index: Int) = _state.update {
        val next = if (index in it.selectedEntries) it.selectedEntries - index else it.selectedEntries + index
        it.copy(selectedEntries = next)
    }

    fun selectAllPlaylist(all: Boolean) = _state.update {
        val size = it.playlist?.entries?.size ?: 0
        it.copy(selectedEntries = if (all) (0 until size).toSet() else emptySet())
    }

    /** Adds to the queue; the foreground service does the work. */
    fun addToQueue() {
        val s = _state.value
        val preset = s.selectedPreset ?: return
        val playlist = s.playlist
        if (playlist != null) {
            val chosen = playlist.entries.filterIndexed { i, _ -> i in s.selectedEntries }
            if (chosen.isEmpty()) return
            DownloadCenter.enqueuePlaylist(app, chosen, preset)
            _state.update { it.copy(message = "${chosen.size} videos added to queue", playlist = null, url = "") }
        } else {
            val info = s.info ?: return
            DownloadCenter.enqueue(app, s.url.trim(), info, preset)
            _state.update { it.copy(message = "Added to queue", info = null, url = "") }
        }
    }

    // ---- clipboard banner ----

    fun onClipboardText(text: String) {
        if (!Settings.clipboardBanner.value) return
        val link = extractUrl(text) ?: return
        val s = _state.value
        if (link == lastHandledClip || link == s.url) return
        if (s.info != null || s.playlist != null || s.loadingInfo) return
        _state.update { it.copy(clipLink = link) }
    }

    fun dismissClip() {
        lastHandledClip = _state.value.clipLink
        _state.update { it.copy(clipLink = null) }
    }

    fun useClip() {
        val link = _state.value.clipLink ?: return
        lastHandledClip = link
        _state.update { it.copy(clipLink = null, url = link) }
        fetch(link)
    }

    // ---- engine ----

    fun updateEngine() {
        viewModelScope.launch {
            _state.update { it.copy(updatingEngine = true, engineMessage = null) }
            val msg = runCatching { repo.updateEngine() }.getOrElse { "Update failed: ${it.message}" }
            _state.update { it.copy(updatingEngine = false, engineMessage = msg) }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    /** Free space where downloads are staged before being copied to Downloads. */
    fun freeSpaceBytes(): Long = app.cacheDir.usableSpace

    private fun extractUrl(text: String): String? =
        Regex("https?://[^\\s]+").find(text)?.value?.trimEnd(')', ']', '.', ',', '"', '\'')

    private fun pickPreset(presets: List<Preset>, quality: String): Preset? = when (quality) {
        "best" -> presets.firstOrNull()
        "mp3", "m4a" -> presets.firstOrNull { it.id == quality } ?: presets.firstOrNull()
        else -> {
            val h = quality.toIntOrNull()
            presets.filter { !it.audioOnly && it.maxHeight != null && h != null && it.maxHeight <= h }
                .maxByOrNull { it.maxHeight!! }
                ?: presets.firstOrNull()
        }
    }
}
