package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ActionStepEntity
import com.example.data.local.TaskRunEntity
import com.example.ui.components.HardwarePanel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LogicIndigo
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.PrecisionAmber
import com.example.ui.theme.SignalTeal
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogsScreen(
    runs: List<TaskRunEntity>,
    observeSteps: (Long) -> Flow<List<ActionStepEntity>>,
    onDeleteRun: (Long) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expandedRunId by remember { mutableLongStateOf(-1L) }
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Firmware / hardware.md Quick Summary Card
        item {
            HardwarePanel(borderColor = SignalTeal.copy(alpha = 0.35f)) {
                SectionHeader(title = "固件与烧录速查 (/hardware.md)", icon = Icons.Outlined.Memory)
                Text(
                    text = "完整 Arduino-ESP32 + TinyUSB 复合 HID 固件代码、NimBLE 可选双模服务、PlatformIO 配置及 build.sh / flash.sh 一键脚本已同步生成在项目根目录 hardware.md。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    color = ObsidianCanvas,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "VID/PID: 0x303A:0x8231 (S3-Agent HID Bridge)\n" +
                            "编译: ./hardware/build.sh xiao   (或 devkitc)\n" +
                            "烧录: ./hardware/flash.sh xiao /dev/ttyACM0\n" +
                            "协议: {\"cmd\":\"tap\",\"x\":500,\"y\":750,\"mode\":\"abs\"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalTeal,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }

        // Run History Header
        item {
            SectionHeader(
                title = "历史自动化记录 (${runs.size})",
                icon = Icons.Outlined.History,
                trailing = {
                    if (runs.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onClearAll,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("clear_all_logs_button"),
                        ) {
                            Text("清空")
                        }
                    }
                },
            )
        }

        if (runs.isEmpty()) {
            item {
                HardwarePanel {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp),
                        )
                        Text(
                            text = "暂无本地执行记录。在「控制台」启动或单步执行任务后，所有步骤思考、坐标与帧差校验结果会保存在本地 Room 数据库。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(runs, key = { it.id }) { run ->
                val expanded = expandedRunId == run.id
                val steps by observeSteps(run.id).collectAsStateWithLifecycle(initialValue = emptyList())
                val statusColor = when {
                    run.status.contains("完成") -> SignalTeal
                    run.status.contains("失败") || run.status.contains("异常") || run.status.contains("急停") -> AlertCoral
                    else -> PrecisionAmber
                }

                HardwarePanel(
                    modifier = Modifier.clickable {
                        expandedRunId = if (expanded) -1L else run.id
                    },
                    borderColor = if (expanded) SignalTeal.copy(alpha = 0.5f) else HairlineBorder,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(label = run.status, active = true, accentColor = statusColor)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = timeFmt.format(Date(run.startedAtMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            IconButton(onClick = { onDeleteRun(run.id) }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "删除此条记录",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    Text(
                        text = run.goal,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "模型: ${run.modelName} · 共 ${run.stepCount} 步" +
                            (if (run.summary.isNotBlank()) " · ${run.summary}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    AnimatedVisibility(visible = expanded) {
                        Column(
                            modifier = Modifier.padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (steps.isEmpty()) {
                                Text(
                                    text = "该任务暂无步骤明细。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                steps.forEach { st ->
                                    Surface(
                                        color = ObsidianCanvas,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, HairlineBorder),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = "#${st.stepIndex} ${st.actionType.uppercase()} · ${st.latencyMs}ms · Δ${"%.1f".format(st.diffPercent)}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (st.success) SignalTeal else AlertCoral,
                                            )
                                            if (st.thought.isNotBlank()) {
                                                Text(st.thought, style = MaterialTheme.typography.bodySmall)
                                            }
                                            if (st.hidCommand.isNotBlank()) {
                                                Text(
                                                    text = st.hidCommand,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = LogicIndigo,
                                                )
                                            }
                                            if (st.errorText.isNotBlank()) {
                                                Text(
                                                    text = st.errorText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = AlertCoral,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
