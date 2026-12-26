package com.ytstudio.app

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowseScreen(
    ui: UiState,
    engineStatus: EngineStatus,
    vm: MainViewModel,
) {
    val tds = LocalTdsColors.current
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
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
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = tds.blue500)
                    Text("엔진을 준비하고 있어요...", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tds.blue500)
                }
            }
        }

        // Search Hero Card
        TdsCard {
            Text("유튜브 바로 검색 · 재생", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "앱 안에서 바로 검색해 보면서 우측 하단 플로팅 버튼으로 즉시 MP3 · MP4를 받을 수 있어요.",
                fontSize = 13.sp,
                color = tds.textMuted,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = ui.searchQuery,
                    onValueChange = { vm.onSearchQueryChange(it) },
                    placeholder = { Text("노래, 가수, 영상 검색...", fontSize = 14.sp, color = tds.textMuted) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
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
                    keyboardActions = KeyboardActions(onSearch = { vm.searchYouTube() }),
                )
                TdsPrimaryButton(
                    text = if (ui.isSearching) "..." else "검색",
                    onClick = { vm.searchYouTube() },
                    loading = ui.isSearching,
                    enabled = engineStatus is EngineStatus.Ready,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "🎵 인기 음악" to "최신 인기 음악 플레이리스트",
                    "🔥 K-POP" to "K-POP 최신곡 MV",
                    "🎧 로파이" to "작업할 때 듣기 좋은 로파이",
                    "🎻 OST" to "영화 OST 명곡 모음",
                    "⚡ 운동 BGM" to "운동할 때 듣는 신나는 노래",
                ).forEach { (label, query) ->
                    TdsChip(
                        label = label,
                        selected = ui.searchQuery == query,
                        onClick = { vm.searchYouTube(query) },
                    )
                }
            }
        }

        // Active Embedded YouTube Player
        val active = ui.activeBrowseVideo
        if (active != null) {
            TdsCard(padding = PaddingValues(14.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black),
                ) {
                    key(active.id) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    webViewClient = WebViewClient()
                                    webChromeClient = WebChromeClient()
                                    loadUrl("https://www.youtube.com/embed/${active.id}?autoplay=1&playsinline=1&rel=0")
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    active.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = tds.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${active.uploader}${if (active.durationSec > 0) " · ${formatTimeSec(active.durationSec.toFloat())}" else ""}",
                    fontSize = 12.sp,
                    color = tds.textMuted,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TdsWeakButton(
                        "🎵 MP3 받기",
                        onClick = { vm.quickDownloadUrl(active.url, active.title, active.thumbnailUrl, active.durationSec, MediaMode.AUDIO) },
                        blueTint = true,
                        modifier = Modifier.weight(1f),
                    )
                    TdsWeakButton(
                        "🎬 MP4 받기",
                        onClick = { vm.quickDownloadUrl(active.url, active.title, active.thumbnailUrl, active.durationSec, MediaMode.VIDEO) },
                        modifier = Modifier.weight(1f),
                    )
                    TdsWeakButton(
                        "✂️ 구간",
                        onClick = { vm.openUrlForTrim(active.url) },
                    )
                }
            }
        }

        // Search Results
        if (ui.searchResults.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("검색 결과", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
                Surface(shape = RoundedCornerShape(999.dp), color = tds.blue50) {
                    Text(
                        "${ui.searchResults.size}",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = tds.blue500,
                    )
                }
            }

            ui.searchResults.forEach { item ->
                TdsCard(padding = PaddingValues(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.selectBrowseVideo(item) },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 116.dp, height = 66.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black),
                        ) {
                            AsyncImage(
                                model = item.thumbnailUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (item.durationSec > 0) {
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = Color.Black.copy(alpha = 0.78f),
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                                ) {
                                    Text(
                                        formatTimeSec(item.durationSec.toFloat()),
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = tds.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 18.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                item.uploader,
                                fontSize = 12.sp,
                                color = tds.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TdsWeakButton(
                            "▶ 재생",
                            onClick = { vm.selectBrowseVideo(item) },
                            modifier = Modifier.weight(1f),
                        )
                        TdsWeakButton(
                            "🎵 MP3",
                            onClick = { vm.quickDownloadUrl(item.url, item.title, item.thumbnailUrl, item.durationSec, MediaMode.AUDIO) },
                            blueTint = true,
                            modifier = Modifier.weight(1f),
                        )
                        TdsWeakButton(
                            "🎬 MP4",
                            onClick = { vm.quickDownloadUrl(item.url, item.title, item.thumbnailUrl, item.durationSec, MediaMode.VIDEO) },
                            modifier = Modifier.weight(1f),
                        )
                        TdsWeakButton(
                            "✂️",
                            onClick = { vm.openUrlForTrim(item.url) },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(72.dp))
    }
}
