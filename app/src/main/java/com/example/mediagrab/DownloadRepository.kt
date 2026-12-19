package com.example.mediagrab

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** Talks to the on-device yt-dlp engine: reads link info and downloads files. */
class DownloadRepository(private val context: Context) {

    // ------------------------------------------------------------------ info

    suspend fun fetchInfo(url: String): FetchResult = withContext(Dispatchers.IO) {
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        req.addOption("--flat-playlist")
        req.addOption("--dump-single-json")
        req.addOption("--no-warnings")
        req.addOption("--socket-timeout", "20")
        val out = YoutubeDL.getInstance().execute(req).out
        val line = out.lineSequence().lastOrNull { it.trimStart().startsWith("{") }
            ?: error("The site returned no information for this link")
        val json = JSONObject(line)
        if (json.str("_type") == "playlist") parsePlaylist(json) else parseSingle(json)
    }

    private fun parsePlaylist(j: JSONObject): FetchResult {
        val arr = j.optJSONArray("entries")
        val entries = mutableListOf<PlaylistEntry>()
        if (arr != null) {
            for (i in 0 until minOf(arr.length(), MAX_PLAYLIST)) {
                val e = arr.optJSONObject(i) ?: continue
                val id = e.str("id")
                var link = e.str("url") ?: e.str("webpage_url")
                if (link == null || !link.startsWith("http")) {
                    val ie = e.str("ie_key").orEmpty().lowercase()
                    link = if (id != null && (ie.contains("youtube") || link == null)) {
                        "https://www.youtube.com/watch?v=$id"
                    } else continue
                }
                entries += PlaylistEntry(
                    url = link,
                    title = e.str("title") ?: "Untitled",
                    thumbnail = lastThumbnail(e),
                    durationSec = e.num("duration").toInt(),
                )
            }
        }
        if (entries.isEmpty()) error("This playlist is empty or private")
        return FetchResult.Playlist(
            PlaylistInfo(
                title = j.str("title") ?: "Playlist",
                uploader = j.str("uploader") ?: j.str("channel"),
                entries = entries,
            ),
        )
    }

    private fun lastThumbnail(e: JSONObject): String? {
        val t = e.optJSONArray("thumbnails")
        if (t != null && t.length() > 0) {
            t.optJSONObject(t.length() - 1)?.str("url")?.let { return it }
        }
        return e.str("thumbnail")
    }

    private class Fmt(
        val height: Int,
        val ext: String,
        val size: Long,
        val hasAudio: Boolean,
        val rate: Double,
    )

