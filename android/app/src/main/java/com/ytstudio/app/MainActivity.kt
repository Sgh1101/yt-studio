package com.ytstudio.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)

        setContent {
            val ui by vm.ui.collectAsState()
            val engineStatus by YTStudioApp.engineStatus.collectAsState()

            YTStudioTheme(darkTheme = ui.darkMode) {
                MainScaffold(ui = ui, engineStatus = engineStatus, vm = vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            inspectClipboard()
        }
    }

    private fun inspectClipboard() {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            val clip = cm.primaryClip ?: return
            if (clip.itemCount > 0) {
                val text = clip.getItemAt(0).coerceToText(this)?.toString()
                vm.checkClipboardText(text)
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!shared.isNullOrBlank()) {
                    vm.handleSharedText(shared)
                }
            }
            Intent.ACTION_VIEW -> {
                val url = intent.dataString
                if (!url.isNullOrBlank()) {
                    vm.handleSharedText(url)
                }
            }
        }
    }
}

@Composable
private fun MainScaffold(
    ui: UiState,
    engineStatus: EngineStatus,
    vm: MainViewModel,
) {
    val tds = LocalTdsColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(ui.toastMessage) {
        val msg = ui.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        vm.clearToast()
    }

    Scaffold(
        containerColor = tds.canvas,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (tds.isDark) Color.White else Color(0xFF191F28),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Text(
                        data.visuals.message,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                        color = if (tds.isDark) Color(0xFF191F28) else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tds.canvas)
                    .statusBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(tds.blue500),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("▶", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("YT Studio", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
                    val (pillText, pillBg, pillFg) = when (engineStatus) {
                        is EngineStatus.Ready -> Triple("준비됨", tds.green50, tds.green600)
                        is EngineStatus.Initializing -> Triple("준비 중", tds.blue50, tds.blue500)
                        is EngineStatus.Failed -> Triple("오류", tds.red50, tds.red500)
                    }
                    Surface(shape = RoundedCornerShape(999.dp), color = pillBg) {
                        Text(
                            pillText,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = pillFg,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = tds.card,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable { vm.toggleDarkMode() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(if (ui.darkMode) "☀️" else "🌙", fontSize = 15.sp)
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = tds.card,
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    BottomTabItem(
                        emoji = "🔍",
                        label = "유튜브 탐색",
                        selected = ui.tab == MainTab.BROWSE,
                        onClick = { vm.setTab(MainTab.BROWSE) },
                        modifier = Modifier.weight(1f),
                    )
                    BottomTabItem(
                        emoji = "⬇️",
                        label = "링크 받기",
                        selected = ui.tab == MainTab.DOWNLOAD,
                        onClick = { vm.setTab(MainTab.DOWNLOAD) },
                        modifier = Modifier.weight(1f),
                    )
                    BottomTabItem(
                        emoji = "✂️",
                        label = "편집",
                        selected = ui.tab == MainTab.EDITOR,
                        onClick = { vm.setTab(MainTab.EDITOR) },
                        modifier = Modifier.weight(1f),
                    )
                    val activeCount = ui.tasks.count {
                        it.status == TaskStatus.RUNNING || it.status == TaskStatus.PROCESSING
                    }
                    BottomTabItem(
                        emoji = "📁",
                        label = if (activeCount > 0) "보관함($activeCount)" else "보관함",
                        selected = ui.tab == MainTab.LIBRARY,
                        onClick = { vm.setTab(MainTab.LIBRARY) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (ui.tab) {
                MainTab.BROWSE -> BrowseScreen(ui = ui, engineStatus = engineStatus, vm = vm)
                MainTab.DOWNLOAD -> DownloadScreen(ui = ui, engineStatus = engineStatus, vm = vm)
                MainTab.EDITOR -> EditorScreen(ui = ui, vm = vm)
                MainTab.LIBRARY -> LibraryScreen(ui = ui, vm = vm)
            }

            // Bottom-Right Floating Quick Download Button (when a video is active)
            val quickTarget = when (ui.tab) {
                MainTab.BROWSE -> ui.activeBrowseVideo
                MainTab.DOWNLOAD -> ui.videoInfo?.let {
                    SearchResultUi(it.id, it.title, it.uploader, it.durationSec, it.thumbnailUrl, it.url)
                }
                else -> null
            }
            var fabExpanded by remember { mutableStateOf(false) }

            if (quickTarget != null) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (fabExpanded) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = tds.card,
                            shadowElevation = 10.dp,
                            border = BorderStroke(1.dp, tds.border),
                            modifier = Modifier.width(216.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    quickTarget.title,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = tds.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                                TdsWeakButton(
                                    "🎵 MP3 (320k) 바로 받기",
                                    onClick = {
                                        fabExpanded = false
                                        vm.quickDownloadUrl(quickTarget.url, quickTarget.title, quickTarget.thumbnailUrl, quickTarget.durationSec, MediaMode.AUDIO)
                                    },
                                    blueTint = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                TdsWeakButton(
                                    "🎬 MP4 (1080p) 바로 받기",
                                    onClick = {
                                        fabExpanded = false
                                        vm.quickDownloadUrl(quickTarget.url, quickTarget.title, quickTarget.thumbnailUrl, quickTarget.durationSec, MediaMode.VIDEO)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                TdsWeakButton(
                                    "✂️ 구간 잘라서 받기",
                                    onClick = {
                                        fabExpanded = false
                                        vm.openUrlForTrim(quickTarget.url)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    ExtendedFloatingActionButton(
                        onClick = { fabExpanded = !fabExpanded },
                        containerColor = tds.blue500,
                        contentColor = Color.White,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(if (fabExpanded) "✕ 닫기" else "⬇ 바로 받기", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Compact Bottom-Right Clipboard Auto-Detect Popup ("다운로드할까요?")
            val clipUrl = ui.clipboardSuggestion
            if (clipUrl != null) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = 14.dp,
                            bottom = if (quickTarget != null) 80.dp else 14.dp,
                        )
                        .widthIn(max = 310.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = tds.card,
                    shadowElevation = 12.dp,
                    border = BorderStroke(1.5.dp, tds.blue500),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "🔗 복사한 유튜브를 받을까요?",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = tds.blue500,
                            )
                            Text(
                                "✕",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = tds.textMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { vm.dismissClipboardSuggestion() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!ui.clipboardThumb.isNullOrBlank()) {
                                AsyncImage(
                                    model = ui.clipboardThumb,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 52.dp, height = 34.dp)
                                        .clip(RoundedCornerShape(7.dp)),
                                )
                            }
                            Text(
                                ui.clipboardTitle ?: clipUrl,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tds.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TdsWeakButton(
                                "🎵 MP3",
                                onClick = {
                                    vm.quickDownloadUrl(clipUrl, ui.clipboardTitle, ui.clipboardThumb, 0, MediaMode.AUDIO)
                                    vm.dismissClipboardSuggestion()
                                },
                                blueTint = true,
                                modifier = Modifier.weight(1f),
                            )
                            TdsWeakButton(
                                "🎬 MP4",
                                onClick = {
                                    vm.quickDownloadUrl(clipUrl, ui.clipboardTitle, ui.clipboardThumb, 0, MediaMode.VIDEO)
                                    vm.dismissClipboardSuggestion()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            TdsWeakButton(
                                "✂️ 구간",
                                onClick = { vm.acceptClipboardSuggestion() },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomTabItem(
    emoji: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tds = LocalTdsColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(emoji, fontSize = 18.sp)
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) tds.blue500 else tds.textMuted,
        )
    }
}
