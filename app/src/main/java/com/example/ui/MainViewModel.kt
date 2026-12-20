package com.example.ui

import android.app.Application
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.agent.AgentEngine
import com.example.capture.ScreenCaptureHolder
import com.example.capture.ScreenCaptureService
import com.example.data.llm.LocalVlmClient
import com.example.data.local.ActionStepEntity
import com.example.data.local.AppDatabase
import com.example.data.local.TaskLogRepository
import com.example.data.local.TaskRunEntity
import com.example.data.prefs.AgentPreferences
import com.example.hardware.Esp32Protocol
import com.example.hardware.Esp32UsbBridge
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.AppTab
import com.example.model.CaptureFrame
import com.example.model.CoordinateMode
import com.example.model.Esp32Status
import com.example.model.LiveStepItem
import com.example.model.LlmBackendPreset
import com.example.model.ProtocolLogEntry
import com.example.model.UsbDeviceSummary
import com.example.model.VlmConnectionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = AgentPreferences(application)
    private val db = AppDatabase.getInstance(application)
    private val repository = TaskLogRepository(db.taskLogDao())
    private val vlmClient = LocalVlmClient()
    val usbBridge = Esp32UsbBridge(application)
    private val agentEngine = AgentEngine(usbBridge, vlmClient, repository)

    private val _selectedTab = MutableStateFlow(AppTab.CONSOLE)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _goalText = MutableStateFlow("")
    val goalText: StateFlow<String> = _goalText.asStateFlow()

    val config: StateFlow<AgentConfig> = prefs.configFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AgentConfig(),
    )

    val usbDevices: StateFlow<List<UsbDeviceSummary>> = usbBridge.devices
    val esp32Status: StateFlow<Esp32Status> = usbBridge.status
    val protocolLogs: StateFlow<List<ProtocolLogEntry>> = usbBridge.logs

    val isCapturing: StateFlow<Boolean> = ScreenCaptureHolder.isCapturing
    val latestFrame: StateFlow<CaptureFrame?> = ScreenCaptureHolder.latestFrame
    val captureError: StateFlow<String> = ScreenCaptureHolder.lastError

    val agentPhase: StateFlow<AgentPhase> = agentEngine.phase
    val agentStatusMessage: StateFlow<String> = agentEngine.statusMessage
    val liveSteps: StateFlow<List<LiveStepItem>> = agentEngine.liveSteps
    val currentStep: StateFlow<Int> = agentEngine.currentStep
    val lastDiffPercent: StateFlow<Float?> = agentEngine.lastDiffPercent

    val taskRuns: StateFlow<List<TaskRunEntity>> = repository.runs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    private val _isTestingVlm = MutableStateFlow(false)
    val isTestingVlm: StateFlow<Boolean> = _isTestingVlm.asStateFlow()

    private val _vlmTestResult = MutableStateFlow<VlmConnectionResult?>(null)
    val vlmTestResult: StateFlow<VlmConnectionResult?> = _vlmTestResult.asStateFlow()

    private val _discoveredModels = MutableStateFlow<List<String>>(emptyList())
    val discoveredModels: StateFlow<List<String>> = _discoveredModels.asStateFlow()

    private val _singleShotResult = MutableStateFlow("")
    val singleShotResult: StateFlow<String> = _singleShotResult.asStateFlow()

    private val _isRunningSingleShot = MutableStateFlow(false)
    val isRunningSingleShot: StateFlow<Boolean> = _isRunningSingleShot.asStateFlow()

    init {
        viewModelScope.launch {
            config.collect { cfg ->
                ScreenCaptureHolder.targetWidth = cfg.captureWidth
                ScreenCaptureHolder.jpegQuality = cfg.jpegQuality
            }
        }
        syncScreenMetrics()
    }

    private fun syncScreenMetrics() {
        runCatching {
            val wm = getApplication<Application>().getSystemService(WindowManager::class.java)
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                viewModelScope.launch {
                    val cur = config.value
                    if (cur.screenWidth != dm.widthPixels || cur.screenHeight != dm.heightPixels) {
                        prefs.saveConfig(cur.copy(screenWidth = dm.widthPixels, screenHeight = dm.heightPixels))
                    }
                }
            }
        }
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun updateGoal(text: String) {
        _goalText.value = text
    }

    fun startAgent(singleStep: Boolean = false) {
        agentEngine.startTask(
            goal = _goalText.value,
            config = config.value,
            singleStep = singleStep,
        )
    }

    fun stopAgent() {
        agentEngine.stopEmergency()
    }

    // --- Screen Capture (MediaProjection + Photo Picker fallback) ---
    fun startMediaProjection(resultCode: Int, dataIntent: Intent) {
        val cfg = config.value
        ScreenCaptureHolder.targetWidth = cfg.captureWidth
        ScreenCaptureHolder.jpegQuality = cfg.jpegQuality
        ScreenCaptureService.start(getApplication(), resultCode, dataIntent)
    }

    fun stopMediaProjection() {
        ScreenCaptureService.stop(getApplication())
    }

    fun loadTestImageUri(uri: Uri) {
        viewModelScope.launch {
            val frame = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        val bitmap = BitmapFactory.decodeStream(stream) ?: return@use null
                        val encoded = ScreenCaptureService.encodeFrame(
                            bitmap = bitmap,
                            targetWidth = config.value.captureWidth,
                            jpegQuality = config.value.jpegQuality,
                            sourceLabel = "测试图",
                        )
                        bitmap.recycle()
                        encoded
                    }
                }.getOrNull()
            }
            if (frame != null) {
                ScreenCaptureHolder.publishFrame(frame)
                _singleShotResult.value = "已加载测试帧 ${frame.width}×${frame.height} (${frame.jpegBytes.size / 1024}KB)"
            } else {
                _singleShotResult.value = "图片解码失败"
            }
        }
    }

    // --- USB-C ESP32-S3 Controls ---
    fun refreshUsbDevices() {
        usbBridge.refreshDevices()
    }

    fun connectUsbDevice(deviceName: String) {
        usbBridge.requestConnect(deviceName)
    }

    fun disconnectUsb() {
        usbBridge.disconnect()
    }

    fun clearProtocolLogs() {
        usbBridge.clearLogs()
    }

    fun sendEsp32Command(jsonLine: String) {
        viewModelScope.launch {
            usbBridge.sendCommand(jsonLine)
        }
    }

    fun setCoordinateMode(mode: CoordinateMode) {
        updateConfig { it.copy(coordinateMode = mode) }
        sendEsp32Command(Esp32Protocol.setMode(mode))
    }

    fun applyCalibration(gainX: Float, gainY: Float) {
        updateConfig { it.copy(gainX = gainX, gainY = gainY) }
        sendEsp32Command(Esp32Protocol.calibrate(gainX, gainY))
    }

    fun sendManualTap(normX: Int, normY: Int) {
        val cfg = config.value
        sendEsp32Command(
            Esp32Protocol.tap(normX, normY, cfg.coordinateMode, cfg.screenWidth, cfg.screenHeight)
        )
    }

    fun sendManualSwipe(x1: Int, y1: Int, x2: Int, y2: Int) {
        val cfg = config.value
        sendEsp32Command(
            Esp32Protocol.swipe(x1, y1, x2, y2, 340, cfg.coordinateMode, cfg.screenWidth, cfg.screenHeight)
        )
    }

    // --- Local VLM Config & Test ---
    fun applyPreset(preset: LlmBackendPreset) {
        updateConfig {
            it.copy(
                backendPreset = preset,
                baseUrl = preset.defaultBaseUrl,
                modelName = preset.defaultModel.ifBlank { it.modelName },
            )
        }
    }

    fun updateConfig(transform: (AgentConfig) -> AgentConfig) {
        val next = transform(config.value)
        viewModelScope.launch {
            prefs.saveConfig(next)
        }
    }

    fun testLocalVlm() {
        val cfg = config.value
        _isTestingVlm.value = true
        viewModelScope.launch {
            val result = vlmClient.testConnectionAndFetchModels(cfg.baseUrl, cfg.apiKey)
            _vlmTestResult.value = result
            if (result.models.isNotEmpty()) {
                _discoveredModels.value = result.models
                if (cfg.modelName.isBlank()) {
                    prefs.saveConfig(cfg.copy(modelName = result.models.first()))
                }
            }
            _isTestingVlm.value = false
        }
    }

    fun runSingleShotGroundingTest(prompt: String) {
        val frame = ScreenCaptureHolder.latestFrame.value
        if (frame == null) {
            _singleShotResult.value = "请先选择一张测试图或开启屏幕捕获"
            return
        }
        val cfg = config.value
        _isRunningSingleShot.value = true
        _singleShotResult.value = "正在请求本地模型 ${cfg.modelName}..."
        viewModelScope.launch {
            val res = vlmClient.requestNextAction(
                config = cfg,
                goal = prompt.ifBlank { "找到界面上最主要的可点击按钮并输出 tap 坐标" },
                jpegBytes = frame.jpegBytes,
                historySummaries = emptyList(),
                lastDiffPercent = null,
            )
            _isRunningSingleShot.value = false
            res.onSuccess { (action, ms) ->
                _singleShotResult.value =
                    "耗时 ${ms}ms · ${Esp32Protocol.formatSummary(action)}\n思考: ${action.thought}\n原始 JSON: ${action.rawJson}"
            }.onFailure { err ->
                _singleShotResult.value = "测试失败: ${err.message}"
            }
        }
    }

    // --- Logs ---
    fun observeRunSteps(runId: Long): Flow<List<ActionStepEntity>> = repository.observeSteps(runId)

    fun deleteRun(runId: Long) {
        viewModelScope.launch { repository.deleteRun(runId) }
    }

    fun clearAllRuns() {
        viewModelScope.launch { repository.clearAll() }
    }

    override fun onCleared() {
        usbBridge.release()
        super.onCleared()
    }
}
