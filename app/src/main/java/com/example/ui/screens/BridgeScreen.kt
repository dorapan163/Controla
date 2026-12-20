package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.hardware.Esp32Protocol
import com.example.model.AgentConfig
import com.example.model.CoordinateMode
import com.example.model.Esp32Status
import com.example.model.ProtocolLogEntry
import com.example.model.UsbDeviceSummary
import com.example.ui.components.HardwarePanel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LogicIndigo
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PrecisionAmber
import com.example.ui.theme.SignalTeal
import com.example.ui.theme.SlateSurfaceHigh
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BridgeScreen(
    esp32Status: Esp32Status,
    usbDevices: List<UsbDeviceSummary>,
    config: AgentConfig,
    protocolLogs: List<ProtocolLogEntry>,
    onRefreshDevices: () -> Unit,
    onConnectDevice: (String) -> Unit,
    onDisconnect: () -> Unit,
    onSetCoordinateMode: (CoordinateMode) -> Unit,
    onApplyCalibration: (Float, Float) -> Unit,
    onSendCommand: (String) -> Unit,
    onManualTap: (Int, Int) -> Unit,
    onManualSwipe: (Int, Int, Int, Int) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var testTypeText by remember { mutableStateOf("hello s3") }
    var gainX by remember(config.gainX) { mutableFloatStateOf(config.gainX) }
    var gainY by remember(config.gainY) { mutableFloatStateOf(config.gainY) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Active Connection Banner
        item {
            HardwarePanel(
                borderColor = if (esp32Status.connected) SignalTeal.copy(alpha = 0.55f) else HairlineBorder
            ) {
                SectionHeader(
                    title = "ESP32-S3 USB-C 硬件桥",
                    icon = Icons.Outlined.Usb,
                    trailing = {
                        StatusPill(
                            label = if (esp32Status.connected) "已连接" else "未连接",
                            active = esp32Status.connected,
                            accentColor = SignalTeal,
                        )
                    },
                )
                Text(
                    text = if (esp32Status.connected) {
                        "${esp32Status.deviceLabel} · ${esp32Status.vidPid} · FW: ${esp32Status.firmwareVersion.ifBlank { "握手探测中" }} · TX: ${esp32Status.txCount}"
                    } else {
                        esp32Status.message
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onRefreshDevices,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("usb_scan_button"),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("扫描 USB")
                    }
                    if (esp32Status.connected) {
                        FilledTonalButton(
                            onClick = { onSendCommand(Esp32Protocol.ping()) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("usb_ping_button"),
                        ) {
                            Text("PING 握手")
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertCoral),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("usb_disconnect_button"),
                        ) {
                            Icon(Icons.Outlined.LinkOff, contentDescription = "断开连接", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Detected USB Devices
        item {
            HardwarePanel {
                SectionHeader(title = "检测到的 USB Host 设备 (${usbDevices.size})", icon = Icons.Outlined.Usb)
                if (usbDevices.isEmpty()) {
                    Text(
                        text = "当前未检测到 USB OTG 外设。请确认使用支持数据传输的 Type-C 线接入 ESP32-S3 原生 USB 口（DevKitC-1 的 USB 口，非 UART 口），必要时在系统设置开启 OTG。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        usbDevices.forEach { dev ->
                            Surface(
                                color = SlateSurfaceHigh,
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(
                                    1.dp,
                                    if (dev.isEsp32Candidate) SignalTeal.copy(alpha = 0.5f) else HairlineBorder,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = dev.productName ?: dev.manufacturerName ?: "USB 外设",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${dev.vidPidHex} · IF:${dev.interfaceCount}" +
                                                (if (dev.hasCdcInterface) " · CDC" else "") +
                                                (if (dev.hasHidInterface) " · HID" else ""),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (dev.isEsp32Candidate) SignalTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Button(
                                        onClick = { onConnectDevice(dev.deviceName) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SignalTeal,
                                            contentColor = ObsidianCanvas,
                                        ),
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Text(if (dev.hasPermission) "连接" else "授权连接")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Coordinate Mode & Pointer Calibration (inspired by esp32-iphone-agent)
        item {
            HardwarePanel {
                SectionHeader(title = "HID 坐标模式与指针校准", icon = Icons.Outlined.Tune)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    CoordinateMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = CoordinateMode.entries.size,
                            ),
                            onClick = { onSetCoordinateMode(mode) },
                            selected = config.coordinateMode == mode,
                            label = { Text(if (mode == CoordinateMode.ABSOLUTE) "绝对触控" else "相对鼠标") },
                        )
                    }
                }
                Text(
                    text = config.coordinateMode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { onSendCommand(Esp32Protocol.homeCursor()) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("home_cursor_button"),
                    ) {
                        Icon(Icons.Outlined.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("顶角归零")
                    }
                    OutlinedButton(
                        onClick = { onSendCommand(Esp32Protocol.wiggle()) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("wiggle_button"),
                    ) {
                        Text("微移测试")
                    }
                }

                Column {
                    Text(
                        text = "相对鼠标 X 增益: ${"%.2f".format(gainX)}   |   Y 增益: ${"%.2f".format(gainY)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = PrecisionAmber,
                    )
                    Slider(
                        value = gainX,
                        onValueChange = { gainX = it },
                        valueRange = 0.4f..2.5f,
                        onValueChangeFinished = { onApplyCalibration(gainX, gainY) },
                    )
                    Slider(
                        value = gainY,
                        onValueChange = { gainY = it },
                        valueRange = 0.4f..2.5f,
                        onValueChangeFinished = { onApplyCalibration(gainX, gainY) },
                    )
                }
            }
        }

        // Manual HID Test Deck
        item {
            HardwarePanel {
                SectionHeader(title = "物理动作手动测试台", icon = Icons.Outlined.TouchApp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { onSendCommand(Esp32Protocol.back()) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("hid_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("返回")
                    }
                    FilledTonalButton(
                        onClick = { onSendCommand(Esp32Protocol.home()) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("hid_home_button"),
                    ) {
                        Icon(Icons.Outlined.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("桌面")
                    }
                    FilledTonalButton(
                        onClick = { onSendCommand(Esp32Protocol.notify()) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("hid_notify_button"),
                    ) {
                        Icon(Icons.Outlined.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("通知栏")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onManualTap(500, 500) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(Icons.Outlined.TouchApp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("点中心")
                    }
                    OutlinedButton(
                        onClick = { onManualSwipe(500, 760, 500, 260) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(Icons.Outlined.Swipe, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("上滑")
                    }
                    OutlinedButton(
                        onClick = { onManualSwipe(500, 260, 500, 760) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(Icons.Outlined.Swipe, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("下滑")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = testTypeText,
                        onValueChange = { testTypeText = it },
                        label = { Text("HID 键盘测试文本 (ASCII)") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Keyboard, contentDescription = null) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SignalTeal,
                            unfocusedBorderColor = HairlineBorder,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { onSendCommand(Esp32Protocol.typeText(testTypeText)) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LogicIndigo,
                            contentColor = ObsidianCanvas,
                        ),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("hid_type_send_button"),
                    ) {
                        Icon(Icons.Outlined.Send, contentDescription = "发送文本", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Serial TX/RX Protocol Monitor
        item {
            HardwarePanel {
                SectionHeader(
                    title = "USB-CDC 协议报文终端",
                    icon = Icons.Outlined.Terminal,
                    trailing = {
                        IconButton(onClick = onClearLogs) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "清空报文日志")
                        }
                    },
                )
                Surface(
                    color = ObsidianCanvas,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (protocolLogs.isEmpty()) {
                            Text(
                                text = "等待 USB 报文交互...（发送 ping/tap/swipe 将在此显示）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            protocolLogs.take(28).forEach { entry ->
                                val prefix = if (entry.isOutgoing) "TX" else "RX"
                                val color = when {
                                    entry.isError -> AlertCoral
                                    entry.isOutgoing -> SignalTeal
                                    else -> LogicIndigo
                                }
                                Text(
                                    text = "${timeFormatter.format(Date(entry.timestamp))} [$prefix] ${entry.payload}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = color,
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
