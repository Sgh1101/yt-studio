package com.ytstudio.app

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class EngineStatus {
    data object Initializing : EngineStatus()
    data class Ready(val ytdlpVersion: String) : EngineStatus()
    data class Failed(val message: String) : EngineStatus()
}

class YTStudioApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        initEngine()
    }

    fun initEngine() {
        _engineStatus.value = EngineStatus.Initializing
        appScope.launch {
            try {
                YoutubeDL.getInstance().init(this@YTStudioApp)
                FFmpeg.getInstance().init(this@YTStudioApp)
                val ver = runCatching { YoutubeDL.getInstance().version(this@YTStudioApp) }
                    .getOrNull() ?: "준비됨"
                _engineStatus.value = EngineStatus.Ready(ver)
            } catch (e: Exception) {
                Log.e("YTStudioApp", "Engine init failed", e)
                _engineStatus.value = EngineStatus.Failed(e.message ?: "엔진 초기화 실패")
            }
        }
    }

    companion object {
        private val _engineStatus = MutableStateFlow<EngineStatus>(EngineStatus.Initializing)
        val engineStatus: StateFlow<EngineStatus> = _engineStatus.asStateFlow()
    }
}
