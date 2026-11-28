package com.example

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.ui.MayaViewModel
import com.example.ui.components.StarkBadge
import com.example.ui.screens.BrainsScreen
import com.example.ui.screens.CockpitScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.MacrosScreen
import com.example.ui.screens.ProtocolsScreen
import com.example.ui.screens.VisionHudScreen
import com.example.ui.theme.LocalStarkColors
import com.example.ui.theme.MayaTheme

enum class MayaWorkspace(val label: String, val icon: ImageVector) {
    COCKPIT("Cockpit", Icons.Default.Radar),
    BRAINS("Brains", Icons.Default.Hub),
    VISION("Vision", Icons.Default.Layers),
    PROTOCOLS("Protocols", Icons.Default.Tune),
    MACROS("Macros", Icons.Default.AutoFixHigh),
    TELEMETRY("System", Icons.Default.Memory)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1 (MANDATORY): Configure Firebase App Check with launch intent before UI or ViewModels
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            MayaRootApp()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MayaRootApp(viewModel: MayaViewModel = viewModel()) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hudRunning by viewModel.floatingHudRunning.collectAsStateWithLifecycle()
    val statusToast by viewModel.statusToast.collectAsStateWithLifecycle()

    var currentWorkspace by rememberSaveable { mutableStateOf(MayaWorkspace.COCKPIT) }
    val snackbarHostState = remember { SnackbarHostState() }

    val multiPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshDiagnostics()
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            viewModel.onLiveScreenPermissionGranted(result.resultCode, data)
        }
    }

    val requestLiveScreenCapture = {
        val mpm = context.getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE)
            as android.media.projection.MediaProjectionManager
        mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    val requestMicAndNotif = {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        multiPermissionLauncher.launch(perms)
    }

    val openAccessibilitySettings = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Unit
    }
    val openOverlaySettings = {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
        Unit
    }
    val openDndSettings = {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        Unit
    }
    val openWriteSettings = {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
        Unit
    }

    LaunchedEffect(statusToast) {
        val msg = statusToast ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    // Pause background telemetry polling immediately when app goes to background (zero battery drain)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.setAppForeground(true)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        viewModel.setAppForeground(false)
    }

    // Back press on any secondary workspace returns cleanly to the Cockpit
    BackHandler(enabled = currentWorkspace != MayaWorkspace.COCKPIT) {
        currentWorkspace = MayaWorkspace.COCKPIT
    }

    MayaTheme(
        darkTheme = settings.darkTheme,
        hudOpacity = settings.hudOpacity
    ) {
        val stark = LocalStarkColors.current
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 680.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "M.A.Y.A.",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                StarkBadge(
                                    text = currentWorkspace.label.uppercase(),
                                    color = stark.gold,
                                    containerColor = stark.goldContainer
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    if (!Settings.canDrawOverlays(context)) {
                                        openOverlaySettings()
                                    } else {
                                        viewModel.toggleFloatingHud()
                                    }
                                },
                                modifier = Modifier.testTag("topbar_hud_toggle")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PictureInPictureAlt,
                                    contentDescription = if (hudRunning) "Stop Floating HUD" else "Launch Floating Arc-Reactor HUD",
                                    tint = if (hudRunning) stark.emerald else MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { viewModel.setDarkTheme(!settings.darkTheme) },
                                modifier = Modifier.testTag("topbar_theme_toggle")
                            ) {
                                Icon(
                                    imageVector = if (settings.darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = "Toggle Light or Dark Stark Theme",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    )
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            MayaWorkspace.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentWorkspace == tab,
                                    onClick = {
                                        currentWorkspace = tab
                                        if (tab == MayaWorkspace.TELEMETRY) {
                                            viewModel.refreshDiagnostics()
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    },
                                    alwaysShowLabel = true,
                                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(
                            modifier = Modifier.fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            MayaWorkspace.entries.forEach { tab ->
                                NavigationRailItem(
                                    selected = currentWorkspace == tab,
                                    onClick = {
                                        currentWorkspace = tab
                                        if (tab == MayaWorkspace.TELEMETRY) {
                                            viewModel.refreshDiagnostics()
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 760.dp)
                                .fillMaxHeight()
                        ) {
                            when (currentWorkspace) {
                                MayaWorkspace.COCKPIT -> CockpitScreen(
                                    viewModel = viewModel,
                                    onOpenCalibration = { currentWorkspace = MayaWorkspace.TELEMETRY },
                                    onRequestMicPermission = requestMicAndNotif,
                                    onRequestLiveScreenCapture = requestLiveScreenCapture
                                )
                                MayaWorkspace.BRAINS -> BrainsScreen(viewModel = viewModel)
                                MayaWorkspace.VISION -> VisionHudScreen(
                                    viewModel = viewModel,
                                    onOpenOverlaySettings = openOverlaySettings,
                                    onRequestLiveScreenCapture = requestLiveScreenCapture
                                )
                                MayaWorkspace.PROTOCOLS -> ProtocolsScreen(viewModel = viewModel)
                                MayaWorkspace.MACROS -> MacrosScreen(viewModel = viewModel)
                                MayaWorkspace.TELEMETRY -> DiagnosticsScreen(
                                    viewModel = viewModel,
                                    onOpenAccessibilitySettings = openAccessibilitySettings,
                                    onOpenOverlaySettings = openOverlaySettings,
                                    onOpenDndSettings = openDndSettings,
                                    onOpenWriteSettings = openWriteSettings,
                                    onRequestMicAndNotif = requestMicAndNotif
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
