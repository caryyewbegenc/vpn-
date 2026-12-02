package com.begencvpn.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.begencvpn.app.ui.MainViewModel
import com.begencvpn.app.ui.screens.HomeScreen
import com.begencvpn.app.ui.screens.SettingsScreen
import com.begencvpn.app.ui.screens.SubscriptionsScreen
import com.begencvpn.app.ui.theme.BegencColors
import com.begencvpn.app.ui.theme.BegencVpnTheme
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            BegencVpnTheme {
                BegencVpnAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val dataString = intent?.dataString ?: return
        viewModel.importSmartInput(dataString)
    }
}

private enum class NavTab(val labelRes: Int, val icon: ImageVector) {
    HOME(R.string.nav_home, Icons.Rounded.Shield),
    SUBSCRIPTIONS(R.string.nav_subscriptions, Icons.Rounded.Key),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings)
}

@Composable
private fun BegencVpnAppRoot(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == AppCompatActivity.RESULT_OK) {
            viewModel.onVpnPermissionGranted()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val emptyClipboardMsg = stringResource(R.string.clipboard_empty)

    Scaffold(
        containerColor = BegencColors.BgPrimary,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar(containerColor = BegencColors.BgElevated) {
                NavTab.entries.forEachIndexed { index, tab ->
                    val selected = currentTab == index
                    NavigationBarItem(
                        selected = selected,
                        onClick = { currentTab = index },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = stringResource(tab.labelRes)
                            )
                        },
                        label = { Text(stringResource(tab.labelRes)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = BegencColors.CyanAccent,
                            selectedTextColor = BegencColors.CyanAccent,
                            unselectedIconColor = BegencColors.TextMuted,
                            unselectedTextColor = BegencColors.TextMuted,
                            indicatorColor = BegencColors.CyanAccent.copy(alpha = 0.14f)
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (NavTab.entries[currentTab]) {
                NavTab.HOME -> HomeScreen(
                    uiState = uiState,
                    onToggleConnection = {
                        viewModel.toggleConnection { intent ->
                            vpnPermissionLauncher.launch(intent)
                        }
                    },
                    onOpenServers = { currentTab = NavTab.SUBSCRIPTIONS.ordinal },
                    onQuickPaste = { clip -> viewModel.importSmartInput(clip) },
                    onEmptyClipboard = {
                        coroutineScope.launch { snackbarHostState.showSnackbar(emptyClipboardMsg) }
                    },
                    onToggleLanguage = {
                        val nextLang = if (uiState.settings.languageCode == "ru") "en" else "ru"
                        viewModel.setLanguage(nextLang)
                    }
                )

                NavTab.SUBSCRIPTIONS -> SubscriptionsScreen(
                    uiState = uiState,
                    onAddHappOrKeys = { raw -> viewModel.importSmartInput(raw) },
                    onAddSubscription = { url, name -> viewModel.addSubscription(url, name) },
                    onRefreshSubscription = { sub -> viewModel.refreshSubscription(sub) },
                    onRefreshAll = { viewModel.refreshAllSubscriptions() },
                    onPingAll = { viewModel.pingAllNodes() },
                    onSelectNode = { node ->
                        viewModel.selectNode(node)
                        currentTab = NavTab.HOME.ordinal
                    },
                    onDeleteNode = { id -> viewModel.removeStandaloneNode(id) },
                    onDeleteSubscription = { id -> viewModel.removeSubscription(id) }
                )

                NavTab.SETTINGS -> SettingsScreen(
                    uiState = uiState,
                    onSelectLanguage = { lang -> viewModel.setLanguage(lang) },
                    onUpdateSettings = { transform -> viewModel.updateSettings(transform) },
                    onClearLogs = { viewModel.clearLogs() }
                )
            }
        }
    }
}
