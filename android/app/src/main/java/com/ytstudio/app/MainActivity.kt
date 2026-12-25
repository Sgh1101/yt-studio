package com.ytstudio.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    BottomTabItem(
                        emoji = "⬇️",
                        label = "유튜브 받기",
                        selected = ui.tab == MainTab.DOWNLOAD,
                        onClick = { vm.setTab(MainTab.DOWNLOAD) },
                        modifier = Modifier.weight(1f),
                    )
                    BottomTabItem(
                        emoji = "✂️",
                        label = "영상·음원 편집",
                        selected = ui.tab == MainTab.EDITOR,
                        onClick = { vm.setTab(MainTab.EDITOR) },
                        modifier = Modifier.weight(1f),
                    )
                    val activeCount = ui.tasks.count {
                        it.status == TaskStatus.RUNNING || it.status == TaskStatus.PROCESSING
                    }
                    BottomTabItem(
                        emoji = "📁",
                        label = if (activeCount > 0) "보관함 ($activeCount)" else "보관함",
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
                MainTab.DOWNLOAD -> DownloadScreen(ui = ui, engineStatus = engineStatus, vm = vm)
                MainTab.EDITOR -> EditorScreen(ui = ui, vm = vm)
                MainTab.LIBRARY -> LibraryScreen(ui = ui, vm = vm)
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