    private fun parseSingle(j: JSONObject): FetchResult {
        val duration = j.num("duration").toInt()
        val compat = Settings.compatible.value
        val videos = mutableListOf<Fmt>()
        val audios = mutableListOf<Fmt>()

        val arr = j.optJSONArray("formats")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val ext = f.str("ext").orEmpty()
                if (ext == "mhtml") continue                       // storyboards, not media
                val vcodec = f.str("vcodec") ?: "unknown"
                val acodec = f.str("acodec") ?: "unknown"
                val tbr = f.num("tbr")
                var size = f.num("filesize").toLong()
                if (size <= 0) size = f.num("filesize_approx").toLong()
                if (size <= 0 && tbr > 0 && duration > 0) size = (tbr * 1000 / 8 * duration).toLong()
                val fmt = Fmt(f.num("height").toInt(), ext, size, acodec != "none", maxOf(tbr, f.num("abr")))
                if (vcodec != "none" && fmt.height > 0) videos += fmt
                else if (vcodec == "none" && acodec != "none") audios += fmt
            }
        }

        val bestAudio = (if (compat) audios.filter { it.ext == "m4a" } else emptyList())
            .ifEmpty { audios }
            .maxByOrNull { it.rate }
        val audioSize = bestAudio?.size ?: 0L

        val presets = mutableListOf<Preset>()
        val heights = videos.map { it.height }.filter { it >= 144 }.distinct().sortedDescending()
        val perHeight = heights.map { h ->
            val cands = videos.filter { it.height == h }
            val pick = (if (compat) cands.filter { it.ext == "mp4" } else emptyList())
                .ifEmpty { cands }
                .maxByOrNull { it.rate }!!
            val total = if (pick.size > 0) pick.size + (if (pick.hasAudio) 0 else audioSize) else 0L
            Preset(
                id = "v$h",
                label = heightLabel(h),
                audioOnly = false,
                maxHeight = h,
                sizeBytes = total,
                streams = if (pick.hasAudio) 1 else 2,
            )
        }

        if (perHeight.isNotEmpty()) {
            val top = perHeight.first()
            presets += Preset(
                id = "best",
                label = "Best quality",
                audioOnly = false,
                maxHeight = null,
                sizeBytes = top.sizeBytes,
                streams = top.streams,
            )
            presets += perHeight
        } else if (audios.isEmpty()) {
            // The site did not list formats (single direct stream): offer "best" with unknown size.
            presets += Preset(id = "best", label = "Best quality", audioOnly = false, streams = 1)
        }

        val mp3Size = if (duration > 0) duration * 245_000L / 8 else 0L
        val m4aSize = if (audioSize > 0) audioSize else if (duration > 0) duration * 128_000L / 8 else 0L
        presets += Preset(id = "mp3", label = "MP3 audio", audioOnly = true, audioFormat = "mp3", sizeBytes = mp3Size)
        presets += Preset(id = "m4a", label = "M4A audio", audioOnly = true, audioFormat = "m4a", sizeBytes = m4aSize)

        return FetchResult.Single(
            MediaInfo(
                title = j.str("title") ?: "Untitled",
                uploader = j.str("uploader") ?: j.str("channel"),
                thumbnail = j.str("thumbnail") ?: lastThumbnail(j),
                durationSec = duration,
                presets = presets,
            ),
        )
    }

    private fun heightLabel(h: Int) = when {
        h >= 4320 -> "8K (${h}p)"
        h >= 2160 -> "4K (${h}p)"
        else -> "${h}p"
    }

    // -------------------------------------------------------------- download

    /**
     * Downloads one item and copies it into Downloads/<folder>. Returns the saved file's Uri.
     * [onProgress] gets a 0..1 fraction that never goes backwards, plus a short "time left" text.
     */
    suspend fun download(
        item: DownloadItem,
        o: DownloadOptions,
        onProgress: (Float, String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "dl/${item.id}")
        dir.deleteRecursively()
        dir.mkdirs()
        try {
            val req = YoutubeDLRequest(item.url)
            req.addOption("--no-playlist")
            req.addOption("--no-mtime")
            req.addOption("--retries", "10")
            req.addOption("--fragment-retries", "10")
            req.addOption("--socket-timeout", "20")
            if (o.fastMode) req.addOption("-N", "8")
            if (o.speedLimit.isNotBlank()) req.addOption("--limit-rate", o.speedLimit)
            req.addOption("-o", dir.absolutePath + "/%(title).120B.%(ext)s")

            if (item.audioOnly) {
                req.addOption("-f", if (o.compatible) "ba[ext=m4a]/ba/b" else "ba/b")
                req.addOption("-x")
                req.addOption("--audio-format", item.audioFormat ?: "mp3")
                req.addOption("--audio-quality", "0")
            } else {
                val h = item.maxHeight
                req.addOption(
                    "-f",
                    if (h == null) "bv*+ba/b" else "bv*[height<=$h]+ba/b[height<=$h]/b",
                )
                if (o.compatible) req.addOption("-S", "res,ext:mp4:m4a")
                req.addOption("--merge-output-format", "mp4")
            }
            if (o.embedMetadata) req.addOption("--embed-metadata")

            val streams = item.streams.coerceAtLeast(1)
            var stream = 0
            var lastP = 0f
            var shown = 0f
            YoutubeDL.getInstance().execute(req, item.id) { p, eta, _ ->
                if (p < 0f) return@execute
                // yt-dlp reports 0..100 for each stream; a big drop means the next stream began.
                if (p < lastP - 30f) stream++
                lastP = p
                val s = minOf(stream, streams - 1)
                val frac = when {
                    streams <= 1 -> p / 100f
                    s == 0 -> 0.85f * p / 100f
                    else -> 0.85f + 0.15f * p / 100f
                }
                shown = maxOf(shown, minOf(frac, 0.99f))
                onProgress(shown, etaText(eta))
            }

            onProgress(0.99f, "Saving…")
            val file = dir.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in MEDIA_EXT }
                ?.maxByOrNull { it.length() }
                ?: error("Nothing was downloaded")
            saveToDownloads(file, o.folder)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun etaText(sec: Long): String = when {
        sec <= 0 -> ""
        sec < 60 -> "${sec}s left"
        sec < 3600 -> "%d:%02d left".format(sec / 60, sec % 60)
        else -> "%d:%02d:%02d left".format(sec / 3600, (sec % 3600) / 60, sec % 60)
    }

    private fun saveToDownloads(file: File, folder: String): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, mimeFor(file.extension))
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$folder")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create the file in Downloads")
        try {
            val out = resolver.openOutputStream(uri) ?: error("Could not write to Downloads")
            out.use { os -> file.inputStream().use { it.copyTo(os, 256 * 1024) } }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
        return uri.toString()
    }

    private fun mimeFor(ext: String): String = when (ext.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "opus", "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/x-wav"
        "aac" -> "audio/aac"
        else -> "application/octet-stream"
    }

    // ---------------------------------------------------------------- engine

    suspend fun updateEngine(): String = withContext(Dispatchers.IO) {
        val ytdl = YoutubeDL.getInstance()
        val status = ytdl.updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
        val version = runCatching { ytdl.versionName(context) }.getOrNull().orEmpty()
        Settings.setLastEngineUpdate(System.currentTimeMillis())
        when (status) {
            YoutubeDL.UpdateStatus.DONE -> "Engine updated  $version".trim()
            else -> "Engine is already up to date  $version".trim()
        }
    }

    // --------------------------------------------------------------- helpers

    private fun JSONObject.str(k: String): String? =
        if (isNull(k)) null else optString(k, "").takeIf { it.isNotBlank() }

    private fun JSONObject.num(k: String): Double {
        if (isNull(k)) return 0.0
        val d = optDouble(k, 0.0)
        return if (d.isNaN()) 0.0 else d
    }

    private companion object {
        const val MAX_PLAYLIST = 300
        val MEDIA_EXT = setOf("mp4", "mkv", "webm", "mov", "m4v", "mp3", "m4a", "opus", "ogg", "flac", "wav", "aac")
    }
}
