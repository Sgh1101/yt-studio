package com.ytstudio.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.abs

@Composable
fun DownloadScreen(
    ui: UiState,
    engineStatus: EngineStatus,
    vm: MainViewModel,
) {
    val tds = LocalTdsColors.current
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Engine Initializing Banner
        if (engineStatus is EngineStatus.Initializing) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tds.blue50,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = tds.blue500,
                    )
                    Text(
                        "처음 실행 시 다운로드 엔진을 준비하고 있어요...",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tds.blue500,
                    )
                }
            }
        }

        // Auto-detected Clipboard Link Banner
        if (ui.clipboardSuggestion != null) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = tds.blue50,
                border = BorderStroke(1.dp, tds.blue500.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "복사한 유튜브 링크를 발견했어요",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = tds.blue500,
                    )
                    Text(
                        ui.clipboardSuggestion,
                        fontSize = 12.sp,
                        color = tds.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TdsWeakButton("바로 불러오기", onClick = { vm.acceptClipboardSuggestion() }, blueTint = true)
                        TdsWeakButton("닫기", onClick = { vm.dismissClipboardSuggestion() })
                    }
                }
            }
        }

        // Hero URL & Mode Card
        TdsCard {
            Text(
                "어떤 유튜브를 받아볼까요?",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = tds.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "유튜브 앱에서 '공유 → YT Studio' 하거나 링크를 복사하면 자동으로 인식해요.",
                fontSize = 13.sp,
                color = tds.textMuted,
                lineHeight = 18.sp,
            )

            Spacer(Modifier.height(16.dp))

            // Prominent Audio vs Video Mode Cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickModeCard(
                    title = "음원으로 받기",
                    sub = "MP3 · WAV · FLAC",
                    emoji = "🎵",
                    selected = ui.downloadOptions.mode == MediaMode.AUDIO,
                    onClick = { vm.setDownloadMode(MediaMode.AUDIO) },
                    modifier = Modifier.weight(1f),
                )
                QuickModeCard(
                    title = "영상으로 받기",
                    sub = "MP4 · 고화질",
                    emoji = "🎬",
                    selected = ui.downloadOptions.mode == MediaMode.VIDEO,
                    onClick = { vm.setDownloadMode(MediaMode.VIDEO) },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(14.dp))

            // URL Input Field
            OutlinedTextField(
                value = ui.urlInput,
                onValueChange = { vm.onUrlInputChange(it) },
                placeholder = { Text("유튜브 링크 붙여넣기...", color = tds.textMuted, fontSize = 14.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tds.blue500,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = tds.card,
                    unfocusedContainerColor = tds.subtle,
                    focusedTextColor = tds.textPrimary,
                    unfocusedTextColor = tds.textPrimary,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.analyzeUrl() }),
                trailingIcon = {
                    TextButton(
                        onClick = {
                            val clip = clipboard.getText()?.text
                            if (!clip.isNullOrBlank()) {
                                val ext = YouTubeUrlExtractor.extract(clip) ?: clip
                                vm.onUrlInputChange(ext)
                                vm.analyzeUrl(ext)
                            }
                        }
                    ) {
                        Text("붙여넣기", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = tds.blue500)
                    }
                },
            )

            Spacer(Modifier.height(10.dp))

            TdsPrimaryButton(
                text = if (ui.isAnalyzing) "영상 분석 중..." else "불러오기",
                onClick = { vm.analyzeUrl() },
                loading = ui.isAnalyzing,
                enabled = engineStatus is EngineStatus.Ready,
                modifier = Modifier.fillMaxWidth(),
            )

            if (ui.errorMessage != null) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tds.red50,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        ui.errorMessage,
                        modifier = Modifier.padding(12.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tds.red500,
                    )
                }
            }
        }

        // Loaded Video Section
        val video = ui.videoInfo
        if (video != null) {
            val opts = ui.downloadOptions

            // Video Preview Card
            TdsCard(padding = PaddingValues(16.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF101218)),
                ) {
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.72f),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                    ) {
                        Text(
                            formatTimeSec(video.durationSec.toFloat()),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    video.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = tds.textPrimary,
                    lineHeight = 22.sp,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        append(video.uploader)
                        video.viewCount?.let { append(" · 조회수 ${"%,d".format(it)}회") }
                    },
                    fontSize = 13.sp,
                    color = tds.textMuted,
                )
            }

            // Format & Quality Card
            TdsCard {
                TdsSegmentedControl(
                    items = listOf("🎵 음원으로 받기", "🎬 영상으로 받기"),
                    selectedIndex = if (opts.mode == MediaMode.AUDIO) 0 else 1,
                    onSelect = { vm.setDownloadMode(if (it == 0) MediaMode.AUDIO else MediaMode.VIDEO) },
                )

                Spacer(Modifier.height(16.dp))

                if (opts.mode == MediaMode.AUDIO) {
                    Text("오디오 형식", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("mp3", "m4a", "wav", "flac", "opus").forEach { fmt ->
                            TdsChip(
                                label = fmt.uppercase(),
                                selected = opts.audioFormat == fmt,
                                onClick = { vm.updateDownloadOptions { it.copy(audioFormat = fmt) } },
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text("음질", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("320" to "320k 최고", "256" to "256k 고음질", "192" to "192k 표준", "128" to "128k 절약").forEach { (valStr, lbl) ->
                            TdsChip(
                                label = lbl,
                                selected = opts.audioBitrate == valStr,
                                onClick = { vm.updateDownloadOptions { it.copy(audioBitrate = valStr) } },
                            )
                        }
                    }
                } else {
                    Text("영상 형식", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("mp4", "mkv", "webm").forEach { fmt ->
                            TdsChip(
                                label = fmt.uppercase(),
                                selected = opts.videoFormat == fmt,
                                onClick = { vm.updateDownloadOptions { it.copy(videoFormat = fmt) } },
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text("해상도", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TdsChip(
                            label = "최고 화질",
                            selected = opts.videoQuality == "best",
                            onClick = { vm.updateDownloadOptions { it.copy(videoQuality = "best") } },
                        )
                        video.videoHeights.forEach { h ->
                            val lbl = if (h >= 2160) "${h}p 4K" else "${h}p"
                            TdsChip(
                                label = lbl,
                                selected = opts.videoQuality == h.toString(),
                                onClick = { vm.updateDownloadOptions { it.copy(videoQuality = h.toString()) } },
                            )
                        }
                    }
                }
            }

            // Trim Card
            val maxDur = video.durationSec.toFloat().coerceAtLeast(1f)
            TdsCard {
                TdsSwitchRow(
                    title = "✂️ 원하는 구간만 자르기",
                    subtitle = if (opts.trimEnabled) {
                        "${formatTimeSec(opts.startSec)} ~ ${formatTimeSec(opts.endSec)} (${formatTimeSec(opts.endSec - opts.startSec)})"
                    } else {
                        "전체 길이 ${formatTimeSec(maxDur)}"
                    },
                    checked = opts.trimEnabled,
                    onCheckedChange = { on -> vm.updateDownloadOptions { it.copy(trimEnabled = on) } },
                )

                if (opts.trimEnabled) {
                    Spacer(Modifier.height(8.dp))
                    RangeSlider(
                        value = opts.startSec.coerceIn(0f, maxDur)..opts.endSec.coerceIn(0f, maxDur),
                        onValueChange = { r ->
                            vm.updateDownloadOptions {
                                it.copy(
                                    startSec = r.start,
                                    endSec = r.endInclusive.coerceAtLeast(r.start + 1f).coerceAtMost(maxDur),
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
                        TimeStepper(
                            label = "시작",
                            sec = opts.startSec,
                            onAdjust = { delta ->
                                vm.updateDownloadOptions {
                                    it.copy(startSec = (it.startSec + delta).coerceIn(0f, (it.endSec - 1f).coerceAtLeast(0f)))
                                }
                            },
                        )
                        TimeStepper(
                            label = "종료",
                            sec = opts.endSec,
                            onAdjust = { delta ->
                                vm.updateDownloadOptions {
                                    it.copy(endSec = (it.endSec + delta).coerceIn((it.startSec + 1f).coerceAtMost(maxDur), maxDur))
                                }
                            },
                        )
                    }
                }
            }

            // Extra Effects & Filename Card
            TdsCard {
                Text("추가 설정", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
                Spacer(Modifier.height(10.dp))
                TdsSwitchRow(
                    title = "앨범 아트(썸네일) 넣기",
                    checked = opts.embedThumbnail,
                    onCheckedChange = { v -> vm.updateDownloadOptions { it.copy(embedThumbnail = v) } },
                )
                TdsSwitchRow(
                    title = "제목 · 아티스트 정보 저장",
                    checked = opts.embedMetadata,
                    onCheckedChange = { v -> vm.updateDownloadOptions { it.copy(embedMetadata = v) } },
                )
                TdsSwitchRow(
                    title = "시작 · 끝 부드럽게 (페이드)",
                    checked = opts.audioFade,
                    onCheckedChange = { v -> vm.updateDownloadOptions { it.copy(audioFade = v) } },
                )
                TdsSwitchRow(
                    title = "음량 크기 균일하게 맞추기",
                    checked = opts.normalizeAudio,
                    onCheckedChange = { v -> vm.updateDownloadOptions { it.copy(normalizeAudio = v) } },
                )

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                    onValueChange = { s -> vm.updateDownloadOptions { it.copy(speed = (s * 20).toInt() / 20f) } },
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(thumbColor = tds.blue500, activeTrackColor = tds.blue500),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { sp ->
                        TdsChip(
                            label = "${sp}x",
                            selected = abs(opts.speed - sp) < 0.02f,
                            onClick = { vm.updateDownloadOptions { it.copy(speed = sp) } },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = opts.customFilename,
                    onValueChange = { name -> vm.updateDownloadOptions { it.copy(customFilename = name) } },
                    placeholder = { Text("저장할 파일 이름 (비우면 유튜브 제목)", fontSize = 13.sp, color = tds.textMuted) },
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
                val fmtLabel = if (opts.mode == MediaMode.AUDIO) opts.audioFormat.uppercase() else opts.videoFormat.uppercase()
                val trimTag = if (opts.trimEnabled) " 구간" else ""
                TdsPrimaryButton(
                    text = "${fmtLabel}${trimTag}으로 바로 받기",
                    onClick = { vm.startDownload() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Auto Link Setting Card (Compact Footer)
        TdsCard(padding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)) {
            TdsSwitchRow(
                title = "클립보드 유튜브 링크 자동 인식",
                subtitle = "앱을 열면 복사한 유튜브 링크를 자동으로 불러와요",
                checked = ui.autoAnalyzeClipboard,
                onCheckedChange = { vm.toggleAutoAnalyzeClipboard(it) },
            )
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun QuickModeCard(
    title: String,
    sub: String,
    emoji: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tds = LocalTdsColors.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) tds.blue50 else tds.subtle,
        border = BorderStroke(if (selected) 1.8.dp else 1.dp, if (selected) tds.blue500 else Color.Transparent),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(emoji, fontSize = 20.sp)
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (selected) tds.blue500 else tds.control),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
            Text(sub, fontSize = 11.sp, color = tds.textMuted)
        }
    }
}

@Composable
fun TimeStepper(
    label: String,
    sec: Float,
    onAdjust: (Float) -> Unit,
) {
    val tds = LocalTdsColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 11.sp, color = tds.textMuted, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TdsWeakButton("-5s", onClick = { onAdjust(-5f) })
            Text(
                formatTimeSec(sec),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = tds.textPrimary,
            )
            TdsWeakButton("+5s", onClick = { onAdjust(5f) })
        }
    }
}
