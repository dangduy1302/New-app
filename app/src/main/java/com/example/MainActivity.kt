package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.bluetooth.SonyDeviceCatalog
import com.example.data.PopupThemeMode
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.components.BatteryShowcaseCard
import com.example.ui.components.InAppPopupPreviewDialog
import com.example.ui.components.LiquidGlassAuroraBackground
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.PairedDevicesCard
import com.example.ui.components.PermissionsAndServiceCard
import com.example.ui.components.PopupCustomizeScreen
import com.example.ui.theme.LocalAppDark
import com.example.ui.theme.SonyBudsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SonyBudsAppScreen()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonyBudsAppScreen(
    viewModel: MainViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showInAppPreviewDialog by rememberSaveable { mutableStateOf(false) }

    val homeScrollState = rememberScrollState()
    val customizeScrollState = rememberScrollState()

    var guidedActive by rememberSaveable { mutableStateOf(false) }
    var currentGuidedStepName by rememberSaveable { mutableStateOf("") }
    var attemptedStepsCsv by rememberSaveable { mutableStateOf("") }

    fun parseAttempted(csv: String): Set<String> =
        csv.split(',').filter { it.isNotBlank() }.toSet()

    fun buildOverlayIntent(): Intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}"),
    )

    @SuppressLint("BatteryLife")
    fun buildBatteryIntents(): Pair<Intent, Intent> = Pair(
        Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        ),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
    )

    fun buildFullScreenIntents(): Pair<Intent, Intent>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Pair(
                Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:${context.packageName}"),
                ),
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        } else {
            null
        }
    }

    lateinit var advanceGuidedSetup: (Set<String>) -> Unit

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val finishedStep = currentGuidedStepName
        val shouldContinue = guidedActive && finishedStep.isNotBlank()
        viewModel.refreshEnvironment()
        if (shouldContinue) {
            val updatedAttempted = parseAttempted(attemptedStepsCsv) + finishedStep
            attemptedStepsCsv = updatedAttempted.joinToString(",")
            advanceGuidedSetup(updatedAttempted)
        }
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val finishedStep = currentGuidedStepName
        val shouldContinue = guidedActive && finishedStep.isNotBlank()
        viewModel.refreshEnvironment()
        if (shouldContinue) {
            val updatedAttempted = parseAttempted(attemptedStepsCsv) + finishedStep
            attemptedStepsCsv = updatedAttempted.joinToString(",")
            advanceGuidedSetup(updatedAttempted)
        }
    }

    advanceGuidedSetup = { attemptedInput ->
        val attempted = attemptedInput.toMutableSet()
        val perms = viewModel.refreshAndGetPermissions()

        var launched = false
        while (!launched) {
            val runtimeMissing = buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !perms.hasBluetoothConnect) {
                    add(Manifest.permission.BLUETOOTH_CONNECT)
                    add(Manifest.permission.BLUETOOTH_SCAN)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !perms.hasNotificationPermission) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            when {
                runtimeMissing.isNotEmpty() && !attempted.contains("RUNTIME") -> {
                    currentGuidedStepName = "RUNTIME"
                    attemptedStepsCsv = attempted.joinToString(",")
                    val ok = runCatching {
                        permissionsLauncher.launch(runtimeMissing.toTypedArray())
                    }.isSuccess
                    if (ok) {
                        launched = true
                    } else {
                        attempted.add("RUNTIME")
                    }
                }

                !perms.hasOverlayPermission && !attempted.contains("OVERLAY") -> {
                    currentGuidedStepName = "OVERLAY"
                    attemptedStepsCsv = attempted.joinToString(",")
                    val ok = runCatching {
                        settingsLauncher.launch(buildOverlayIntent())
                    }.isSuccess
                    if (ok) {
                        launched = true
                    } else {
                        attempted.add("OVERLAY")
                    }
                }

                !perms.ignoringBatteryOptimizations && !attempted.contains("BATTERY") -> {
                    currentGuidedStepName = "BATTERY"
                    attemptedStepsCsv = attempted.joinToString(",")
                    val (direct, fallback) = buildBatteryIntents()
                    val ok = runCatching { settingsLauncher.launch(direct) }.isSuccess ||
                        runCatching { settingsLauncher.launch(fallback) }.isSuccess
                    if (ok) {
                        launched = true
                    } else {
                        attempted.add("BATTERY")
                    }
                }

                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    !perms.canUseFullScreenIntent &&
                    !attempted.contains("FULL_SCREEN") -> {
                    currentGuidedStepName = "FULL_SCREEN"
                    attemptedStepsCsv = attempted.joinToString(",")
                    val pair = buildFullScreenIntents()
                    val ok = pair != null && (
                        runCatching { settingsLauncher.launch(pair.first) }.isSuccess ||
                            runCatching { settingsLauncher.launch(pair.second) }.isSuccess
                        )
                    if (ok) {
                        launched = true
                    } else {
                        attempted.add("FULL_SCREEN")
                    }
                }

                else -> {
                    guidedActive = false
                    currentGuidedStepName = ""
                    attemptedStepsCsv = ""
                    if (perms.allCoreGranted) {
                        viewModel.startMonitorService()
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_setup_complete),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.toast_setup_partial),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    break
                }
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

    fun startGuidedPermissionSetup() {
        guidedActive = true
        currentGuidedStepName = ""
        attemptedStepsCsv = ""
        advanceGuidedSetup(emptySet())
    }

    fun requestOverlayPermission() {
        guidedActive = false
        currentGuidedStepName = ""
        runCatching { settingsLauncher.launch(buildOverlayIntent()) }
    }

    fun openAutoStartOrAppSettings() {
        guidedActive = false
        currentGuidedStepName = ""
        val fallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching { settingsLauncher.launch(fallback) }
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
        } else if (!uiState.permissions.allCoreGranted) {
            startGuidedPermissionSetup()
        } else {
            viewModel.startMonitorService()
        }
    }

    val systemDark = isSystemInDarkTheme()
    val isDark = when (uiState.settings.themeMode) {
        PopupThemeMode.LIGHT_CERAMIC -> false
        PopupThemeMode.DARK_OBSIDIAN -> true
        PopupThemeMode.FOLLOW_SYSTEM -> systemDark
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? ComponentActivity)?.window ?: return@SideEffect
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = !isDark
            insets.isAppearanceLightNavigationBars = !isDark
        }
    }

    val tabEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    SonyBudsTheme(darkTheme = isDark) {
        LiquidGlassAuroraBackground(isDark = isDark) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent,
                        ),
                    )
                },
            ) { innerPadding ->
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = innerPadding.calculateTopPadding()),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val dir = if (targetState > initialState) 1 else -1
                            (fadeIn(tween(200, easing = tabEase)) +
                                slideInHorizontally(tween(240, easing = tabEase)) { it / 8 * dir })
                                .togetherWith(
                                    fadeOut(tween(150)) +
                                        slideOutHorizontally(tween(200, easing = tabEase)) { -it / 10 * dir },
                                )
                        },
                        label = "tab_switch",
                        modifier = Modifier.fillMaxSize(),
                    ) { tab ->
                        val scrollState = if (tab == 0) homeScrollState else customizeScrollState
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 600.dp)
                                    .fillMaxWidth()
                                    .verticalScroll(scrollState)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                if (tab == 0) {
                                    HomeDashboardContent(
                                        uiState = uiState,
                                        onPreviewPopup = { handlePreviewPopup(fromCustomizeTab = false) },
                                        onRefreshBattery = {
                                            if (!viewModel.refreshBattery()) {
                                                startGuidedPermissionSetup()
                                            }
                                        },
                                        onStartGuidedSetup = ::startGuidedPermissionSetup,
                                        onOpenAutoStartSettings = ::openAutoStartOrAppSettings,
                                        onToggleService = ::handleToggleService,
                                    )
                                } else {
                                    val selectedPreset = remember(uiState.settings.previewModelCode) {
                                        SonyDeviceCatalog.previewPresets.firstOrNull {
                                            it.modelCode.equals(uiState.settings.previewModelCode, ignoreCase = true)
                                        } ?: SonyDeviceCatalog.previewPresets.first()
                                    }
                                    val sampleBattery = viewModel.resolvePreviewBattery(selectedPreset, uiState)

                                    PopupCustomizeScreen(
                                        settings = uiState.settings,
                                        previewDevice = selectedPreset,
                                        previewBattery = sampleBattery,
                                        onThemeModeChange = viewModel::setThemeMode,
                                        onAutoDismissChange = viewModel::setAutoDismissSeconds,
                                        onPositionChange = viewModel::setPopupPosition,
                                        onAutoShowChange = viewModel::setAutoShowOnConnect,
                                        onShowImagesChange = viewModel::setShowProductImages,
                                        onPreviewModelChange = viewModel::setPreviewModelCode,
                                        onTriggerOverlayPreview = { handlePreviewPopup(fromCustomizeTab = true) },
                                    )
                                }

                                Spacer(modifier = Modifier.height(104.dp))
                            }
                        }
                    }

                    FloatingGlassBottomBar(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 14.dp, start = 24.dp, end = 24.dp),
                    )
                }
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
}

