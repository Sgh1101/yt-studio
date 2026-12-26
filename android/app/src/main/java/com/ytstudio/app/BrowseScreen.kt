package com.ytstudio.app

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowseScreen(
    ui: UiState,
    engineStatus: EngineStatus,
    vm: MainViewModel,
) {
    val tds = LocalTdsColors.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var pageProgress by remember { mutableIntStateOf(100) }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact Browser Navigation Bar
        Surface(color = tds.card, shadowElevation = 1.dp) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    NavMiniBtn("◀", enabled = canGoBack) { webViewRef?.goBack() }
                    NavMiniBtn("🏠") { webViewRef?.loadUrl("https://m.youtube.com") }
                    NavMiniBtn("↻") { webViewRef?.reload() }

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (ui.activeBrowseVideo != null) tds.blue50 else tds.subtle,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = ui.activeBrowseVideo?.title ?: "m.youtube.com",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            fontSize = 12.sp,
                            fontWeight = if (ui.activeBrowseVideo != null) FontWeight.Bold else FontWeight.Medium,
                            color = if (ui.activeBrowseVideo != null) tds.blue500 else tds.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (pageProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = tds.blue500,
                        trackColor = Color.Transparent,
                    )
                }
            }
        }

        // Full Real YouTube WebView
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            pageProgress = newProgress
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                            super.doUpdateVisitedHistory(view, url, isReload)
                            canGoBack = view?.canGoBack() == true
                            vm.onBrowserUrlChanged(url, view?.title)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            canGoBack = view?.canGoBack() == true
                            vm.onBrowserUrlChanged(url, view?.title)
                        }
                    }

                    loadUrl("https://m.youtube.com")
                    webViewRef = this
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }
}

@Composable
private fun NavMiniBtn(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tds = LocalTdsColors.current
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = tds.control,
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 13.sp,
                color = if (enabled) tds.textPrimary else tds.textMuted.copy(alpha = 0.4f),
            )
        }
    }
}
