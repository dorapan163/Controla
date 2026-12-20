package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppTab
import com.example.ui.MainViewModel
import com.example.ui.screens.BridgeScreen
import com.example.ui.screens.ConsoleScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.S3AgentTheme
import com.example.ui.theme.SignalTeal
import com.example.ui.theme.SignalTealDim
import com.example.ui.theme.SlateSurface

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            S3AgentTheme {
                S3AgentRoot()
            }
        }
    }
}

@Composable
private fun S3AgentRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val selectedTab by vm.selectedTab.collectAsStateWithLifecycle()
    val esp32Status by vm.esp32Status.collectAsStateWithLifecycle()
    val usbDevices by vm.usbDevices.collectAsStateWithLifecycle()
    val protocolLogs by vm.protocolLogs.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val isCapturing by vm.isCapturing.collectAsStateWithLifecycle()
    val latestFrame by vm.latestFrame.collectAsStateWithLifecycle()
    val agentPhase by vm.agentPhase.collectAsStateWithLifecycle()
    val agentStatusMessage by vm.agentStatusMessage.collectAsStateWithLifecycle()
    val goalText by vm.goalText.collectAsStateWithLifecycle()
    val currentStep by vm.currentStep.collectAsStateWithLifecycle()
    val lastDiffPercent by vm.lastDiffPercent.collectAsStateWithLifecycle()
    val liveSteps by vm.liveSteps.collectAsStateWithLifecycle()
    val taskRuns by vm.taskRuns.collectAsStateWithLifecycle()
    val isTestingVlm by vm.isTestingVlm.collectAsStateWithLifecycle()
    val vlmTestResult by vm.vlmTestResult.collectAsStateWithLifecycle()
    val discoveredModels by vm.discoveredModels.collectAsStateWithLifecycle()
    val singleShotResult by vm.singleShotResult.collectAsStateWithLifecycle()
    val isRunningSingleShot by vm.isRunningSingleShot.collectAsStateWithLifecycle()

    // Return to Console tab on system Back press from secondary tabs
    BackHandler(enabled = selectedTab != AppTab.CONSOLE) {
        vm.selectTab(AppTab.CONSOLE)
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            vm.startMediaProjection(result.resultCode, data)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            vm.loadTestImageUri(uri)
        }
    }

    val toggleCapture: () -> Unit = {
        if (isCapturing) {
            vm.stopMediaProjection()
        } else {
            val needNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (needNotif) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = ObsidianCanvas,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = SlateSurface) {
                        AppTab.entries.forEach { tab ->
                            val selected = tab == selectedTab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { vm.selectTab(tab) },
                                icon = { TabIcon(tab = tab, selected = selected) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = SignalTeal,
                                    selectedTextColor = SignalTeal,
                                    indicatorColor = SignalTealDim,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(containerColor = SlateSurface) {
                        AppTab.entries.forEach { tab ->
                            val selected = tab == selectedTab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { vm.selectTab(tab) },
                                icon = { TabIcon(tab = tab, selected = selected) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val contentModifier = Modifier.widthIn(max = 760.dp)
                    when (selectedTab) {
                        AppTab.CONSOLE -> ConsoleScreen(
                            esp32Status = esp32Status,
                            config = config,
                            isCapturing = isCapturing,
                            latestFrame = latestFrame,
                            agentPhase = agentPhase,
                            statusMessage = agentStatusMessage,
                            goalText = goalText,
                            currentStep = currentStep,
                            lastDiffPercent = lastDiffPercent,
                            liveSteps = liveSteps,
                            onGoalChange = vm::updateGoal,
                            onStartAgent = { vm.startAgent(singleStep = false) },
                            onStepOnce = { vm.startAgent(singleStep = true) },
                            onStopAgent = vm::stopAgent,
                            onToggleCapture = toggleCapture,
                            onNavigateTab = vm::selectTab,
                            modifier = contentModifier,
                        )
                        AppTab.BRIDGE -> BridgeScreen(
                            esp32Status = esp32Status,
                            usbDevices = usbDevices,
                            config = config,
                            protocolLogs = protocolLogs,
                            onRefreshDevices = vm::refreshUsbDevices,
                            onConnectDevice = vm::connectUsbDevice,
                            onDisconnect = vm::disconnectUsb,
                            onSetCoordinateMode = vm::setCoordinateMode,
                            onApplyCalibration = vm::applyCalibration,
                            onSendCommand = vm::sendEsp32Command,
                            onManualTap = vm::sendManualTap,
                            onManualSwipe = vm::sendManualSwipe,
                            onClearLogs = vm::clearProtocolLogs,
                            modifier = contentModifier,
                        )
                        AppTab.MODELS -> ModelsScreen(
                            config = config,
                            isTesting = isTestingVlm,
                            testResult = vlmTestResult,
                            discoveredModels = discoveredModels,
                            singleShotResult = singleShotResult,
                            isRunningSingleShot = isRunningSingleShot,
                            onApplyPreset = vm::applyPreset,
                            onUpdateConfig = vm::updateConfig,
                            onTestConnection = vm::testLocalVlm,
                            onPickTestImage = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onRunSingleShotTest = vm::runSingleShotGroundingTest,
                            modifier = contentModifier,
                        )
                        AppTab.LOGS -> LogsScreen(
                            runs = taskRuns,
                            observeSteps = vm::observeRunSteps,
                            onDeleteRun = vm::deleteRun,
                            onClearAll = vm::clearAllRuns,
                            modifier = contentModifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(tab: AppTab, selected: Boolean) {
    val icon = when (tab) {
        AppTab.CONSOLE -> if (selected) Icons.Filled.Memory else Icons.Outlined.Memory
        AppTab.BRIDGE -> if (selected) Icons.Filled.Usb else Icons.Outlined.Usb
        AppTab.MODELS -> if (selected) Icons.Filled.Psychology else Icons.Outlined.Psychology
        AppTab.LOGS -> if (selected) Icons.Filled.History else Icons.Outlined.History
    }
    Icon(imageVector = icon, contentDescription = tab.label)
}
