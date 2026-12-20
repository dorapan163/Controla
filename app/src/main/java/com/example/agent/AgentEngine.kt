package com.example.agent

import com.example.capture.ScreenCaptureHolder
import com.example.data.llm.LocalVlmClient
import com.example.data.local.ActionStepEntity
import com.example.data.local.TaskLogRepository
import com.example.hardware.Esp32Protocol
import com.example.hardware.Esp32UsbBridge
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.LiveStepItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Closed-loop Eyes (MediaProjection) -> Brain (Local VLM) -> Hands (ESP32-S3 USB HID) -> Verify (Frame Diff).
 */
class AgentEngine(
    private val usbBridge: Esp32UsbBridge,
    private val vlmClient: LocalVlmClient,
    private val repository: TaskLogRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null
    private var activeRunId: Long = -1L

    private val _phase = MutableStateFlow(AgentPhase.IDLE)
    val phase: StateFlow<AgentPhase> = _phase.asStateFlow()

    private val _statusMessage = MutableStateFlow("准备就绪：连接 ESP32-S3、开启屏幕捕获并配置本地模型后即可启动")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _liveSteps = MutableStateFlow<List<LiveStepItem>>(emptyList())
    val liveSteps: StateFlow<List<LiveStepItem>> = _liveSteps.asStateFlow()

    private val _currentStep = MutableStateFlow(0)
    val currentStep: StateFlow<Int> = _currentStep.asStateFlow()

    private val _lastDiffPercent = MutableStateFlow<Float?>(null)
    val lastDiffPercent: StateFlow<Float?> = _lastDiffPercent.asStateFlow()

    val isRunning: Boolean
        get() = loopJob?.isActive == true

    fun startTask(goal: String, config: AgentConfig, singleStep: Boolean = false) {
        if (goal.isBlank()) {
            _statusMessage.value = "请先输入自动化任务目标"
            return
        }
        val initialFrame = ScreenCaptureHolder.latestFrame.value
        if (initialFrame == null) {
            _phase.value = AgentPhase.ERROR
            _statusMessage.value = "尚无视觉帧：请先开启「屏幕捕获」或在「模型」页选择一张测试截图"
            return
        }
        if (config.modelName.isBlank()) {
            _phase.value = AgentPhase.ERROR
            _statusMessage.value = "请先在「模型」页配置本地 VLM 模型名称"
            return
        }

        loopJob?.cancel()
        if (!singleStep) {
            _liveSteps.value = emptyList()
            _currentStep.value = 0
            _lastDiffPercent.value = null
        }

        loopJob = scope.launch {
            val runId = repository.startRun(goal = goal.trim(), modelName = config.modelName)
            activeRunId = runId
            val historySummaries = mutableListOf<String>()
            var lastDiff: Float? = null
            val limit = if (singleStep) 1 else config.maxSteps.coerceIn(1, 50)
            var finalStatus = "已完成"
            var finalSummary = ""

            for (i in 1..limit) {
                if (!isActive) {
                    finalStatus = "已手动停止"
                    break
                }
                val stepIndex = if (singleStep) _currentStep.value + 1 else i
                _currentStep.value = stepIndex

                // 1. Eyes: grab latest screenshot frame
                _phase.value = AgentPhase.CAPTURING
                _statusMessage.value = "步骤 $stepIndex/$limit · 获取最新视觉帧..."
                val beforeFrame = ScreenCaptureHolder.latestFrame.value
                if (beforeFrame == null) {
                    finalStatus = "异常中断"
                    finalSummary = "无法获取屏幕帧"
                    _phase.value = AgentPhase.ERROR
                    _statusMessage.value = finalSummary
                    break
                }

                // 2. Brain: call local VLM OpenAI-compatible endpoint
                _phase.value = AgentPhase.THINKING
                _statusMessage.value = "步骤 $stepIndex/$limit · 请求本地模型 ${config.modelName}..."
                val vlmResult = vlmClient.requestNextAction(
                    config = config,
                    goal = goal.trim(),
                    jpegBytes = beforeFrame.jpegBytes,
                    historySummaries = historySummaries,
                    lastDiffPercent = lastDiff,
                )

                if (vlmResult.isFailure) {
                    val err = vlmResult.exceptionOrNull()?.message ?: "VLM 推理失败"
                    finalStatus = "异常中断"
                    finalSummary = err
                    _phase.value = AgentPhase.ERROR
                    _statusMessage.value = err
                    appendLiveStep(
                        LiveStepItem(
                            stepIndex = stepIndex,
                            phaseLabel = "VLM 失败",
                            thought = "",
                            actionSummary = "ERROR",
                            commandJson = "",
                            latencyMs = 0L,
                            diffPercent = 0f,
                            success = false,
                            errorText = err,
                        )
                    )
                    repository.recordStep(
                        ActionStepEntity(
                            runId = runId,
                            stepIndex = stepIndex,
                            thought = "",
                            actionType = "error",
                            actionJson = "",
                            hidCommand = "",
                            latencyMs = 0L,
                            diffPercent = 0f,
                            success = false,
                            errorText = err,
                            timestampMs = System.currentTimeMillis(),
                        )
                    )
                    break
                }

                val (action, latencyMs) = vlmResult.getOrThrow()
                val summary = Esp32Protocol.formatSummary(action)
                val hidJson = Esp32Protocol.fromAgentAction(
                    action = action,
                    mode = config.coordinateMode,
                    screenW = config.screenWidth,
                    screenH = config.screenHeight,
                )

                if (action.action == "done" || action.action == "fail") {
                    finalStatus = if (action.action == "done") "已完成" else "任务失败"
                    finalSummary = action.message.ifBlank { action.thought }
                    _phase.value = if (action.action == "done") AgentPhase.DONE else AgentPhase.ERROR
                    _statusMessage.value = finalSummary.ifBlank { summary }
                    appendLiveStep(
                        LiveStepItem(
                            stepIndex = stepIndex,
                            phaseLabel = finalStatus,
                            thought = action.thought,
                            actionSummary = summary,
                            commandJson = action.rawJson,
                            latencyMs = latencyMs,
                            diffPercent = 0f,
                            success = action.action == "done",
                        )
                    )
                    repository.recordStep(
                        ActionStepEntity(
                            runId = runId,
                            stepIndex = stepIndex,
                            thought = action.thought,
                            actionType = action.action,
                            actionJson = action.rawJson,
                            hidCommand = "",
                            latencyMs = latencyMs,
                            diffPercent = 0f,
                            success = action.action == "done",
                            errorText = "",
                            timestampMs = System.currentTimeMillis(),
                        )
                    )
                    break
                }

                // 3. Hands: dispatch over ESP32-S3 USB-C CDC-ACM
                _phase.value = AgentPhase.ACTING
                val sentOk = if (hidJson != null) {
                    if (usbBridge.status.value.connected) {
                        _statusMessage.value = "步骤 $stepIndex/$limit · 下发 $summary"
                        usbBridge.sendCommand(hidJson)
                    } else {
                        _statusMessage.value = "ESP32-S3 未连接，已生成指令但未物理注入"
                        false
                    }
                } else {
                    true
                }

                // 4. Verify: wait settle delay & calculate frame difference
                _phase.value = AgentPhase.VERIFYING
                delay(config.actionDelayMs.toLong())
                val afterFrame = ScreenCaptureHolder.latestFrame.value
                val diff = ScreenCaptureHolder.computeDiffPercent(beforeFrame, afterFrame)
                lastDiff = diff
                _lastDiffPercent.value = diff

                val errMsg = if (!sentOk && hidJson != null && !usbBridge.status.value.connected) {
                    "硬件桥未连接（未物理发送）"
                } else {
                    ""
                }

                historySummaries.add("$summary (diff=${"%.1f".format(diff)}%)")
                appendLiveStep(
                    LiveStepItem(
                        stepIndex = stepIndex,
                        phaseLabel = if (sentOk) "已执行" else "未下发",
                        thought = action.thought,
                        actionSummary = summary,
                        commandJson = hidJson ?: action.rawJson,
                        latencyMs = latencyMs,
                        diffPercent = diff,
                        success = sentOk,
                        errorText = errMsg,
                    )
                )
                repository.recordStep(
                    ActionStepEntity(
                        runId = runId,
                        stepIndex = stepIndex,
                        thought = action.thought,
                        actionType = action.action,
                        actionJson = action.rawJson,
                        hidCommand = hidJson.orEmpty(),
                        latencyMs = latencyMs,
                        diffPercent = diff,
                        success = sentOk,
                        errorText = errMsg,
                        timestampMs = System.currentTimeMillis(),
                    )
                )
                if (singleStep) {
                    finalStatus = "单步完成"
                    finalSummary = summary
                    _phase.value = AgentPhase.PAUSED
                    _statusMessage.value = "单步已执行: $summary"
                }
            }

            if (!singleStep && _phase.value !in listOf(AgentPhase.DONE, AgentPhase.ERROR, AgentPhase.PAUSED)) {
                _phase.value = AgentPhase.DONE
                if (finalSummary.isBlank()) finalSummary = "已执行 $limit 步"
                _statusMessage.value = finalSummary
            }
            repository.finishRun(
                runId = runId,
                status = finalStatus,
                stepCount = _liveSteps.value.size,
                summary = finalSummary,
            )
            activeRunId = -1L
        }
    }

    fun stopEmergency() {
        loopJob?.cancel()
        loopJob = null
        scope.launch {
            if (usbBridge.status.value.connected) {
                usbBridge.sendCommand(Esp32Protocol.reset())
            }
            if (activeRunId > 0L) {
                repository.finishRun(
                    runId = activeRunId,
                    status = "急停中断",
                    stepCount = _liveSteps.value.size,
                    summary = "用户触发急停并发送 reset",
                )
                activeRunId = -1L
            }
        }
        _phase.value = AgentPhase.PAUSED
        _statusMessage.value = "已急停，所有按压/按键状态已发送复位"
    }

    private fun appendLiveStep(item: LiveStepItem) {
        _liveSteps.update { list -> listOf(item) + list }
    }
}
