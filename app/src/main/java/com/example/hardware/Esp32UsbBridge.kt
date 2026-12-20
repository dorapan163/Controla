package com.example.hardware

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.model.CoordinateMode
import com.example.model.Esp32Status
import com.example.model.ProtocolLogEntry
import com.example.model.UsbDeviceSummary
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicLong

/**
 * Real Android USB Host controller communicating with the ESP32-S3 Composite HID + CDC bridge.
 */
class Esp32UsbBridge(private val context: Context) {

    companion object {
        private const val ACTION_USB_PERMISSION = "com.aistudio.esp32agent.USB_PERMISSION"
        private const val VID_ESPRESSIF = 0x303A
        private const val VID_CP210X = 0x10C4
        private const val VID_CH34X = 0x1A86
        private const val VID_FTDI = 0x0403
        private const val CDC_SET_LINE_CODING = 0x20
        private const val CDC_SET_CONTROL_LINE_STATE = 0x22
        private const val MAX_LOG_ENTRIES = 160
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioMutex = Mutex()
    private val logIdCounter = AtomicLong(1L)

    private var connection: UsbDeviceConnection? = null
    private var activeDevice: UsbDevice? = null
    private var claimedControlInterface: UsbInterface? = null
    private var claimedDataInterface: UsbInterface? = null
    private var endpointOut: UsbEndpoint? = null
    private var endpointIn: UsbEndpoint? = null
    private var readJob: Job? = null
    private var lastPingSentAtMs: Long = 0L

    private val _devices = MutableStateFlow<List<UsbDeviceSummary>>(emptyList())
    val devices: StateFlow<List<UsbDeviceSummary>> = _devices.asStateFlow()

    private val _status = MutableStateFlow(Esp32Status())
    val status: StateFlow<Esp32Status> = _status.asStateFlow()

    private val _logs = MutableStateFlow<List<ProtocolLogEntry>>(emptyList())
    val logs: StateFlow<List<ProtocolLogEntry>> = _logs.asStateFlow()

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    refreshDevices()
                    if (granted && device != null) {
                        scope.launch { openDeviceInternal(device) }
                    } else {
                        appendLog(false, "USB 权限被拒绝，请在系统弹窗中允许访问 ESP32-S3", isError = true)
                        _status.update { it.copy(message = "未获得 USB 访问权限") }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    refreshDevices()
                    appendLog(false, "检测到新的 USB 设备接入", isError = false)
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (device != null && device.deviceName == activeDevice?.deviceName) {
                        disconnect("ESP32-S3 已断开")
                    }
                    refreshDevices()
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(
            context,
            usbReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        refreshDevices()
    }

    fun release() {
        runCatching { context.unregisterReceiver(usbReceiver) }
        disconnect("已释放资源")
    }

    fun refreshDevices() {
        val list = usbManager.deviceList.values.map { device ->
            var hasCdc = false
            var hasHid = false
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass == UsbConstants.USB_CLASS_COMM ||
                    iface.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA
                ) {
                    hasCdc = true
                }
                if (iface.interfaceClass == UsbConstants.USB_CLASS_HID) {
                    hasHid = true
                }
            }
            val isCandidate = device.vendorId in setOf(VID_ESPRESSIF, VID_CP210X, VID_CH34X, VID_FTDI) ||
                (hasCdc && hasHid)
            UsbDeviceSummary(
                deviceName = device.deviceName,
                vendorId = device.vendorId,
                productId = device.productId,
                manufacturerName = device.manufacturerName,
                productName = device.productName,
                interfaceCount = device.interfaceCount,
                hasCdcInterface = hasCdc,
                hasHidInterface = hasHid,
                hasPermission = usbManager.hasPermission(device),
                isEsp32Candidate = isCandidate,
            )
        }.sortedByDescending { it.isEsp32Candidate }
        _devices.value = list
    }

    fun requestConnect(deviceName: String) {
        val device = usbManager.deviceList[deviceName]
        if (device == null) {
            appendLog(false, "找不到目标 USB 设备: $deviceName", isError = true)
            refreshDevices()
            return
        }
        if (usbManager.hasPermission(device)) {
            scope.launch { openDeviceInternal(device) }
        } else {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
            val pi = PendingIntent.getBroadcast(context, 0, intent, flags)
            usbManager.requestPermission(device, pi)
            _status.update { it.copy(message = "正在请求 USB 设备访问权限...") }
        }
    }