@Composable
private fun HomeDashboardContent(
    uiState: MainUiState,
    onPreviewPopup: () -> Unit,
    onRefreshBattery: () -> Unit,
    onStartGuidedSetup: () -> Unit,
    onOpenAutoStartSettings: () -> Unit,
    onToggleService: () -> Unit,
) {
    BatteryShowcaseCard(
        liveState = uiState.liveState,
        showProductImages = uiState.settings.showProductImages,
        onPreviewPopup = onPreviewPopup,
        onRefreshBattery = onRefreshBattery,
    )

    PermissionsAndServiceCard(
        permissions = uiState.permissions,
        serviceRunning = uiState.liveState.serviceRunning,
        onStartGuidedSetup = onStartGuidedSetup,
        onOpenAutoStartSettings = onOpenAutoStartSettings,
        onToggleService = onToggleService,
    )

    PairedDevicesCard(
        bluetoothEnabled = uiState.bluetoothEnabled,
        hasPermission = uiState.permissions.hasBluetoothConnect,
        devices = uiState.pairedDevices,
    )
}

@Composable
private fun FloatingGlassBottomBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalAppDark.current
    val activeBg = if (isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.90f)
    val activeBorder = BorderStroke(
        width = 0.8.dp,
        color = if (isDark) Color.White.copy(alpha = 0.24f) else Color.White,
    )

    LiquidGlassCard(
        modifier = modifier
            .widthIn(max = 268.dp)
            .fillMaxWidth()
            .height(58.dp),
        shape = RoundedCornerShape(29.dp),
        isDark = isDark,
        elevation = 16.dp,
        fillAlpha = if (isDark) 0.62f else 0.74f,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp),
        ) {
            val tabWidth = maxWidth / 2
            val indicatorOffset by animateDpAsState(
                targetValue = if (selectedTab == 0) 0.dp else tabWidth,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
                label = "nav_pill",
            )

            Surface(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(tabWidth)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(24.dp),
                color = activeBg,
                border = activeBorder,
                shadowElevation = if (!isDark) 2.dp else 0.dp,
                content = {},
            )

            Row(modifier = Modifier.fillMaxSize()) {
                GlassTabItem(
                    selected = selectedTab == 0,
                    label = stringResource(R.string.nav_home),
                    icon = if (selectedTab == 0) Icons.Filled.Headphones else Icons.Outlined.Headphones,
                    testTag = "nav_home_tab",
                    onClick = { onSelectTab(0) },
                    modifier = Modifier.weight(1f),
                )
                GlassTabItem(
                    selected = selectedTab == 1,
                    label = stringResource(R.string.nav_customize),
                    icon = if (selectedTab == 1) Icons.Filled.Tune else Icons.Outlined.Tune,
                    testTag = "nav_customize_tab",
                    onClick = { onSelectTab(1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun GlassTabItem(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeFg = MaterialTheme.colorScheme.onSurface
    val inactiveFg = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxHeight()
            .testTag(testTag)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) activeFg else inactiveFg,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) activeFg else inactiveFg,
            maxLines = 1,
        )
    }
}
