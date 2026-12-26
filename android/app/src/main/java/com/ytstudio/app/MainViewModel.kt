package com.ytstudio.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class MainTab { BROWSE, DOWNLOAD, EDITOR, LIBRARY }

data class UiState(
    val tab: MainTab = MainTab.BROWSE,
    val darkMode: Boolean = false,
    val urlInput: String = "",
    val clipboardSuggestion: String? = null,
    val clipboardTitle: String? = null,
    val clipboardThumb: String? = null,
    val autoAnalyzeClipboard: Boolean = true,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val searchResults: List<SearchResultUi> = emptyList(),
    val activeBrowseVideo: SearchResultUi? = null,
    val browserCurrentUrl: String = "https://m.youtube.com",
    val isAnalyzing: Boolean = false,
    val errorMessage: String? = null,
    val videoInfo: VideoInfoUi? = null,
    val downloadOptions: DownloadOptions = DownloadOptions(),
    val editorMedia: EditorMediaUi? = null,
    val editOptions: EditOptions = EditOptions(),
    val tasks: List<MediaTaskUi> = emptyList(),
    val toastMessage: String? = null,
    val isUpdatingEngine: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var lastHandledClipboardUrl: String? = null

    init {
        scanSavedFiles()
    }

    fun showToast(msg: String) {
        _ui.update { it.copy(toastMessage = msg) }
    }

    fun clearToast() {
        _ui.update { it.copy(toastMessage = null) }
    }

    fun setTab(tab: MainTab) {
        _ui.update { it.copy(tab = tab) }
    }

    fun toggleDarkMode() {
        _ui.update { it.copy(darkMode = !it.darkMode) }
    }

    fun toggleAutoAnalyzeClipboard(enabled: Boolean) {
        _ui.update { it.copy(autoAnalyzeClipboard = enabled) }
    }

    fun onUrlInputChange(text: String) {
        _ui.update { it.copy(urlInput = text, errorMessage = null) }
    }

    fun setDownloadMode(mode: MediaMode) {
        _ui.update { it.copy(downloadOptions = it.downloadOptions.copy(mode = mode)) }
    }

    fun updateDownloadOptions(transform: (DownloadOptions) -> DownloadOptions) {
        _ui.update { it.copy(downloadOptions = transform(it.downloadOptions)) }
    }

    fun updateEditOptions(transform: (EditOptions) -> EditOptions) {
        _ui.update { it.copy(editOptions = transform(it.editOptions)) }
    }

    /** Called when user shares a YouTube link to YT Studio or opens a link directly */
    fun handleSharedText(rawText: String?) {
        val extracted = YouTubeUrlExtractor.extract(rawText) ?: return
        lastHandledClipboardUrl = extracted
        _ui.update {
            it.copy(
                tab = MainTab.DOWNLOAD,
                urlInput = extracted,
                clipboardSuggestion = null,
                errorMessage = null,
            )
        }
        showToast("유튜브 링크를 자동으로 불러왔어요")
        analyzeUrl(extracted)
    }

    /** Called when app gains focus to auto-detect copied YouTube links */
    fun checkClipboardText(clipText: String?) {
        val extracted = YouTubeUrlExtractor.extract(clipText) ?: return
        if (extracted == lastHandledClipboardUrl) return
        lastHandledClipboardUrl = extracted
        if (!_ui.value.autoAnalyzeClipboard) return

        _ui.update {
            it.copy(
                clipboardSuggestion = extracted,
                clipboardTitle = null,
                clipboardThumb = null,
            )
        }
        // Enrich clipboard popup with real video title & thumbnail in background
        viewModelScope.launch {
            val status = YTStudioApp.engineStatus.first { it !is EngineStatus.Initializing }
            if (status !is EngineStatus.Ready) return@launch
            runCatching { MediaEngine.fetchVideoInfo(extracted) }.onSuccess { info ->
                _ui.update { st ->
                    if (st.clipboardSuggestion == extracted) {
                        st.copy(clipboardTitle = info.title, clipboardThumb = info.thumbnailUrl)
                    } else st
                }
            }
        }
    }

    fun acceptClipboardSuggestion() {
        val url = _ui.value.clipboardSuggestion ?: return
        _ui.update {
            it.copy(
                tab = MainTab.DOWNLOAD,
                urlInput = url,
                clipboardSuggestion = null,
                clipboardTitle = null,
                clipboardThumb = null,
                errorMessage = null,
            )
        }
        analyzeUrl(url)
    }

    fun dismissClipboardSuggestion() {
        _ui.update {
            it.copy(clipboardSuggestion = null, clipboardTitle = null, clipboardThumb = null)
        }
    }

    fun searchYouTube(overrideQuery: String? = null) {
        val q = (overrideQuery ?: _ui.value.searchQuery).trim()
        if (q.isBlank()) return
        _ui.update { it.copy(searchQuery = q, isSearching = true, errorMessage = null) }
        viewModelScope.launch {
            val status = YTStudioApp.engineStatus.first { it !is EngineStatus.Initializing }
            if (status is EngineStatus.Failed) {
                _ui.update { it.copy(isSearching = false, errorMessage = "엔진 초기화 실패: ${status.message}") }
                return@launch
            }
            try {
                val results = MediaEngine.searchYouTube(q, limit = 12)
                _ui.update { it.copy(isSearching = false, searchResults = results) }
            } catch (e: Exception) {
                _ui.update { it.copy(isSearching = false) }
                showToast("검색 실패: ${e.message ?: "네트워크를 확인해 주세요"}")
            }
        }
    }

    fun onSearchQueryChange(q: String) {
        _ui.update { it.copy(searchQuery = q) }
    }

    fun selectBrowseVideo(item: SearchResultUi) {
        _ui.update { it.copy(activeBrowseVideo = item) }
    }

    fun onBrowserUrlChanged(rawUrl: String?, pageTitle: String?) {
        val url = rawUrl ?: return
        val ytUrl = YouTubeUrlExtractor.extract(url)
        val cleanTitle = pageTitle
            ?.removeSuffix(" - YouTube")
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != "YouTube" }

        val videoItem = if (ytUrl != null && (ytUrl.contains("watch?") || ytUrl.contains("/shorts/") || ytUrl.contains("/live/") || ytUrl.contains("youtu.be/"))) {
            val vidId = Regex("""(?:v=|/shorts/|/live/|youtu\.be/)([A-Za-z0-9_-]{6,})""")
                .find(ytUrl)?.groupValues?.getOrNull(1) ?: ""
            SearchResultUi(
                id = vidId,
                title = cleanTitle ?: "현재 보고 있는 유튜브 영상",
                uploader = "YouTube",
                durationSec = 0,
                thumbnailUrl = if (vidId.isNotBlank()) "https://i.ytimg.com/vi/$vidId/hqdefault.jpg" else "",
                url = ytUrl,
            )
        } else null

        _ui.update {
            it.copy(
                browserCurrentUrl = url,
                activeBrowseVideo = videoItem,
            )
        }
    }

    fun openUrlForTrim(url: String) {
        _ui.update {
            it.copy(
                tab = MainTab.DOWNLOAD,
                urlInput = url,
                clipboardSuggestion = null,
                clipboardTitle = null,
                clipboardThumb = null,
                errorMessage = null,
            )
        }
        analyzeUrl(url)
    }

    fun quickDownloadUrl(url: String, title: String?, thumb: String?, durationSec: Int, mode: MediaMode) {
        val taskId = UUID.randomUUID().toString().take(10)
        val ext = if (mode == MediaMode.AUDIO) "mp3" else "mp4"
        val opts = DownloadOptions(
            mode = mode,
            audioFormat = "mp3",
            audioBitrate = "320",
            videoFormat = "mp4",
            videoQuality = "1080",
            embedThumbnail = true,
            embedMetadata = true,
        )
        val videoStub = VideoInfoUi(
            id = "",
            url = url,
            title = title?.takeIf { it.isNotBlank() } ?: "YouTube_${taskId}",
            uploader = "YouTube",
            durationSec = durationSec,
            thumbnailUrl = thumb ?: "",
            viewCount = null,
            videoHeights = listOf(1080, 720),
            chapters = emptyList(),
        )
        val task = MediaTaskUi(
            id = taskId,
            title = title?.takeIf { it.isNotBlank() } ?: url,
            thumbnailUrl = thumb ?: "",
            mode = mode,
            format = ext,
            status = TaskStatus.RUNNING,
            progress = 0f,
            stageLabel = "준비 중...",
        )
        _ui.update { it.copy(tasks = listOf(task) + it.tasks) }
        showToast("${ext.uppercase()} 다운로드를 시작했어요! 보관함에서 확인하세요")

        viewModelScope.launch {
            try {
                val status = YTStudioApp.engineStatus.first { it !is EngineStatus.Initializing }
                if (status is EngineStatus.Failed) throw IllegalStateException(status.message)
                val ctx = getApplication<Application>()
                val realVideo = if (title.isNullOrBlank()) {
                    runCatching { MediaEngine.fetchVideoInfo(url) }.getOrDefault(videoStub)
                } else videoStub
                val file = MediaEngine.downloadYouTube(ctx, taskId, realVideo, opts) { pct, stage ->
                    updateTask(taskId) {
                        it.copy(
                            status = if (pct >= 98f) TaskStatus.PROCESSING else TaskStatus.RUNNING,
                            progress = pct,
                            stageLabel = stage,
                        )
                    }
                }
                val savedDir = MediaStoreHelper.exportToGalleryAndMusic(
                    ctx,
                    file,
                    isAudio = mode == MediaMode.AUDIO
                )
                updateTask(taskId) {
                    it.copy(
                        title = file.name,
                        status = TaskStatus.COMPLETED,
                        progress = 100f,
                        stageLabel = "저장 완료 ($savedDir)",
                        localPath = file.absolutePath,
                        savedDisplayPath = savedDir,
                        fileSizeBytes = file.length(),
                    )
                }
                showToast("저장 완료! ($savedDir)")
            } catch (e: Exception) {
                val msg = e.message ?: "알 수 없는 오류"
                val cancelled = msg.contains("cancel", ignoreCase = true) || msg.contains("interrupt", ignoreCase = true)
                updateTask(taskId) {
                    it.copy(
                        status = if (cancelled) TaskStatus.CANCELLED else TaskStatus.ERROR,
                        stageLabel = if (cancelled) "취소됨" else "오류 발생",
                        error = if (cancelled) null else msg.take(220),
                    )
                }
            }
        }
    }

    fun analyzeUrl(overrideUrl: String? = null) {
        val raw = (overrideUrl ?: _ui.value.urlInput).trim()
        val url = YouTubeUrlExtractor.extract(raw) ?: raw
        if (url.isBlank()) {
            _ui.update { it.copy(errorMessage = "유튜브 링크를 먼저 입력해 주세요.") }
            return
        }
        _ui.update { it.copy(urlInput = url, isAnalyzing = true, errorMessage = null) }
        viewModelScope.launch {
            val status = YTStudioApp.engineStatus.first { it !is EngineStatus.Initializing }
            if (status is EngineStatus.Failed) {
                _ui.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = "엔진 초기화 실패: ${status.message}",
                    )
                }
                return@launch
            }
            try {
                val info = MediaEngine.fetchVideoInfo(url)
                val dur = info.durationSec.toFloat().coerceAtLeast(1f)
                _ui.update { state ->
                    val bestHeight = info.videoHeights.firstOrNull { it <= 1080 }
                        ?: info.videoHeights.firstOrNull()
                        ?: 1080
                    state.copy(
                        isAnalyzing = false,
                        videoInfo = info,
                        downloadOptions = state.downloadOptions.copy(
                            videoQuality = bestHeight.toString(),
                            trimEnabled = false,
                            startSec = 0f,
                            endSec = dur,
                            customFilename = "",
                        ),
                    )
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = "영상 정보를 불러오지 못했어요: ${e.message ?: "링크를 확인해 주세요"}",
                    )
                }
            }
        }
    }

    fun startDownload() {
        val video = _ui.value.videoInfo ?: return
        val opts = _ui.value.downloadOptions
        if (opts.trimEnabled && opts.endSec <= opts.startSec) {
            _ui.update { it.copy(errorMessage = "종료 시간은 시작 시간보다 뒤로 설정해 주세요.") }
            return
        }

        val taskId = UUID.randomUUID().toString().take(10)
        val ext = if (opts.mode == MediaMode.AUDIO) opts.audioFormat else opts.videoFormat
        val trimLabel = if (opts.trimEnabled) {
            "${formatTimeSec(opts.startSec)} ~ ${formatTimeSec(opts.endSec)}"
        } else null

        val task = MediaTaskUi(
            id = taskId,
            title = opts.customFilename.ifBlank { video.title },
            thumbnailUrl = video.thumbnailUrl,
            mode = opts.mode,
            format = ext,
            trimLabel = trimLabel,
            speed = opts.speed,
            status = TaskStatus.RUNNING,
            progress = 0f,
            stageLabel = "준비 중...",
        )
        _ui.update { it.copy(tasks = listOf(task) + it.tasks, errorMessage = null) }
        showToast("다운로드를 시작했어요! 보관함에서 확인하세요")

        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val file = MediaEngine.downloadYouTube(ctx, taskId, video, opts) { pct, stage ->
                    updateTask(taskId) {
                        it.copy(
                            status = if (pct >= 98f) TaskStatus.PROCESSING else TaskStatus.RUNNING,
                            progress = pct,
                            stageLabel = stage,
                        )
                    }
                }
                val savedDir = MediaStoreHelper.exportToGalleryAndMusic(
                    ctx,
                    file,
                    isAudio = opts.mode == MediaMode.AUDIO
                )
                updateTask(taskId) {
                    it.copy(
                        title = file.name,
                        status = TaskStatus.COMPLETED,
                        progress = 100f,
                        stageLabel = "저장 완료 ($savedDir)",
                        localPath = file.absolutePath,
                        savedDisplayPath = savedDir,
                        fileSizeBytes = file.length(),
                    )
                }
                showToast("저장 완료! ($savedDir)")
            } catch (e: Exception) {
                val msg = e.message ?: "알 수 없는 오류"
                val cancelled = msg.contains("cancel", ignoreCase = true) || msg.contains("interrupt", ignoreCase = true)
                updateTask(taskId) {
                    it.copy(
                        status = if (cancelled) TaskStatus.CANCELLED else TaskStatus.ERROR,
                        stageLabel = if (cancelled) "취소됨" else "오류 발생",
                        error = if (cancelled) null else msg.take(220),
                    )
                }
            }
        }
    }

    fun loadLocalUriIntoEditor(uri: Uri) {
        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val copied = withContext(Dispatchers.IO) {
                    MediaStoreHelper.copyUriToWorkspace(ctx, uri)
                }
                loadLocalFileIntoEditor(copied)
            } catch (e: Exception) {
                showToast("파일을 열지 못했어요: ${e.message}")
            }
        }
    }

    fun loadTaskIntoEditor(task: MediaTaskUi) {
        val path = task.localPath ?: return
        val file = File(path)
        if (!file.exists()) {
            showToast("파일이 삭제되었거나 찾을 수 없어요")
            return
        }
        loadLocalFileIntoEditor(file)
    }

    private fun loadLocalFileIntoEditor(file: File) {
        viewModelScope.launch {
            val probed = withContext(Dispatchers.IO) { MediaEngine.probeLocalFile(file) }
            val defaultOutMode = if (probed.isVideo) EditorOutputMode.VIDEO else EditorOutputMode.AUDIO
            val defaultFmt = if (probed.isVideo) "mp4" else "mp3"
            val defaultQuality = if (probed.isVideo) "original" else "320"
            _ui.update {
                it.copy(
                    tab = MainTab.EDITOR,
                    editorMedia = probed,
                    editOptions = EditOptions(
                        outputMode = defaultOutMode,
                        format = defaultFmt,
                        quality = defaultQuality,
                        trimEnabled = true,
                        startSec = 0f,
                        endSec = probed.durationSec,
                    ),
                )
            }
            showToast("편집기로 불러왔어요")
        }
    }

    fun startEditProcess() {
        val media = _ui.value.editorMedia ?: return
        val opts = _ui.value.editOptions
        if (opts.trimEnabled && opts.endSec <= opts.startSec) {
            showToast("종료 시간은 시작 시간보다 뒤로 설정해 주세요")
            return
        }

        val inputFile = File(media.path)
        if (!inputFile.exists()) {
            showToast("원본 파일을 찾을 수 없어요")
            return
        }

        val taskId = UUID.randomUUID().toString().take(10)
        val outExt = if (opts.outputMode == EditorOutputMode.GIF) "gif" else opts.format
        val outMediaMode = if (opts.outputMode == EditorOutputMode.AUDIO) MediaMode.AUDIO else MediaMode.VIDEO
        val trimLabel = if (opts.trimEnabled) {
            "${formatTimeSec(opts.startSec)} ~ ${formatTimeSec(opts.endSec)}"
        } else null

        val task = MediaTaskUi(
            id = taskId,
            title = "[편집] ${opts.customFilename.ifBlank { inputFile.nameWithoutExtension }}",
            mode = outMediaMode,
            format = outExt,
            trimLabel = trimLabel,
            speed = opts.speed,
            status = TaskStatus.PROCESSING,
            progress = 1f,
            stageLabel = "편집 변환 중...",
        )
        _ui.update { it.copy(tasks = listOf(task) + it.tasks, tab = MainTab.LIBRARY) }
        showToast("편집을 시작했어요!")

        viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val outFile = MediaEngine.editMedia(ctx, inputFile, media, opts) { pct, stage ->
                    updateTask(taskId) { it.copy(progress = pct, stageLabel = stage) }
                }
                val savedDir = MediaStoreHelper.exportToGalleryAndMusic(
                    ctx,
                    outFile,
                    isAudio = outMediaMode == MediaMode.AUDIO
                )
                updateTask(taskId) {
                    it.copy(
                        title = outFile.name,
                        status = TaskStatus.COMPLETED,
                        progress = 100f,
                        stageLabel = "편집 완료 ($savedDir)",
                        localPath = outFile.absolutePath,
                        savedDisplayPath = savedDir,
                        fileSizeBytes = outFile.length(),
                    )
                }
                showToast("편집 저장 완료! ($savedDir)")
            } catch (e: Exception) {
                updateTask(taskId) {
                    it.copy(
                        status = TaskStatus.ERROR,
                        stageLabel = "편집 오류",
                        error = e.message?.take(220) ?: "알 수 없는 오류",
                    )
                }
            }
        }
    }

    fun cancelTask(taskId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { YoutubeDL.getInstance().destroyProcessById(taskId) }
            updateTask(taskId) {
                it.copy(status = TaskStatus.CANCELLED, stageLabel = "취소됨")
            }
        }
    }

    fun deleteTask(task: MediaTaskUi) {
        task.localPath?.let { runCatching { File(it).delete() } }
        _ui.update { state -> state.copy(tasks = state.tasks.filterNot { it.id == task.id }) }
        showToast("목록에서 삭제했어요")
    }

    fun updateYtDlpEngine() {
        if (_ui.value.isUpdatingEngine) return
        _ui.update { it.copy(isUpdatingEngine = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(
                    getApplication(),
                    YoutubeDL.UpdateChannel._STABLE
                )
                withContext(Dispatchers.Main) {
                    _ui.update { it.copy(isUpdatingEngine = false) }
                    showToast(
                        if (status == YoutubeDL.UpdateStatus.DONE) "yt-dlp를 최신 버전으로 업데이트했어요"
                        else "이미 최신 버전이에요"
                    )
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _ui.update { it.copy(isUpdatingEngine = false) }
                    showToast("업데이트 실패: ${e.message}")
                }
            }
        }
    }

    private fun scanSavedFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = MediaStoreHelper.appMediaDir(getApplication())
            val existing = dir.listFiles()
                ?.filter { it.isFile && it.length() > 0 }
                ?.sortedByDescending { it.lastModified() }
                ?.map { file ->
                    val ext = file.extension.lowercase()
                    val isAudio = ext in setOf("mp3", "m4a", "wav", "flac", "opus", "ogg")
                    MediaTaskUi(
                        id = "file_${file.name.hashCode()}",
                        title = file.name,
                        mode = if (isAudio) MediaMode.AUDIO else MediaMode.VIDEO,
                        format = ext,
                        status = TaskStatus.COMPLETED,
                        progress = 100f,
                        stageLabel = "저장됨",
                        localPath = file.absolutePath,
                        fileSizeBytes = file.length(),
                        createdAt = file.lastModified(),
                    )
                } ?: emptyList()
            _ui.update { it.copy(tasks = existing) }
        }
    }

    private fun updateTask(id: String, transform: (MediaTaskUi) -> MediaTaskUi) {
        _ui.update { state ->
            state.copy(tasks = state.tasks.map { if (it.id == id) transform(it) else it })
        }
    }
}
