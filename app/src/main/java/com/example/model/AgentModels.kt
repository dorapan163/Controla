package com.example.model

enum class AppTab(val label: String) {
    CONSOLE("控制台"),
    BRIDGE("硬件桥"),
    MODELS("模型"),
    LOGS("记录"),
}

enum class LlmBackendPreset(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val hint: String,
) {
    OLLAMA(
        displayName = "Ollama",
        defaultBaseUrl = "http://192.168.1.100:11434/v1",
        defaultModel = "qwen2.5vl:7b",
        hint = "OLLAMA_HOST=0.0.0.0:11434 ollama serve",
    ),
    LM_STUDIO(
        displayName = "LM Studio",
        defaultBaseUrl = "http://192.168.1.100:1234/v1",
        defaultModel = "qwen2.5-vl-7b-instruct",
        hint = "开启 Local Server 并启用局域网访问",
    ),
    VLLM(
        displayName = "vLLM",
        defaultBaseUrl = "http://192.168.1.100:8000/v1",
        defaultModel = "Qwen/Qwen2.5-VL-7B-Instruct",
        hint = "vllm serve Qwen/Qwen2.5-VL-7B-Instruct --host 0.0.0.0",
    ),
    LLAMA_CPP(
        displayName = "llama.cpp",
        defaultBaseUrl = "http://192.168.1.100:8080/v1",
        defaultModel = "local-vlm",
        hint = "llama-server -m model.gguf --mmproj mmproj.gguf",
    ),
    CUSTOM(
        displayName = "自定义",
        defaultBaseUrl = "http://127.0.0.1:11434/v1",
        defaultModel = "",
        hint = "任意 OpenAI /v1/chat/completions 兼容视觉模型端点",
    ),
}

enum class CoordinateMode(val wireValue: String, val label: String, val subtitle: String) {
    ABSOLUTE("abs", "绝对触控 (Digitizer)", "直达 0..32767 屏幕坐标，无需归零校准（推荐）"),
    RELATIVE("rel", "相对鼠标 (Boot Mouse)", "类似 esp32-iphone-agent，执行前顶角归零并按增益缩放"),
}

enum class AgentPhase(val label: String) {
    IDLE("待命"),
    CAPTURING("捕获画面"),
    THINKING("VLM 推理"),
    ACTING("HID 执行"),
    VERIFYING("画面校验"),
    PAUSED("已暂停"),
    DONE("已完成"),
    ERROR("异常中断"),
}

data class AgentAction(
    val thought: String = "",
    val action: String = "wait",
    val x: Int = 500,
    val y: Int = 500,
    val x2: Int = 500,
    val y2: Int = 250,
    val durationMs: Int = 360,
    val text: String = "",
    val key: String = "",
    val message: String = "",
    val rawJson: String = "",
)

data class UsbDeviceSummary(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturerName: String?,
    val productName: String?,
    val interfaceCount: Int,
    val hasCdcInterface: Boolean,
    val hasHidInterface: Boolean,
    val hasPermission: Boolean,
    val isEsp32Candidate: Boolean,
) {
    val vidPidHex: String
        get() = "0x%04X:0x%04X".format(vendorId, productId)
}

data class ProtocolLogEntry(
    val id: Long,
    val timestamp: Long,
    val isOutgoing: Boolean,
    val payload: String,
    val isError: Boolean = false,
)

data class Esp32Status(
    val connected: Boolean = false,
    val deviceLabel: String = "未连接",
    val vidPid: String = "",
    val firmwareVersion: String = "",
    val mode: CoordinateMode = CoordinateMode.ABSOLUTE,
    val txCount: Int = 0,
    val lastPingMs: Long = -1L,
    val message: String = "请通过 Type-C 数据线接入 ESP32-S3（详见 hardware.md）",
)

data class AgentConfig(
    val backendPreset: LlmBackendPreset = LlmBackendPreset.OLLAMA,
    val baseUrl: String = LlmBackendPreset.OLLAMA.defaultBaseUrl,
    val apiKey: String = "",
    val modelName: String = LlmBackendPreset.OLLAMA.defaultModel,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val maxSteps: Int = 15,
    val actionDelayMs: Int = 900,
    val jpegQuality: Int = 72,
    val captureWidth: Int = 540,
    val coordinateMode: CoordinateMode = CoordinateMode.ABSOLUTE,
    val gainX: Float = 1.0f,
    val gainY: Float = 1.0f,
    val screenWidth: Int = 1080,
    val screenHeight: Int = 2400,
) {
    companion object {
        const val DEFAULT_SYSTEM_PROMPT = """你是一个运行在 Android 设备上的视觉 GUI 自动化智能体，通过 ESP32-S3 USB-C HID 硬件桥执行物理操作。
根据用户目标与当前屏幕截图，输出下一步唯一的 JSON 动作指令（不要输出 Markdown 或多余解释）：
{
  "thought": "简短说明当前界面观察与执行原因",
  "action": "tap | swipe | type | key | home | back | recents | notify | wait | done | fail",
  "x": 0到1000之间的归一化横坐标,
  "y": 0到1000之间的归一化纵坐标,
  "x2": 滑动终点归一化横坐标(仅swipe需要),
  "y2": 滑动终点归一化纵坐标(仅swipe需要),
  "durationMs": 滑动毫秒数(默认360),
  "text": "仅支持可打印ASCII英文/数字输入(仅type需要)",
  "key": "ENTER|BACKSPACE|TAB|ESC|SPACE|UP|DOWN|LEFT|RIGHT|DELETE|DEL_ALL(仅key需要)",
  "message": "任务完成或失败时的总结说明"
}
规则：
1. 坐标采用 0..1000 归一化比例，左上角(0,0)，右下角(1000,1000)。
2. 每次只返回一个最确定、最安全的动作。
3. 若上一步动作后画面变化率低于 1%，请尝试更换点击位置或使用滑动/返回。"""
    }
}

data class CaptureFrame(
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
    val timestampMs: Long,
    val signature: ByteArray,
    val sourceLabel: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CaptureFrame) return false
        return timestampMs == other.timestampMs && width == other.width && height == other.height
    }

    override fun hashCode(): Int {
        var result = timestampMs.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

data class VlmConnectionResult(
    val success: Boolean,
    val latencyMs: Long,
    val models: List<String>,
    val message: String,
)

data class LiveStepItem(
    val stepIndex: Int,
    val phaseLabel: String,
    val thought: String,
    val actionSummary: String,
    val commandJson: String,
    val latencyMs: Long,
    val diffPercent: Float,
    val success: Boolean,
    val errorText: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
)
