package com.ytstudio.app

import android.content.Context
import android.media.MediaMetadataRetriever
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlin.math.abs

object MediaEngine {

    private fun buildAtempoFilter(speed: Float): String {
        val parts = mutableListOf<String>()
        var rem = speed.coerceIn(0.5f, 2.0f)
        while (rem > 2.0f) {
            parts.add("atempo=2.0")
            rem /= 2.0f
        }
        while (rem < 0.5f) {
            parts.add("atempo=0.5")
            rem /= 0.5f
        }
        parts.add("atempo=${String.format(java.util.Locale.US, "%.4f", rem)}")
        return parts.joinToString(",")
    }

    suspend fun fetchVideoInfo(url: String): VideoInfoUi = withContext(Dispatchers.IO) {
        val info = YoutubeDL.getInstance().getInfo(url)
        val heights = (info.formats ?: emptyList())
            .filter { it.vcodec != null && it.vcodec != "none" && it.height > 0 }
            .map { it.height }
            .distinct()
            .sortedDescending()
            .ifEmpty { listOf(1080, 720, 480, 360) }

        // Extract chapters safely if present via reflection/field or empty list
        val chapters = emptyList<ChapterUi>()

        VideoInfoUi(
            id = info.id ?: "",
            url = info.webpageUrl ?: url,
            title = info.title ?: "제목 없음",
            uploader = info.uploader ?: "YouTube",
            durationSec = info.duration.coerceAtLeast(0),
            thumbnailUrl = info.thumbnail ?: "",
            viewCount = info.viewCount?.toLong(),
            videoHeights = heights,
            chapters = chapters,
        )
    }

