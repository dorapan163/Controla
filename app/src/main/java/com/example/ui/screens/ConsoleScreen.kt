package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.ScreenshotMonitor
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AgentConfig
import com.example.model.AgentPhase
import com.example.model.AppTab
import com.example.model.CaptureFrame
import com.example.model.Esp32Status
import com.example.model.LiveStepItem
import com.example.ui.components.HardwarePanel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LogicIndigo
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PrecisionAmber
import com.example.ui.theme.SignalTeal
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SlateSurfaceHigh

private val QUICK_GOALS = listOf(
    "打开系统设置并查看电池电量",
    "返回桌面并下滑打开通知栏",
    "向下滑动列表浏览下一屏内容",
    "检查当前页面并点击主操作按钮",
)

@Composable
fun ConsoleScreen(
    esp32Status: Esp32Status,
    config: AgentConfig,
    isCapturing: Boolean,
    latestFrame: CaptureFrame?,
    agentPhase: AgentPhase,
    statusMessage: String,
    goalText: String,
    currentStep: Int,
    lastDiffPercent: Float?,
    liveSteps: List<LiveStepItem>,
    onGoalChange: (String) -> Unit,
    onStartAgent: () -> Unit,
    onStepOnce: () -> Unit,
    onStopAgent: () -> Unit,
    onToggleCapture: () -> Unit,
    onNavigateTab: (AppTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive = agentPhase in listOf(
        AgentPhase.CAPTURING,
        AgentPhase.THINKING,
        AgentPhase.ACTING,
        AgentPhase.VERIFYING,
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Hero Architecture Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(ObsidianCanvas),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_esp32_hero),
                    contentDescription = stringResource(R.string.cd_esp32_hero),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.15f),
                                    ObsidianCanvas.copy(alpha = 0.92f),
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(
                            label = if (esp32Status.connected) "USB-C 在线" else "USB-C 未连",
                            active = esp32Status.connected,
                            accentColor = SignalTeal,
                        )
                        StatusPill(
                            label = if (isCapturing) "视觉捕获中" else "捕获待命",
                            active = isCapturing,
                            accentColor = LogicIndigo,
                        )
                        StatusPill(
                            label = config.coordinateMode.wireValue.uppercase(),
                            active = true,
                            accentColor = PrecisionAmber,
                        )
                    }
                    Text(
                        text = "智控 S3 · 物理闭环 Agent",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Eyes(MediaProjection) → Brain(${config.backendPreset.displayName}) → Hands(ESP32-S3 HID)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Three-Subsystem Telemetry Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SubsystemMiniCard(
                    title = "硬件桥",
                    value = if (esp32Status.connected) {
                        if (esp32Status.lastPingMs >= 0) "${esp32Status.lastPingMs} ms" else "已就绪"
                    } else {
                        "去连接"
                    },
                    icon = Icons.Outlined.Usb,
                    active = esp32Status.connected,
                    accent = SignalTeal,
                    onClick = { onNavigateTab(AppTab.BRIDGE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("card_nav_bridge"),
                )
                SubsystemMiniCard(
                    title = "本地模型",
                    value = config.modelName.ifBlank { "未设置" },
                    icon = Icons.Outlined.Psychology,
                    active = config.modelName.isNotBlank(),
                    accent = LogicIndigo,
                    onClick = { onNavigateTab(AppTab.MODELS) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("card_nav_models"),
                )
                SubsystemMiniCard(
                    title = "视觉帧",
                    value = latestFrame?.let { "${it.width}×${it.height}" } ?: "点击开启",
                    icon = Icons.Outlined.ScreenshotMonitor,
                    active = latestFrame != null,
                    accent = PrecisionAmber,
                    onClick = onToggleCapture,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("card_toggle_capture"),
                )
            }
        }

        // Task Goal Composer & Execution Controls
        item {
            HardwarePanel {
                SectionHeader(
                    title = "自动化任务控制台",
                    icon = Icons.Outlined.Memory,
                    trailing = {
                        StatusPill(
                            label = agentPhase.label,
                            active = isActive || agentPhase == AgentPhase.DONE,
                            accentColor = when (agentPhase) {
                                AgentPhase.ERROR -> AlertCoral
                                AgentPhase.THINKING -> LogicIndigo
                                AgentPhase.ACTING, AgentPhase.DONE -> SignalTeal
                                else -> PrecisionAmber
                            },
                        )
                    },
                )

                OutlinedTextField(
                    value = goalText,
                    onValueChange = onGoalChange,
                    placeholder = { Text("输入目标指令，例如：打开设置并进入蓝牙页面") },
                    minLines = 2,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.small,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SignalTeal,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = SlateSurfaceHigh,
                        unfocusedContainerColor = SlateSurfaceHigh,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("goal_input"),
                )

                // Quick preset prompt chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QUICK_GOALS.forEach { preset ->
                        FilterChip(
                            selected = goalText == preset,
                            onClick = { onGoalChange(preset) },
                            label = { Text(preset, style = MaterialTheme.typography.bodySmall) },
                        )
                    }
                }

                // Capture toggle + primary controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onStartAgent,
                        enabled = !isActive,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalTeal,
                            contentColor = ObsidianCanvas,
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .height(48.dp)
                            .testTag("start_agent_button"),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("启动闭环")
                    }

                    FilledTonalButton(
                        onClick = onStepOnce,
                        enabled = !isActive,
                        modifier = Modifier
                            .weight(0.95f)
                            .height(48.dp)
                            .testTag("step_agent_button"),
                    ) {
                        Icon(Icons.Outlined.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("单步")
                    }

                    OutlinedButton(
                        onClick = onStopAgent,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertCoral),
                        border = BorderStroke(1.dp, AlertCoral.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(0.9f)
                            .height(48.dp)
                            .testTag("stop_agent_button"),
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("急停")
                    }
                }

                OutlinedButton(
                    onClick = onToggleCapture,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("toggle_capture_button"),
                ) {
                    Icon(
                        imageVector = if (isCapturing) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam,
                        contentDescription = null,
                        tint = if (isCapturing) AlertCoral else SignalTeal,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (isCapturing) "停止 MediaProjection 屏幕捕获" else "开启 MediaProjection 屏幕捕获")
                }

                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Latest Captured Frame Preview & Closed-Loop Diff Indicator
        item {
            AnimatedVisibility(visible = latestFrame != null) {
                latestFrame?.let { frame ->
                    val bitmap = remember(frame.timestampMs) {
                        runCatching {
                            BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size)
                        }.getOrNull()
                    }
                    HardwarePanel {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("当前视觉输入帧 (${frame.sourceLabel})", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${frame.width}×${frame.height} · ${frame.jpegBytes.size / 1024}KB" +
                                    (lastDiffPercent?.let { " · 帧差 %.1f%%".format(it) } ?: ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalTeal,
                            )
                        }
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.cd_capture_preview),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(190.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(ObsidianCanvas),
                            )
                        }
                    }
                }
            }
        }

        // Live Step Execution Trace
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("实时闭环轨迹", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (currentStep > 0) "第 $currentStep / ${config.maxSteps} 步" else "等待执行",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (liveSteps.isEmpty()) {
            item {
                HardwarePanel(containerColor = SlateSurface.copy(alpha = 0.7f)) {
                    Text(
                        text = "尚无执行轨迹。接入 ESP32-S3 并开启屏幕捕获后，每一步的 VLM 思考、归一化坐标、USB-C 指令和画面变化率将实时显示于此。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(liveSteps, key = { "${it.stepIndex}-${it.timestampMs}" }) { step ->
                LiveStepCard(step = step)
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SubsystemMiniCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        color = SlateSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (active) accent.copy(alpha = 0.45f) else HairlineBorder),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LiveStepCard(step: LiveStepItem) {
    val accent = if (step.success) SignalTeal else AlertCoral
    HardwarePanel(borderColor = accent.copy(alpha = 0.35f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "STEP #${step.stepIndex} · ${step.actionSummary}",
                style = MaterialTheme.typography.labelMedium,
                color = accent,
            )
            Text(
                text = "${step.latencyMs}ms · Δ${"%.1f".format(step.diffPercent)}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (step.thought.isNotBlank()) {
            Text(
                text = step.thought,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (step.commandJson.isNotBlank()) {
            Surface(
                color = ObsidianCanvas,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = step.commandJson,
                    style = MaterialTheme.typography.labelSmall,
                    color = LogicIndigo,
                    modifier = Modifier.padding(8.dp),
                )
            }
        }
        if (step.errorText.isNotBlank()) {
            Text(
                text = step.errorText,
                style = MaterialTheme.typography.bodySmall,
                color = AlertCoral,
            )
        }
    }
}
