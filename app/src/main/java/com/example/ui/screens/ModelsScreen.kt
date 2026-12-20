package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.AgentConfig
import com.example.model.LlmBackendPreset
import com.example.model.VlmConnectionResult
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

@Composable
fun ModelsScreen(
    config: AgentConfig,
    isTesting: Boolean,
    testResult: VlmConnectionResult?,
    discoveredModels: List<String>,
    singleShotResult: String,
    isRunningSingleShot: Boolean,
    onApplyPreset: (LlmBackendPreset) -> Unit,
    onUpdateConfig: ((AgentConfig) -> AgentConfig) -> Unit,
    onTestConnection: () -> Unit,
    onPickTestImage: () -> Unit,
    onRunSingleShotTest: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var groundingPrompt by remember { mutableStateOf("找到界面上的主要操作按钮并返回 tap 坐标") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Backend Preset Selector
        item {
            HardwarePanel {
                SectionHeader(
                    title = "本地大模型服务端",
                    icon = Icons.Outlined.SettingsEthernet,
                    trailing = {
                        StatusPill(
                            label = config.backendPreset.displayName,
                            active = true,
                            accentColor = LogicIndigo,
                        )
                    },
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LlmBackendPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = config.backendPreset == preset,
                            onClick = { onApplyPreset(preset) },
                            label = { Text(preset.displayName) },
                        )
                    }
                }

                Text(
                    text = "参考启动命令：${config.backendPreset.hint}",
                    style = MaterialTheme.typography.labelSmall,
                    color = PrecisionAmber,
                )

                OutlinedTextField(
                    value = config.baseUrl,
                    onValueChange = { url -> onUpdateConfig { it.copy(baseUrl = url) } },
                    label = { Text("OpenAI 兼容 Base URL (局域网 HTTP)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SignalTeal,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = SlateSurfaceHigh,
                        unfocusedContainerColor = SlateSurfaceHigh,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vlm_base_url_input"),
                )

                OutlinedTextField(
                    value = config.modelName,
                    onValueChange = { name -> onUpdateConfig { it.copy(modelName = name) } },
                    label = { Text("视觉模型名称 (如 qwen2.5vl:7b / gemma3:12b)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SignalTeal,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = SlateSurfaceHigh,
                        unfocusedContainerColor = SlateSurfaceHigh,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vlm_model_input"),
                )

                OutlinedTextField(
                    value = config.apiKey,
                    onValueChange = { key -> onUpdateConfig { it.copy(apiKey = key) } },
                    label = { Text("API Key（本地 Ollama/LM Studio 可留空）") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SignalTeal,
                        unfocusedBorderColor = HairlineBorder,
                        focusedContainerColor = SlateSurfaceHigh,
                        unfocusedContainerColor = SlateSurfaceHigh,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = onTestConnection,
                    enabled = !isTesting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalTeal,
                        contentColor = ObsidianCanvas,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("test_vlm_button"),
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ObsidianCanvas,
                        )
                    } else {
                        Icon(Icons.Outlined.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (isTesting) "正在测试连通性..." else "测试连接并拉取本地模型")
                }

                testResult?.let { res ->
                    Surface(
                        color = if (res.success) SignalTeal.copy(alpha = 0.12f) else AlertCoral.copy(alpha = 0.12f),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, if (res.success) SignalTeal.copy(alpha = 0.4f) else AlertCoral.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = res.message,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (res.success) SignalTeal else AlertCoral,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                if (discoveredModels.isNotEmpty()) {
                    Text("已发现模型（点击切换）：", style = MaterialTheme.typography.bodySmall)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        discoveredModels.forEach { modelId ->
                            FilterChip(
                                selected = config.modelName == modelId,
                                onClick = { onUpdateConfig { it.copy(modelName = modelId) } },
                                label = { Text(modelId, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            }
        }

        // Visual Grounding Single-Shot Test (Photo Picker)
        item {
            HardwarePanel {
                SectionHeader(title = "视觉定位单帧测试 (Photo Picker)", icon = Icons.Outlined.ImageSearch)
                Text(
                    text = "无需开启录屏权限，直接选取一张手机截图即可验证本地 VLM 是否能正确输出归一化 JSON 点击坐标。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = groundingPrompt,
                    onValueChange = { groundingPrompt = it },
                    label = { Text("测试目标指令") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPickTestImage,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pick_test_image_button"),
                    ) {
                        Text("选择测试截图")
                    }
                    FilledTonalButton(
                        onClick = { onRunSingleShotTest(groundingPrompt) },
                        enabled = !isRunningSingleShot,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("run_grounding_test_button"),
                    ) {
                        Text(if (isRunningSingleShot) "推理中..." else "执行推理")
                    }
                }
                if (singleShotResult.isNotBlank()) {
                    Surface(
                        color = ObsidianCanvas,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = singleShotResult,
                            style = MaterialTheme.typography.labelSmall,
                            color = LogicIndigo,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }

        // Agent Loop & Capture Parameters
        item {
            HardwarePanel {
                SectionHeader(title = "闭环参数与视觉帧压缩", icon = Icons.Outlined.Tune)
                Column {
                    Text(
                        text = "最大自动步数: ${config.maxSteps} 步",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = config.maxSteps.toFloat(),
                        onValueChange = { v -> onUpdateConfig { it.copy(maxSteps = v.toInt()) } },
                        valueRange = 1f..40f,
                    )
                    Text(
                        text = "动作执行后等待稳定: ${config.actionDelayMs} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = config.actionDelayMs.toFloat(),
                        onValueChange = { v -> onUpdateConfig { it.copy(actionDelayMs = v.toInt()) } },
                        valueRange = 300f..3000f,
                    )
                    Text(
                        text = "上传截图宽度: ${config.captureWidth} px   |   JPEG 质量: ${config.jpegQuality}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = config.captureWidth.toFloat(),
                        onValueChange = { v -> onUpdateConfig { it.copy(captureWidth = v.toInt()) } },
                        valueRange = 360f..1080f,
                    )
                    Slider(
                        value = config.jpegQuality.toFloat(),
                        onValueChange = { v -> onUpdateConfig { it.copy(jpegQuality = v.toInt()) } },
                        valueRange = 40f..92f,
                    )
                }
            }
        }

        // System Prompt Editor
        item {
            HardwarePanel {
                SectionHeader(title = "Agent 系统提示词 (JSON Schema)", icon = Icons.Outlined.Psychology)
                OutlinedTextField(
                    value = config.systemPrompt,
                    onValueChange = { p -> onUpdateConfig { it.copy(systemPrompt = p) } },
                    minLines = 6,
                    maxLines = 12,
                    textStyle = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { onUpdateConfig { it.copy(systemPrompt = AgentConfig.DEFAULT_SYSTEM_PROMPT) } },
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("恢复默认提示词")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