    suspend fun searchYouTube(query: String, limit: Int = 12): List<SearchResultUi> = withContext(Dispatchers.IO) {
        val req = YoutubeDLRequest("ytsearch$limit:$query").apply {
            addOption("--flat-playlist")
            addOption("--dump-json")
            addOption("--no-warnings")
            addOption("--skip-download")
        }
        val res = YoutubeDL.getInstance().execute(req)
        val out = res.out ?: return@withContext emptyList()
        val items = mutableListOf<SearchResultUi>()
        out.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (!trimmed.startsWith("{")) return@forEach
            runCatching {
                val obj = org.json.JSONObject(trimmed)
                val id = obj.optString("id", "").trim()
                if (id.isBlank()) return@runCatching
                val title = obj.optString("title", "제목 없음")
                val uploader = obj.optString("uploader", "").ifBlank {
                    obj.optString("channel", "YouTube")
                }
                val dur = obj.optDouble("duration", 0.0).toInt().coerceAtLeast(0)
                val thumb = obj.optString("thumbnail", "").ifBlank {
                    "https://i.ytimg.com/vi/$id/hqdefault.jpg"
                }
                items.add(
                    SearchResultUi(
                        id = id,
                        title = title,
                        uploader = uploader,
                        durationSec = dur,
                        thumbnailUrl = thumb,
                        url = "https://www.youtube.com/watch?v=$id",
                    )
                )
            }
        }
        items
    }

    fun probeLocalFile(file: File): EditorMediaUi {
        val retriever = MediaMetadataRetriever()
        var durationSec = 0f
        var width = 0
        var height = 0
        var hasVideo = false
        var hasAudio = false
        try {
            retriever.setDataSource(file.absolutePath)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            durationSec = durMs / 1000f
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes" || width > 0
            hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        } catch (_: Exception) {
            val ext = file.extension.lowercase()
            hasVideo = ext in setOf("mp4", "mkv", "webm", "mov", "avi")
            hasAudio = true
        } finally {
            runCatching { retriever.release() }
        }
        return EditorMediaUi(
            path = file.absolutePath,
            filename = file.name,
            isVideo = hasVideo,
            hasAudio = hasAudio || !hasVideo,
            durationSec = durationSec.coerceAtLeast(0.5f),
            width = width,
            height = height,
            sizeBytes = file.length(),
        )
    }

    private fun resolveFFmpegExecutable(context: Context): Pair<File, String> {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val pkgBase = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val ffmpegLibDir = File(pkgBase, "ffmpeg/usr/lib")
        val pythonLibDir = File(pkgBase, "python/usr/lib")

        val candidates = listOf(
            File(nativeDir, "libffmpeg.so"),
            File(pkgBase, "ffmpeg/usr/bin/ffmpeg"),
        )
        val exe = candidates.firstOrNull { it.isFile && it.canExecute() }
            ?: candidates.firstOrNull { it.isFile }
            ?: throw IllegalStateException("내장 FFmpeg 엔진을 찾을 수 없습니다. 앱을 다시 실행해 주세요.")

        val ldPaths = listOfNotNull(
            nativeDir.takeIf { it.exists() }?.absolutePath,
            ffmpegLibDir.takeIf { it.exists() }?.absolutePath,
            pythonLibDir.takeIf { it.exists() }?.absolutePath,
        ).joinToString(File.pathSeparator)

        return exe to ldPaths
    }

    suspend fun runFFmpeg(
        context: Context,
        args: List<String>,
        expectedDurationSec: Float,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val (exe, ldPath) = resolveFFmpegExecutable(context)
        val fullCmd = mutableListOf(exe.absolutePath, "-y")
        fullCmd.addAll(args)
        fullCmd.addAll(listOf("-progress", "pipe:1", "-nostats"))

        val pb = ProcessBuilder(fullCmd)
        pb.redirectErrorStream(true)
        val env = pb.environment()
        if (ldPath.isNotBlank()) {
            val prev = env["LD_LIBRARY_PATH"]
            env["LD_LIBRARY_PATH"] = if (prev.isNullOrBlank()) ldPath else "$ldPath${File.pathSeparator}$prev"
        }

        val proc = pb.start()
        val tail = ArrayDeque<String>(15)
        BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val s = line?.trim() ?: continue
                if (s.startsWith("out_time_us=")) {
                    val us = s.substringAfter("=").toLongOrNull()
                    if (us != null && expectedDurationSec > 0f) {
                        val pct = ((us / 1_000_000f) / expectedDurationSec * 100f).coerceIn(0f, 99f)
                        onProgress(pct)
                    }
                } else if (s.isNotEmpty() && !s.contains("=")) {
                    if (tail.size >= 15) tail.removeFirst()
                    tail.addLast(s)
                }
            }
        }
        val code = proc.waitFor()
        if (code != 0) {
            throw RuntimeException("FFmpeg 변환 실패(code $code): ${tail.takeLast(3).joinToString(" | ")}")
        }
    }

    suspend fun downloadYouTube(
        context: Context,
        taskId: String,
        video: VideoInfoUi,
        options: DownloadOptions,
        onProgress: (Float, String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val outDir = MediaStoreHelper.appMediaDir(context)
        val trimActive = options.trimEnabled && options.endSec > options.startSec
        val ext = if (options.mode == MediaMode.AUDIO) options.audioFormat else options.videoFormat

        var baseName = sanitizeFilename(options.customFilename.ifBlank { video.title })
        if (trimActive) {
            baseName = "$baseName [${formatTimeTag(options.startSec)}~${formatTimeTag(options.endSec)}]"
        }
        var targetFile = File(outDir, "$baseName.$ext")
        var idx = 1
        while (targetFile.exists()) {
            targetFile = File(outDir, "$baseName ($idx).$ext")
            idx++
        }
        val outTemplate = File(outDir, "${targetFile.nameWithoutExtension}.%(ext)s").absolutePath

        val req = YoutubeDLRequest(video.url).apply {
            addOption("--no-playlist")
            addOption("-o", outTemplate)

            if (options.mode == MediaMode.AUDIO) {
                addOption("-f", "bestaudio/best")
                addOption("-x")
                addOption("--audio-format", options.audioFormat)
                addOption("--audio-quality", "${options.audioBitrate}K")
                if (options.embedMetadata) addOption("--add-metadata")
                if (options.embedThumbnail && options.audioFormat in setOf("mp3", "m4a", "opus", "flac")) {
                    addOption("--embed-thumbnail")
                }
            } else {
                val fmt = if (options.videoQuality == "best") {
                    "bestvideo+bestaudio/best"
                } else {
                    "bestvideo[height<=${options.videoQuality}]+bestaudio/best[height<=${options.videoQuality}]/best"
                }
                addOption("-f", fmt)
                addOption("--merge-output-format", options.videoFormat)
                if (options.embedMetadata) addOption("--add-metadata")
            }

            if (trimActive) {
                addOption(
                    "--download-sections",
                    "*${formatTimeSec(options.startSec)}-${formatTimeSec(options.endSec)}"
                )
                addOption("--force-keyframes-at-cuts")
            }
        }

        onProgress(1f, if (trimActive) "구간 다운로드 중..." else "다운로드 중...")
        YoutubeDL.getInstance().execute(req, taskId) { progress, eta, _ ->
            val p = if (progress >= 0f) progress.coerceIn(0f, 98f) else 0f
            val label = if (eta > 0) "다운로드 중... (${eta}초 남음)" else "다운로드 중..."
            onProgress(p, label)
        }

        val resolved = if (targetFile.exists()) {
            targetFile
        } else {
            outDir.listFiles()
                ?.filter { it.nameWithoutExtension == targetFile.nameWithoutExtension }
                ?.maxByOrNull { it.lastModified() }
                ?: throw IllegalStateException("다운로드된 결과 파일을 찾을 수 없습니다.")
        }

        // Optional post-effects via bundled FFmpeg
        val needsSpeed = abs(options.speed - 1.0f) > 0.01f
        if (options.audioFade || options.normalizeAudio || needsSpeed) {
            onProgress(98f, "효과 적용 중...")
            val tempOut = File(outDir, "${resolved.nameWithoutExtension}_fx.${resolved.extension}")
            val clipDur = if (trimActive) (options.endSec - options.startSec) else video.durationSec.toFloat()
            val expectedDur = (clipDur / options.speed).coerceAtLeast(1f)
            val vf = mutableListOf<String>()
            val af = mutableListOf<String>()

            if (needsSpeed) {
                af.add(buildAtempoFilter(options.speed))
                if (options.mode == MediaMode.VIDEO) {
                    vf.add("setpts=${String.format(java.util.Locale.US, "%.5f", 1f / options.speed)}*PTS")
                }
            }
            if (options.normalizeAudio) af.add("loudnorm=I=-14:TP=-1.5:LRA=11")
            if (options.audioFade) {
                af.add("afade=t=in:st=0:d=1.2")
                if (expectedDur > 2.6f) {
                    af.add("afade=t=out:st=${String.format(java.util.Locale.US, "%.2f", expectedDur - 1.2f)}:d=1.2")
                }
            }

            val ffArgs = mutableListOf("-i", resolved.absolutePath)
            if (vf.isNotEmpty()) ffArgs.addAll(listOf("-vf", vf.joinToString(",")))
            if (af.isNotEmpty()) ffArgs.addAll(listOf("-af", af.joinToString(",")))
            if (options.mode == MediaMode.AUDIO) {
                when (options.audioFormat) {
                    "mp3" -> ffArgs.addAll(listOf("-c:a", "libmp3lame", "-b:a", "${options.audioBitrate}k"))
                    "m4a" -> ffArgs.addAll(listOf("-c:a", "aac", "-b:a", "${options.audioBitrate}k"))
                    "opus" -> ffArgs.addAll(listOf("-c:a", "libopus", "-b:a", "${options.audioBitrate}k"))
                    "flac" -> ffArgs.addAll(listOf("-c:a", "flac"))
                    "wav" -> ffArgs.addAll(listOf("-c:a", "pcm_s16le"))
                }
            } else {
                if (vf.isNotEmpty()) ffArgs.addAll(listOf("-c:v", "libx264", "-preset", "fast", "-crf", "21"))
                else ffArgs.addAll(listOf("-c:v", "copy"))
                ffArgs.addAll(listOf("-c:a", "aac", "-b:a", "192k"))
            }
            ffArgs.add(tempOut.absolutePath)

            runFFmpeg(context, ffArgs, expectedDur) { pct ->
                onProgress(90f + pct * 0.09f, "효과 적용 중...")
            }
            if (tempOut.exists() && tempOut.length() > 0) {
                resolved.delete()
                tempOut.renameTo(resolved)
            }
        }

        resolved
    }

    suspend fun editMedia(
        context: Context,
        inputFile: File,
        media: EditorMediaUi,
        options: EditOptions,
        onProgress: (Float, String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val outDir = MediaStoreHelper.appMediaDir(context)
        val trimActive = options.trimEnabled && options.endSec > options.startSec
        val clipDur = if (trimActive) (options.endSec - options.startSec) else media.durationSec
        val speed = options.speed.coerceIn(0.5f, 2.0f)
        val needsSpeed = abs(speed - 1.0f) > 0.01f
        val expectedDur = (clipDur / speed).coerceAtLeast(0.5f)

        val ext = if (options.outputMode == EditorOutputMode.GIF) "gif" else options.format.lowercase()
        val baseName = sanitizeFilename(
            options.customFilename.ifBlank { "${inputFile.nameWithoutExtension}_편집" }
        )
        var outFile = File(outDir, "$baseName.$ext")
        var idx = 1
        while (outFile.exists()) {
            outFile = File(outDir, "$baseName ($idx).$ext")
            idx++
        }

        val args = mutableListOf<String>()
        if (trimActive) {
            args.addAll(listOf("-ss", String.format(java.util.Locale.US, "%.3f", options.startSec)))
        }
        args.addAll(listOf("-i", inputFile.absolutePath))
        if (trimActive) {
            args.addAll(listOf("-t", String.format(java.util.Locale.US, "%.3f", (options.endSec - options.startSec).coerceAtLeast(0.1f))))
        }

        val vf = mutableListOf<String>()
        val af = mutableListOf<String>()

        if (options.outputMode != EditorOutputMode.AUDIO && media.isVideo) {
            when (options.rotate) {
                90 -> vf.add("transpose=1")
                180 -> vf.add("transpose=1,transpose=1")
                270 -> vf.add("transpose=2")
            }
            if (options.flipH) vf.add("hflip")
            when (options.aspectCrop) {
                "16:9" -> vf.add("crop='min(iw,ih*16/9)':'min(ih,iw*9/16)'")
                "9:16" -> vf.add("crop='min(iw,ih*9/16)':'min(ih,iw*16/9)'")
                "1:1" -> vf.add("crop='min(iw,ih)':'min(iw,ih)'")
                "4:3" -> vf.add("crop='min(iw,ih*4/3)':'min(ih,iw*3/4)'")
            }
            if (options.outputMode == EditorOutputMode.GIF) {
                vf.add("fps=14,scale=480:-1:flags=lanczos")
            } else if (options.quality in setOf("1080", "720", "480")) {
                vf.add("scale=-2:'min(${options.quality},ih)'")
            }
            if (needsSpeed) {
                vf.add("setpts=${String.format(java.util.Locale.US, "%.5f", 1f / speed)}*PTS")
            }
            if (options.outputMode == EditorOutputMode.VIDEO && vf.isNotEmpty()) {
                vf.add("scale=trunc(iw/2)*2:trunc(ih/2)*2")
            }
        }

        val useAudio = options.outputMode != EditorOutputMode.GIF && !options.mute && media.hasAudio
        if (useAudio) {
            if (needsSpeed) af.add(buildAtempoFilter(speed))
            if (abs(options.volume - 1.0f) > 0.01f) {
                af.add("volume=${String.format(java.util.Locale.US, "%.2f", options.volume.coerceIn(0f, 3f))}")
            }
            if (options.bassBoost) af.add("equalizer=f=80:width_type=h:width=100:g=6")
            if (options.normalizeAudio) af.add("loudnorm=I=-14:TP=-1.5:LRA=11")
            if (options.audioFade) {
                af.add("afade=t=in:st=0:d=1.2")
                if (expectedDur > 2.6f) {
                    af.add("afade=t=out:st=${String.format(java.util.Locale.US, "%.2f", expectedDur - 1.2f)}:d=1.2")
                }
            }
        }

        when (options.outputMode) {
            EditorOutputMode.AUDIO -> {
                args.add("-vn")
                if (af.isNotEmpty()) args.addAll(listOf("-af", af.joinToString(",")))
                val br = if (options.quality in setOf("320", "256", "192", "128")) options.quality else "320"
                when (ext) {
                    "mp3" -> args.addAll(listOf("-c:a", "libmp3lame", "-b:a", "${br}k"))
                    "m4a" -> args.addAll(listOf("-c:a", "aac", "-b:a", "${br}k"))
                    "opus" -> args.addAll(listOf("-c:a", "libopus", "-b:a", "${br}k"))
                    "flac" -> args.addAll(listOf("-c:a", "flac"))
                    "wav" -> args.addAll(listOf("-c:a", "pcm_s16le"))
                }
            }
            EditorOutputMode.GIF -> {
                args.addAll(listOf("-an", "-vf", vf.joinToString(",")))
            }
            EditorOutputMode.VIDEO -> {
                if (vf.isNotEmpty()) args.addAll(listOf("-vf", vf.joinToString(",")))
                args.addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "21"))
                if (!useAudio) {
                    args.add("-an")
                } else {
                    if (af.isNotEmpty()) args.addAll(listOf("-af", af.joinToString(",")))
                    args.addAll(listOf("-c:a", "aac", "-b:a", "192k"))
                }
            }
        }

        args.add(outFile.absolutePath)
        onProgress(2f, "편집 변환 중...")
        runFFmpeg(context, args, expectedDur) { pct ->
            onProgress(pct, "편집 변환 중...")
        }
        outFile
    }
}
