package com.ytstudio.app

import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

@Composable
fun EditorScreen(
    ui: UiState,
    vm: MainViewModel,
) {
    val tds = LocalTdsColors.current
    val scroll = rememberScrollState()

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) vm.loadLocalUriIntoEditor(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val media = ui.editorMedia
        if (media == null) {
            TdsCard(padding = PaddingValues(28.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(tds.blue50),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("✂️", fontSize = 26.sp)
                    }
                    Text(
                        "영상 · 음원 편집 스튜디오",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = tds.textPrimary,
                    )
                    Text(
                        "구간 자르기, 배속, 볼륨, 9:16 쇼츠 크롭, 회전,\nGIF 움짤, 영상→MP3 추출까지 폰에서 바로 할 수 있어요.",
                        fontSize = 13.sp,
                        color = tds.textMuted,
                        textAlign = TextAlign.Center,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    TdsPrimaryButton(
                        text = "내 폰에서 파일 열기",
                        onClick = { picker.launch(arrayOf("video/*", "audio/*")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "또는 '보관함'에서 받은 파일의 [편집] 버튼을 눌러 바로 열 수 있어요",
                        fontSize = 12.sp,
                        color = tds.textMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            return
        }

        val opts = ui.editOptions
        val maxDur = media.durationSec.coerceAtLeast(1f)

        // Preview & File Info Card
        TdsCard(padding = PaddingValues(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        media.filename,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = tds.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            append(if (media.isVideo) "영상 ${media.width}×${media.height}" else "음원")
                            append(" · ${formatTimeSec(media.durationSec)}")
                            append(" · ${formatFileSize(media.sizeBytes)}")
                        },
                        fontSize = 12.sp,
                        color = tds.textMuted,
                    )
                }
                TdsWeakButton("파일 변경", onClick = { picker.launch(arrayOf("video/*", "audio/*")) })
            }

            Spacer(Modifier.height(12.dp))

            var currentPlaySec by remember(media.path) { mutableFloatStateOf(0f) }

            if (media.isVideo) {
                var videoViewRef by remember(media.path) { mutableStateOf<VideoView?>(null) }
                LaunchedEffect(videoViewRef) {
                    while (true) {
                        videoViewRef?.let { vv ->
                            runCatching {
                                if (vv.isPlaying) currentPlaySec = vv.currentPosition / 1000f
                            }
                        }
                        delay(250)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoPath(media.path)
                                val mc = MediaController(ctx)
                                mc.setAnchorView(this)
                                setMediaController(mc)
                                setOnPreparedListener { seekTo(100) }
                                videoViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TdsWeakButton(
                        "현재 위치 → 시작 (${formatTimeSec(currentPlaySec)})",
                        onClick = {
                            val pos = (videoViewRef?.currentPosition ?: 0) / 1000f
                            vm.updateEditOptions {
                                it.copy(trimEnabled = true, startSec = pos.coerceIn(0f, (it.endSec - 0.5f).coerceAtLeast(0f)))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        blueTint = true,
                    )
                    TdsWeakButton(
                        "현재 위치 → 종료",
                        onClick = {
                            val pos = (videoViewRef?.currentPosition ?: 0) / 1000f
                            vm.updateEditOptions {
                                it.copy(trimEnabled = true, endSec = pos.coerceIn((it.startSec + 0.5f).coerceAtMost(maxDur), maxDur))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                // Lightweight Audio Preview Player
                AudioPreviewBar(
                    file = File(media.path),
                    onSetStart = { pos ->
                        vm.updateEditOptions {
                            it.copy(trimEnabled = true, startSec = pos.coerceIn(0f, (it.endSec - 0.5f).coerceAtLeast(0f)))
                        }
                    },
                    onSetEnd = { pos ->
                        vm.updateEditOptions {
                            it.copy(trimEnabled = true, endSec = pos.coerceIn((it.startSec + 0.5f).coerceAtMost(maxDur), maxDur))
                        }
                    },
                )
            }
        }

        // Trim Card
        TdsCard {
            TdsSwitchRow(
                title = "✂️ 구간 자르기",
                subtitle = if (opts.trimEnabled) {
                    "${formatTimeSec(opts.startSec)} ~ ${formatTimeSec(opts.endSec)} (${formatTimeSec(opts.endSec - opts.startSec)})"
                } else {
                    "전체 구간 사용"
                },
                checked = opts.trimEnabled,
                onCheckedChange = { on -> vm.updateEditOptions { it.copy(trimEnabled = on) } },
            )
            if (opts.trimEnabled) {
                RangeSlider(
                    value = opts.startSec.coerceIn(0f, maxDur)..opts.endSec.coerceIn(0f, maxDur),
                    onValueChange = { r ->
                        vm.updateEditOptions {
                            it.copy(
                                startSec = r.start,
                                endSec = r.endInclusive.coerceAtLeast(r.start + 0.5f).coerceAtMost(maxDur),
                            )
                        }
                    },
                    valueRange = 0f..maxDur,
                    colors = SliderDefaults.colors(
                        thumbColor = tds.blue500,
                        activeTrackColor = tds.blue500,
                        inactiveTrackColor = tds.control,
                    ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TimeStepper("시작", opts.startSec) { delta ->
                        vm.updateEditOptions {
                            it.copy(startSec = (it.startSec + delta).coerceIn(0f, (it.endSec - 0.5f).coerceAtLeast(0f)))
                        }
                    }
                    TimeStepper("종료", opts.endSec) { delta ->
                        vm.updateEditOptions {
                            it.copy(endSec = (it.endSec + delta).coerceIn((it.startSec + 0.5f).coerceAtMost(maxDur), maxDur))
                        }
                    }
                }
            }
        }

        // Output Format Card
        TdsCard {
            val disabled = if (media.isVideo) emptySet() else setOf(0, 2)
            TdsSegmentedControl(
                items = listOf("🎬 영상 저장", "🎵 음원 추출", "🎞️ GIF 움짤"),
                selectedIndex = when (opts.outputMode) {
                    EditorOutputMode.VIDEO -> 0
                    EditorOutputMode.AUDIO -> 1
                    EditorOutputMode.GIF -> 2
                },
                disabledIndices = disabled,
                onSelect = { idx ->
                    val mode = when (idx) {
                        0 -> EditorOutputMode.VIDEO
                        1 -> EditorOutputMode.AUDIO
                        else -> EditorOutputMode.GIF
                    }
                    vm.updateEditOptions {
                        it.copy(
                            outputMode = mode,
                            format = when (mode) {
                                EditorOutputMode.VIDEO -> "mp4"
                                EditorOutputMode.AUDIO -> "mp3"
                                EditorOutputMode.GIF -> "gif"
                            },
                            quality = if (mode == EditorOutputMode.AUDIO) "320" else "original",
                        )
                    }
                },
            )

            if (opts.outputMode != EditorOutputMode.GIF) {
                Spacer(Modifier.height(14.dp))
                Text("저장 형식", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                Spacer(Modifier.height(8.dp))
                val fmts = if (opts.outputMode == EditorOutputMode.VIDEO) {
                    listOf("mp4", "mkv", "webm")
                } else {
                    listOf("mp3", "m4a", "wav", "flac", "opus")
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    fmts.forEach { f ->
                        TdsChip(
                            label = f.uppercase(),
                            selected = opts.format == f,
                            onClick = { vm.updateEditOptions { it.copy(format = f) } },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    if (opts.outputMode == EditorOutputMode.VIDEO) "해상도" else "음질",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tds.textSecondary,
                )
                Spacer(Modifier.height(8.dp))
                val qualities = if (opts.outputMode == EditorOutputMode.VIDEO) {
                    listOf("original" to "원본 유지", "1080" to "1080p", "720" to "720p", "480" to "480p")
                } else {
                    listOf("320" to "320k 최고", "256" to "256k", "192" to "192k", "128" to "128k")
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    qualities.forEach { (qVal, qLbl) ->
                        TdsChip(
                            label = qLbl,
                            selected = opts.quality == qVal,
                            onClick = { vm.updateEditOptions { it.copy(quality = qVal) } },
                        )
                    }
                }
            }
        }

        // Video-specific Transform Card
        if (opts.outputMode != EditorOutputMode.AUDIO && media.isVideo) {
            TdsCard {
                Text("영상 편집", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
                Spacer(Modifier.height(12.dp))
                Text("화면 비율 자르기 (크롭)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("original" to "원본", "16:9" to "16:9", "9:16" to "9:16 쇼츠", "1:1" to "1:1 정사각", "4:3" to "4:3").forEach { (v, l) ->
                        TdsChip(
                            label = l,
                            selected = opts.aspectCrop == v,
                            onClick = { vm.updateEditOptions { it.copy(aspectCrop = v) } },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("회전", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 90, 180, 270).forEach { deg ->
                        TdsChip(
                            label = "${deg}°",
                            selected = opts.rotate == deg,
                            onClick = { vm.updateEditOptions { it.copy(rotate = deg) } },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                TdsSwitchRow(
                    title = "좌우 반전 (거울 모드)",
                    checked = opts.flipH,
                    onCheckedChange = { v -> vm.updateEditOptions { it.copy(flipH = v) } },
                )
                if (opts.outputMode == EditorOutputMode.VIDEO) {
                    TdsSwitchRow(
                        title = "소리 제거 (음소거)",
                        checked = opts.mute,
                        onCheckedChange = { v -> vm.updateEditOptions { it.copy(mute = v) } },
                    )
                }
            }
        }

        // Speed & Sound Card
        TdsCard {
            Text("배속 · 사운드 편집", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("재생 배속", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                Text(
                    if (abs(opts.speed - 1f) < 0.01f) "1.0x (원본)" else String.format("%.2fx", opts.speed),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = tds.blue500,
                )
            }
            Slider(
                value = opts.speed,
                onValueChange = { s -> vm.updateEditOptions { it.copy(speed = (s * 20).toInt() / 20f) } },
                valueRange = 0.5f..2.0f,
                colors = SliderDefaults.colors(thumbColor = tds.blue500, activeTrackColor = tds.blue500),
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { sp ->
                    TdsChip(
                        label = "${sp}x",
                        selected = abs(opts.speed - sp) < 0.02f,
                        onClick = { vm.updateEditOptions { it.copy(speed = sp) } },
                    )
                }
            }

            if (opts.outputMode != EditorOutputMode.GIF && !opts.mute) {
                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("볼륨 크기", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                    Text("${(opts.volume * 100).toInt()}%", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = tds.blue500)
                }
                Slider(
                    value = opts.volume,
                    onValueChange = { v -> vm.updateEditOptions { it.copy(volume = (v * 20).toInt() / 20f) } },
                    valueRange = 0f..2.0f,
                    colors = SliderDefaults.colors(thumbColor = tds.blue500, activeTrackColor = tds.blue500),
                )
                TdsSwitchRow(
                    title = "시작 · 끝 부드럽게 (페이드)",
                    checked = opts.audioFade,
                    onCheckedChange = { v -> vm.updateEditOptions { it.copy(audioFade = v) } },
                )
                TdsSwitchRow(
                    title = "음량 균일하게 맞추기 (정규화)",
                    checked = opts.normalizeAudio,
                    onCheckedChange = { v -> vm.updateEditOptions { it.copy(normalizeAudio = v) } },
                )
                TdsSwitchRow(
                    title = "저음 강조 (Bass Boost)",
                    checked = opts.bassBoost,
                    onCheckedChange = { v -> vm.updateEditOptions { it.copy(bassBoost = v) } },
                )
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = opts.customFilename,
                onValueChange = { n -> vm.updateEditOptions { it.copy(customFilename = n) } },
                placeholder = { Text("저장할 파일 이름 (비우면 원본이름_편집)", fontSize = 13.sp, color = tds.textMuted) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tds.blue500,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = tds.card,
                    unfocusedContainerColor = tds.subtle,
                    focusedTextColor = tds.textPrimary,
                    unfocusedTextColor = tds.textPrimary,
                ),
            )

            Spacer(Modifier.height(16.dp))
            val btnText = when (opts.outputMode) {
                EditorOutputMode.VIDEO -> "편집한 영상 저장하기"
                EditorOutputMode.AUDIO -> "편집한 음원 저장하기"
                EditorOutputMode.GIF -> "GIF 움짤로 저장하기"
            }
            TdsPrimaryButton(
                text = btnText,
                onClick = { vm.startEditProcess() },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun AudioPreviewBar(
    file: File,
    onSetStart: (Float) -> Unit,
    onSetEnd: (Float) -> Unit,
) {
    val tds = LocalTdsColors.current
    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }
    var posSec by remember(file.absolutePath) { mutableFloatStateOf(0f) }
    var durSec by remember(file.absolutePath) { mutableFloatStateOf(1f) }

    val player = remember(file.absolutePath) {
        MediaPlayer().apply {
            runCatching {
                setDataSource(file.absolutePath)
                prepare()
                durSec = (duration / 1000f).coerceAtLeast(1f)
            }
        }
    }

    DisposableEffect(player) {
        onDispose {
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
    }

    LaunchedEffect(player, isPlaying) {
        while (isPlaying) {
            runCatching {
                posSec = player.currentPosition / 1000f
                if (!player.isPlaying) isPlaying = false
            }
            delay(200)
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tds.subtle,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TdsWeakButton(
                    text = if (isPlaying) "⏸ 일시정지" else "▶ 미리듣기",
                    onClick = {
                        runCatching {
                            if (player.isPlaying) {
                                player.pause()
                                isPlaying = false
                            } else {
                                player.start()
                                isPlaying = true
                            }
                        }
                    },
                    blueTint = true,
                )
                Text(
                    "${formatTimeSec(posSec)} / ${formatTimeSec(durSec)}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = tds.textPrimary,
                )
            }
            Slider(
                value = posSec.coerceIn(0f, durSec),
                onValueChange = { v ->
                    posSec = v
                    runCatching { player.seekTo((v * 1000).toInt()) }
                },
                valueRange = 0f..durSec,
                colors = SliderDefaults.colors(thumbColor = tds.blue500, activeTrackColor = tds.blue500),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TdsWeakButton("현재 위치 → 시작", onClick = { onSetStart(posSec) }, modifier = Modifier.weight(1f))
                TdsWeakButton("현재 위치 → 종료", onClick = { onSetEnd(posSec) }, modifier = Modifier.weight(1f))
            }
        }
    }
}