    private suspend fun openDeviceInternal(device: UsbDevice): Unit = ioMutex.withLock {
        closeInternal()

        val conn = usbManager.openDevice(device)
        if (conn == null) {
            appendLog(false, "无法打开 USB 设备连接", isError = true)
            _status.update { it.copy(connected = false, message = "UsbManager.openDevice() 返回空") }
            return@withLock
        }

        // Prefer CDC Data interface for composite S3-Agent firmware; fall back to first Bulk OUT/IN pair
        var controlIface: UsbInterface? = null
        var dataIface: UsbInterface? = null
        var outEp: UsbEndpoint? = null
        var inEp: UsbEndpoint? = null

        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            if (iface.interfaceClass == UsbConstants.USB_CLASS_COMM && controlIface == null) {
                controlIface = iface
            }
            if (iface.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA ||
                (dataIface == null && iface.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC)
            ) {
                var candidateOut: UsbEndpoint? = null
                var candidateIn: UsbEndpoint? = null
                for (e in 0 until iface.endpointCount) {
                    val ep = iface.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_OUT) candidateOut = ep
                        if (ep.direction == UsbConstants.USB_DIR_IN) candidateIn = ep
                    }
                }
                if (candidateOut != null) {
                    dataIface = iface
                    outEp = candidateOut
                    inEp = candidateIn
                    break
                }
            }
        }

        if (dataIface == null || outEp == null) {
            conn.close()
            val msg = "未找到 CDC/Bulk 串口端点（请确认固件已启用 USBMode=default, CDCOnBoot=cdc）"
            appendLog(false, msg, isError = true)
            _status.update {
                it.copy(
                    connected = false,
                    deviceLabel = device.productName ?: "USB 设备",
                    vidPid = "0x%04X:0x%04X".format(device.vendorId, device.productId),
                    message = msg,
                )
            }
            return@withLock
        }

        controlIface?.let { conn.claimInterface(it, true) }
        val claimed = conn.claimInterface(dataIface, true)
        if (!claimed) {
            controlIface?.let { conn.releaseInterface(it) }
            conn.close()
            appendLog(false, "claimInterface 失败，可能被其他应用占用", isError = true)
            _status.update { it.copy(connected = false, message = "无法占用 USB 接口") }
            return@withLock
        }

        // Standard CDC-ACM line coding: 115200 8N1 + DTR/RTS asserted
        val lineCoding = byteArrayOf(
            0x00, 0xC2.toByte(), 0x01, 0x00, // 115200 little-endian
            0x00, // 1 stop bit
            0x00, // no parity
            0x08, // 8 data bits
        )
        conn.controlTransfer(0x21, CDC_SET_LINE_CODING, 0, controlIface?.id ?: 0, lineCoding, lineCoding.size, 300)
        conn.controlTransfer(0x21, CDC_SET_CONTROL_LINE_STATE, 0x03, controlIface?.id ?: 0, null, 0, 300)

        connection = conn
        activeDevice = device
        claimedControlInterface = controlIface
        claimedDataInterface = dataIface
        endpointOut = outEp
        endpointIn = inEp

        val label = device.productName?.takeIf { it.isNotBlank() } ?: "ESP32-S3"
        val vidPid = "0x%04X:0x%04X".format(device.vendorId, device.productId)
        _status.update {
            it.copy(
                connected = true,
                deviceLabel = label,
                vidPid = vidPid,
                message = "USB-C CDC+HID 链路已建立",
            )
        }
        appendLog(false, "已连接 $label ($vidPid)", isError = false)
        startReadLoop()
        delay(200)
        sendRawInternal(Esp32Protocol.ping())
    }

    private fun startReadLoop() {
        readJob?.cancel()
        readJob = scope.launch {
            val buffer = ByteArray(1024)
            val lineBuilder = StringBuilder()
            while (isActive) {
                val conn = connection ?: break
                val epIn = endpointIn ?: break
                val read = conn.bulkTransfer(epIn, buffer, buffer.size, 250)
                if (read > 0) {
                    val chunk = String(buffer, 0, read, StandardCharsets.UTF_8)
                    for (ch in chunk) {
                        if (ch == '\r') continue
                        if (ch == '\n') {
                            val line = lineBuilder.toString().trim()
                            lineBuilder.clear()
                            if (line.isNotEmpty()) {
                                handleIncomingLine(line)
                            }
                        } else if (lineBuilder.length < 2048) {
                            lineBuilder.append(ch)
                        }
                    }
                } else {
                    delay(15)
                }
            }
        }
    }

    private fun handleIncomingLine(line: String) {
        appendLog(isOutgoing = false, payload = line, isError = line.contains("\"ok\":false"))
        runCatching {
            val json = JSONObject(line)
            val ok = json.optBoolean("ok", true)
            val cmd = json.optString("cmd", "")
            val fw = json.optString("fw", "")
            val modeStr = json.optString("mode", "")
            val tx = if (json.has("tx")) json.optInt("tx") else _status.value.txCount
            val rtt = if (cmd == "ping" && lastPingSentAtMs > 0L) {
                (System.currentTimeMillis() - lastPingSentAtMs).coerceAtLeast(0L)
            } else {
                _status.value.lastPingMs
            }
            _status.update { current ->
                current.copy(
                    firmwareVersion = fw.ifBlank { current.firmwareVersion },
                    mode = when (modeStr) {
                        "rel" -> CoordinateMode.RELATIVE
                        "abs" -> CoordinateMode.ABSOLUTE
                        else -> current.mode
                    },
                    txCount = if (json.has("tx")) tx else current.txCount + if (ok) 1 else 0,
                    lastPingMs = rtt,
                    message = if (ok) "就绪 · 最近响应: ${cmd.ifBlank { "boot" }}" else "固件返回错误: ${json.optString("err")}",
                )
            }
        }
    }

    suspend fun sendCommand(jsonLine: String): Boolean = withContext(Dispatchers.IO) {
        ioMutex.withLock { sendRawInternal(jsonLine) }
    }

    private fun sendRawInternal(jsonLine: String): Boolean {
        val conn = connection
        val outEp = endpointOut
        if (conn == null || outEp == null) {
            appendLog(true, "$jsonLine [未连接]", isError = true)
            return false
        }
        if (jsonLine.contains("\"cmd\":\"ping\"")) {
            lastPingSentAtMs = System.currentTimeMillis()
        }
        val payload = (jsonLine.trim() + "\n").toByteArray(StandardCharsets.UTF_8)
        val written = conn.bulkTransfer(outEp, payload, payload.size, 600)
        val ok = written >= 0
        appendLog(isOutgoing = true, payload = jsonLine, isError = !ok)
        if (ok) {
            _status.update { it.copy(txCount = it.txCount + 1) }
        } else {
            _status.update { it.copy(message = "USB 写入失败 (code=$written)") }
        }
        return ok
    }

    fun disconnect(reason: String = "已手动断开") {
        scope.launch {
            ioMutex.withLock { closeInternal() }
            _status.update {
                Esp32Status(
                    connected = false,
                    deviceLabel = "未连接",
                    message = reason,
                )
            }
            appendLog(false, reason, isError = false)
        }
    }

    private fun closeInternal() {
        readJob?.cancel()
        readJob = null
        claimedDataInterface?.let { runCatching { connection?.releaseInterface(it) } }
        claimedControlInterface?.let { runCatching { connection?.releaseInterface(it) } }
        runCatching { connection?.close() }
        claimedDataInterface = null
        claimedControlInterface = null
        endpointOut = null
        endpointIn = null
        connection = null
        activeDevice = null
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun appendLog(isOutgoing: Boolean, payload: String, isError: Boolean) {
        val entry = ProtocolLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestamp = System.currentTimeMillis(),
            isOutgoing = isOutgoing,
            payload = payload,
            isError = isError,
        )
        _logs.update { current -> (listOf(entry) + current).take(MAX_LOG_ENTRIES) }
    }
}
