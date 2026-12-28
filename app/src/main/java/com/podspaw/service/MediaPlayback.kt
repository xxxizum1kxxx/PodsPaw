package com.podspaw.service

import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.podspaw.data.DiagnosticsLog

/** Android media calls and their main-thread clock, isolated from wear and conversation decisions. */
internal interface MediaPlayback {
    fun now(): Long
    fun playing(): Boolean?
    fun dispatch(keyCode: Int): Boolean
    fun volume(): Int?
    fun maxVolume(): Int?
    fun setVolume(level: Int): Boolean
    fun schedule(step: Runnable, delayMs: Long = 0L)
    fun cancel(step: Runnable)
}

internal class AndroidMediaPlayback(private val audio: AudioManager) : MediaPlayback {
    private val handler = Handler(Looper.getMainLooper())

    override fun now() = SystemClock.elapsedRealtime()
    override fun playing() = runCatching { audio.isMusicActive }.getOrNull()
    override fun volume() = runCatching { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull()
    override fun maxVolume() = runCatching { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrNull()
    override fun setVolume(level: Int) =
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0) }.isSuccess

    override fun schedule(step: Runnable, delayMs: Long) {
        handler.postDelayed(step, delayMs)
    }

    override fun cancel(step: Runnable) {
        handler.removeCallbacks(step)
    }

    override fun dispatch(keyCode: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        return runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        }.onFailure { t ->
            DiagnosticsLog.log("Media", "Media key $keyCode failed: ${t.javaClass.simpleName}")
        }.isSuccess
    }
}
