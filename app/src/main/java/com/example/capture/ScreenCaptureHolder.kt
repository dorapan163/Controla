package com.example.capture

import com.example.model.CaptureFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Shared state holder connecting ScreenCaptureService (MediaProjection) and AgentEngine.
 */
object ScreenCaptureHolder {
    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    private val _latestFrame = MutableStateFlow<CaptureFrame?>(null)
    val latestFrame: StateFlow<CaptureFrame?> = _latestFrame.asStateFlow()

    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()

    var targetWidth: Int = 540
    var jpegQuality: Int = 72

    fun setCapturing(active: Boolean) {
        _isCapturing.value = active
        if (active) _lastError.value = ""
    }

    fun setError(message: String) {
        _lastError.value = message
    }

    fun publishFrame(frame: CaptureFrame) {
        _latestFrame.value = frame
    }

    fun clearFrame() {
        _latestFrame.value = null
    }

    /**
     * Computes percentage visual difference between two 16x16 luma signatures (0f..100f).
     * Inspired by esp32-iphone-agent closed-loop frame verification.
     */
    fun computeDiffPercent(before: CaptureFrame?, after: CaptureFrame?): Float {
        if (before == null || after == null) return 0f
        val a = before.signature
        val b = after.signature
        val count = minOf(a.size, b.size)
        if (count == 0) return 0f
        var sum = 0L
        for (i in 0 until count) {
            sum += abs((a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF))
        }
        return ((sum.toFloat() / (count * 255f)) * 100f).coerceIn(0f, 100f)
    }
}
