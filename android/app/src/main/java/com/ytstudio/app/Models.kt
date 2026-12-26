package com.ytstudio.app

import java.util.Locale

data class ChapterUi(
    val title: String,
    val startSec: Float,
    val endSec: Float,
)

data class SearchResultUi(
    val id: String,
    val title: String,
    val uploader: String,
    val durationSec: Int,
    val thumbnailUrl: String,
    val url: String,
)

data class VideoInfoUi(
    val id: String,
    val url: String,
    val title: String,
    val uploader: String,
    val durationSec: Int,
    val thumbnailUrl: String,
    val viewCount: Long?,
    val videoHeights: List<Int>,
    val chapters: List<ChapterUi>,
)

enum class MediaMode { AUDIO, VIDEO }
enum class EditorOutputMode { VIDEO, AUDIO, GIF }
enum class TaskStatus { QUEUED, RUNNING, PROCESSING, COMPLETED, ERROR, CANCELLED }

data class DownloadOptions(
    val mode: MediaMode = MediaMode.AUDIO,
    val audioFormat: String = "mp3",
    val audioBitrate: String = "320",
    val videoFormat: String = "mp4",
    val videoQuality: String = "1080",
    val trimEnabled: Boolean = false,
    val startSec: Float = 0f,
    val endSec: Float = 0f,
    val embedThumbnail: Boolean = true,
    val embedMetadata: Boolean = true,
    val audioFade: Boolean = false,
    val normalizeAudio: Boolean = false,
    val speed: Float = 1.0f,
    val customFilename: String = "",
)

data class EditorMediaUi(
    val path: String,
    val filename: String,
    val isVideo: Boolean,
    val hasAudio: Boolean,
    val durationSec: Float,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
)

data class EditOptions(
    val outputMode: EditorOutputMode = EditorOutputMode.VIDEO,
    val format: String = "mp4",
    val quality: String = "original",
    val trimEnabled: Boolean = true,
    val startSec: Float = 0f,
    val endSec: Float = 0f,
    val speed: Float = 1.0f,
    val volume: Float = 1.0f,
    val mute: Boolean = false,
    val audioFade: Boolean = false,
    val normalizeAudio: Boolean = false,
    val bassBoost: Boolean = false,
    val aspectCrop: String = "original",
    val rotate: Int = 0,
    val flipH: Boolean = false,
    val customFilename: String = "",
)

data class MediaTaskUi(
    val id: String,
    val title: String,
    val thumbnailUrl: String = "",
    val mode: MediaMode,
    val format: String,
    val trimLabel: String? = null,
    val speed: Float = 1.0f,
    val status: TaskStatus = TaskStatus.QUEUED,
    val progress: Float = 0f,
    val stageLabel: String = "준비 중...",
    val localPath: String? = null,
    val savedDisplayPath: String? = null,
    val fileSizeBytes: Long = 0L,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

object YouTubeUrlExtractor {
    private val YT_REGEX = Regex(
        """https?://(?:(?:www|m|music)\.)?(?:youtube\.com/(?:watch\?[^\s"<>]+|shorts/[A-Za-z0-9_-]+[^\s"<>]*|live/[A-Za-z0-9_-]+[^\s"<>]*|playlist\?[^\s"<>]+)|youtu\.be/[A-Za-z0-9_-]+[^\s"<>]*)""",
        RegexOption.IGNORE_CASE
    )

    fun extract(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = YT_REGEX.find(raw) ?: return null
        return match.value.trimEnd('.', ',', ')', ']', '>', '"', '\'')
    }

    fun isYouTubeUrl(raw: String?): Boolean = extract(raw) != null
}

fun formatTimeSec(sec: Float): String {
    val total = sec.toInt().coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

fun formatTimeTag(sec: Float): String = formatTimeSec(sec).replace(':', '-')

fun parseTimeToSec(text: String): Float? {
    val parts = text.trim().split(":").map { it.toFloatOrNull() ?: return null }
    if (parts.any { it < 0f }) return null
    return when (parts.size) {
        1 -> parts[0]
        2 -> parts[0] * 60f + parts[1]
        3 -> parts[0] * 3600f + parts[1] * 60f + parts[2]
        else -> null
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val units = arrayOf("B", "KB", "MB", "GB")
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024.0 && i < units.lastIndex) {
        v /= 1024.0
        i++
    }
    return if (i == 0) "${v.toInt()} B" else String.format(Locale.US, "%.1f %s", v, units[i])
}

fun sanitizeFilename(name: String): String {
    return name.replace(Regex("""[<>:"/\\|?*\u0000-\u001F]"""), "_")
        .trim()
        .trim('.')
        .take(100)
        .ifBlank { "YT_Studio_${System.currentTimeMillis()}" }
}
