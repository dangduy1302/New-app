package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.bluetooth.SonyDeviceCatalog
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.components.BatteryShowcaseCard
import com.example.ui.components.GlassNavDestination
import com.example.ui.components.InAppPopupPreviewDialog
import com.example.ui.components.LiquidGlassBackdrop
import com.example.ui.components.LiquidGlassBottomBar
import com.example.ui.components.PairedDevicesCard
import com.example.ui.components.PermissionsAndServiceCard
import com.example.ui.components.PopupCustomizeScreen
import com.example.ui.theme.SonyBudsTheme
import com.example.ui.theme.resolveDarkTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            SonyBudsTheme(darkTheme = resolveDarkTheme(uiState.settings.themeMode)) {
                SonyBudsAppScreen(viewModel = viewModel, providedState = uiState)
            }
        }
    }
}

@Composable
fun SonyBudsAppScreen(
    viewModel: MainViewModel = viewModel(),
    providedState: MainUiState? = null,
) {
    val collectedState by viewModel.uiState.collectAsStateWithLifecycle()
    val uiState = providedState ?: collectedState
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showInAppPreviewDialog by rememberSaveable { mutableStateOf(false) }
    var autoGuideOverlayAfterRuntime by rememberSaveable { mutableStateOf(false) }

    val overlayLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshEnvironment()
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.refreshEnvironment()
        if (autoGuideOverlayAfterRuntime) {
            autoGuideOverlayAfterRuntime = false
            val btOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            if (btOk && notifOk && !Settings.canDrawOverlays(context)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
                overlayLauncher.launch(intent)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshEnvironment()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
        overlayLauncher.launch(intent)
    }

    fun requestNextMissingPermission() {
        val missingRuntime = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !uiState.permissions.hasBluetoothConnect) {
            missingRuntime += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !uiState.permissions.hasNotificationPermission) {
            missingRuntime += Manifest.permission.POST_NOTIFICATIONS
        }
        if (missingRuntime.isNotEmpty()) {
            autoGuideOverlayAfterRuntime = !uiState.permissions.hasOverlayPermission
            permissionsLauncher.launch(missingRuntime.toTypedArray())
            return
        }
        if (!uiState.permissions.hasOverlayPermission) {
            requestOverlayPermission()
        } else {
            viewModel.refreshEnvironment()
        }
    }

    fun handlePreviewPopup(fromCustomizeTab: Boolean = false) {
        val presetDevice = if (fromCustomizeTab) {
            SonyDeviceCatalog.previewPresets.firstOrNull {
                it.modelCode.equals(uiState.settings.previewModelCode, ignoreCase = true)
            }
        } else {
            null
        }
        val openedRealOverlay = viewModel.triggerSystemPopupPreview(overrideDevice = presetDevice)
        if (!openedRealOverlay) {
            showInAppPreviewDialog = true
        }
    }

    fun handleToggleService() {
        if (uiState.liveState.serviceRunning) {
            viewModel.stopMonitorService()
        } else {
            val missingPerms = mutableListOf<String>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !uiState.permissions.hasBluetoothConnect) {
                missingPerms += Manifest.permission.BLUETOOTH_CONNECT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !uiState.permissions.hasNotificationPermission) {
                missingPerms += Manifest.permission.POST_NOTIFICATIONS
            }
            if (missingPerms.isNotEmpty()) {
                permissionsLauncher.launch(missingPerms.toTypedArray())
                return
            }
            if (!uiState.permissions.hasOverlayPermission) {
                requestOverlayPermission()
                return
            }
            viewModel.startMonitorService()
        }
    }

    val destinations = listOf(
        GlassNavDestination(
            label = stringResource(R.string.nav_home),
            selectedIcon = Icons.Filled.Headphones,
            unselectedIcon = Icons.Outlined.Headphones,
            testTag = "nav_home_tab",
        ),
        GlassNavDestination(
            label = stringResource(R.string.nav_customize),
            selectedIcon = Icons.Filled.Tune,
            unselectedIcon = Icons.Outlined.Tune,
            testTag = "nav_customize_tab",
        ),
    )

    LiquidGlassBackdrop {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Minimal Liquid Glass Top Header
                Row(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        softWrap = false,
                    )
                    val seriesTag = uiState.liveState.detectedDevice?.seriesTag
                    if (!seriesTag.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
                            border = BorderStroke(
                                width = 0.75.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                            ),
                        ) {
                            Text(
                                text = seriesTag,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .widthIn(max = 600.dp)
                        .fillMaxWidth(),
                ) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            (fadeIn(tween(240)) + slideInHorizontally(tween(280)) { dir * it / 8 })
                                .togetherWith(fadeOut(tween(180)) + slideOutHorizontally(tween(220)) { -dir * it / 8 })
                        },
                        label = "tab_slide",
                    ) { tab ->
                        Column(
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            if (tab == 0) {
                                HomeDashboardContent(
                                    uiState = uiState,
                                    onPreviewPopup = { handlePreviewPopup(fromCustomizeTab = false) },
                                    onRefreshBattery = { viewModel.refreshBattery() },
                                    onRequestNextPermission = ::requestNextMissingPermission,
                                    onToggleService = ::handleToggleService,
                                    onToggleYieldMode = {
                                        viewModel.setYieldToSoundConnect(!uiState.settings.yieldToSoundConnect)
                                    },
                                )
                            } else {
                                val selectedPreset = viewModel.resolvePreviewDevice(uiState)
                                val sampleBattery = viewModel.resolvePreviewBattery(selectedPreset, uiState)

                                PopupCustomizeScreen(
                                    settings = uiState.settings,
                                    previewDevice = selectedPreset,
                                    previewBattery = sampleBattery,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onAutoDismissChange = viewModel::setAutoDismissSeconds,
                                    onPositionChange = viewModel::setPopupPosition,
                                    onTriggerOverlayPreview = { handlePreviewPopup(fromCustomizeTab = false) },
                                )
                            }
                        }
                    }
                }

                // Chừa khoảng trống cho thanh điều hướng viên thuốc nổi phía dưới
                Spacer(modifier = Modifier.height(104.dp))
            }

            // Floating Liquid Glass Pill Bottom Navigation Bar
            LiquidGlassBottomBar(
                destinations = destinations,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (showInAppPreviewDialog) {
        val previewDevice = if (selectedTab == 1) {
            SonyDeviceCatalog.previewPresets.firstOrNull {
                it.modelCode.equals(uiState.settings.previewModelCode, ignoreCase = true)
            } ?: viewModel.resolvePreviewDevice(uiState)
        } else {
            viewModel.resolvePreviewDevice(uiState)
        }
        val previewBattery = viewModel.resolvePreviewBattery(previewDevice, uiState)
        InAppPopupPreviewDialog(
            settings = uiState.settings,
            deviceInfo = previewDevice,
            battery = previewBattery,
            onGrantOverlay = ::requestOverlayPermission,
            onDismiss = { showInAppPreviewDialog = false },
        )
    }
}

@Composable
private fun HomeDashboardContent(
    uiState: MainUiState,
    onPreviewPopup: () -> Unit,
    onRefreshBattery: () -> Unit,
    onRequestNextPermission: () -> Unit,
    onToggleService: () -> Unit,
    onToggleYieldMode: () -> Unit,
) {
    BatteryShowcaseCard(
        liveState = uiState.liveState,
        showProductImages = true,
        yieldToSoundConnect = uiState.settings.yieldToSoundConnect,
        onPreviewPopup = onPreviewPopup,
        onToggleService = onToggleService,
        onToggleYieldMode = onToggleYieldMode,
        onRefreshBattery = onRefreshBattery,
    )

    PermissionsAndServiceCard(
        permissions = uiState.permissions,
        serviceRunning = uiState.liveState.serviceRunning,
        onRequestNextPermission = onRequestNextPermission,
    )

    PairedDevicesCard(
        bluetoothEnabled = uiState.bluetoothEnabled,
        hasPermission = uiState.permissions.hasBluetoothConnect,
        devices = uiState.pairedDevices,
    )
}
