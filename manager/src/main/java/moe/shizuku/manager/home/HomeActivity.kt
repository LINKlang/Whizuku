package moe.shizuku.manager.home

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.window.Dialog as ComposeDialog
import moe.shizuku.manager.utils.Logger.LOGGER
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.AdbKeyException
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.adb.AdbPairingService
import moe.shizuku.manager.adb.AdbStarterHelper
import moe.shizuku.manager.adb.TcpAdbManager
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.ktx.defaultRotaryBehavior
import moe.shizuku.manager.ktx.rotarySafeBehavior
import moe.shizuku.manager.ktx.toAnnotatedString
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.management.ApplicationManagementActivity
import moe.shizuku.manager.management.AppsViewModel
import moe.shizuku.manager.management.appsViewModel
import moe.shizuku.manager.model.ServiceStatus
import moe.shizuku.manager.settings.SettingsActivity
import moe.shizuku.manager.shell.ShellTutorialActivity
import moe.shizuku.manager.starter.DfrootRoot
import moe.shizuku.manager.starter.DfrootStarterActivity
import moe.shizuku.manager.starter.Starter
import moe.shizuku.manager.starter.StarterActivity
import moe.shizuku.manager.ui.components.DynamicButtonGroup
import moe.shizuku.manager.ui.components.ShizukuAlertDialog
import moe.shizuku.manager.ui.theme.WearAppTheme
import moe.shizuku.manager.utils.AppIconCache
import moe.shizuku.manager.utils.EnvironmentUtils
import moe.shizuku.manager.utils.UserHandleCompat
import rikka.core.util.ClipboardUtils
import rikka.lifecycle.Status
import rikka.lifecycle.viewModels
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants

@SuppressLint("LocalContextResourcesRead")
@Composable
private fun AboutDialogTextContent() {
    val context = LocalContext.current
    val icon = remember {
        AppIconCache.getOrLoadBitmap(
            context,
            context.applicationInfo,
            Process.myUid() / 100000,
            context.resources.getDimensionPixelOffset(R.dimen.default_app_icon_size)
        )
    }

    val versionName = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        icon?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(48.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleMedium
        )
        versionName?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.about_description),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.about_author),
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
        )
    }
}

@Composable
private fun StopDialogTextContent() {
    Text(
        text = stringResource(R.string.dialog_stop_message),
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)
    )
}

class HomeActivity : AppActivity() {

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        checkServerStatus()
        appsModel.load()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        checkServerStatus()
    }

    private val homeModel by viewModels { HomeViewModel() }
    private val appsModel by appsViewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(ComposeView(this).apply {
            setContent {
                HomeContent(homeModel, appsModel)
            }
        })

        homeModel.serviceStatus.observe(this) {
            if (it.status == Status.SUCCESS) {
                val status = homeModel.serviceStatus.value?.data ?: return@observe
                if (status.uid == 0) {
                    if (ShizukuSettings.getLastLaunchMode() != ShizukuSettings.LaunchMethod.DFROOT) {
                        ShizukuSettings.setLastLaunchMode(ShizukuSettings.LaunchMethod.ROOT)
                    }
                } else {
                    ShizukuSettings.setLastLaunchMode(ShizukuSettings.LaunchMethod.ADB)
                }
            }
        }

        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)

        if (!Shizuku.pingBinder()) {
            if (ShizukuSettings.isTcpModeEnabled()) {
                if (!ShizukuSettings.isUserStopped()) {
                    TcpAdbManager.tryRecoverOnAppOpen(this)
                }
            } else if (!ShizukuSettings.isUserStopped()) {
                val lastLaunchMode = ShizukuSettings.getLastLaunchMode()
                if (lastLaunchMode == ShizukuSettings.LaunchMethod.ROOT) {
                    val intent = Intent(this, StarterActivity::class.java).apply {
                        putExtra(StarterActivity.EXTRA_IS_ROOT, true)
                    }
                    startActivity(intent)
                } else if (lastLaunchMode == ShizukuSettings.LaunchMethod.DFROOT) {
                    if (DfrootRoot.isAvailable()) {
                        startActivity(Intent(this, DfrootStarterActivity::class.java))
                    }
                } else if (lastLaunchMode == ShizukuSettings.LaunchMethod.ADB) {
                    val port = EnvironmentUtils.getAdbTcpPort()
                    if (port > 0) {
                        val intent = Intent(this, StarterActivity::class.java).apply {
                            putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                            putExtra(StarterActivity.EXTRA_HOST, "127.0.0.1")
                            putExtra(StarterActivity.EXTRA_PORT, port)
                        }
                        startActivity(intent)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        checkServerStatus()
        appsModel.load(onlyCount = true)

        // Update home item visibility when returning from settings
        updateItemVisibility()

        if (ShizukuSettings.isTcpModeEnabled() && !Shizuku.pingBinder() && !ShizukuSettings.isUserStopped()) {
            TcpAdbManager.tryRecoverOnAppOpen(this)
        }
    }

    private var updateItemVisibility: () -> Unit = {}

    private fun checkServerStatus() {
        homeModel.reload()
    }

    override fun onDestroy() {
        super.onDestroy()
        Shizuku.removeBinderReceivedListener(binderReceivedListener)
        Shizuku.removeBinderDeadListener(binderDeadListener)
    }

    @Composable
    private fun HomeContent(homeModel: HomeViewModel, appsModel: AppsViewModel) {
        val serviceStatusState by homeModel.serviceStatus.observeAsState()
        val grantedCountState by appsModel.grantedCount.observeAsState()
        val scrollState = rememberTransformingLazyColumnState()
        val coroutineScope = rememberCoroutineScope()

        var activeDialog by remember { mutableStateOf<String?>(null) }
        var stickyDialog by remember { mutableStateOf<String?>(null) }

        if (activeDialog != null) {
            stickyDialog = activeDialog
        }

        val status = serviceStatusState?.data ?: return
        val grantedCount = grantedCountState?.data ?: 0
        val adbPermission = status.permission
        val running = status.isRunning
        val isPrimaryUser = UserHandleCompat.myUserId() == 0

        var itemDfrootVisible by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_DFROOT)) }
        var itemWirelessAdbVisible by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_WIRELESS_ADB)) }
        var itemAdbVisible by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_ADB)) }
        var itemTerminalVisible by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_TERMINAL)) }

        updateItemVisibility = {
            itemDfrootVisible = ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_DFROOT)
            itemWirelessAdbVisible = ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_WIRELESS_ADB)
            itemAdbVisible = ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_ADB)
            itemTerminalVisible = ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_TERMINAL)
        }

        LaunchedEffect(Unit) {
            updateItemVisibility()
        }

        WearAppTheme {
            val localFocusRequester = remember { FocusRequester() }
            val context = LocalContext.current
            val wadbPort by homeModel.wadbPort.observeAsState()
            val tcpUiState by TcpAdbManager.uiState.collectAsState()

            LaunchedEffect(running, ShizukuSettings.isAutoActivateWadbEnabled(), tcpUiState.enabled) {
                if (tcpUiState.enabled) {
                    // When TCP Mode is enabled, avoid repeatedly enabling Wireless Debugging or running mDNS discovery
                    homeModel.stopAutoActivateDiscovery()
                } else if (!running && ShizukuSettings.isAutoActivateWadbEnabled() && !homeModel.userStopped && !ShizukuSettings.isUserStopped()) {
                    if (context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
                        val cr = context.contentResolver
                        Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                        Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                        Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
                    }
                    homeModel.startAutoActivateDiscovery(context)
                } else {
                    homeModel.stopAutoActivateDiscovery()
                }
            }

            LaunchedEffect(running) {
                if (running) {
                    homeModel.userStopped = false
                }
            }

            LaunchedEffect(wadbPort) {
                val port = wadbPort ?: return@LaunchedEffect
                if (port > 0) {
                    activeDialog = null
                    homeModel.stopAutoActivateDiscovery()
                    homeModel.consumeWadbPort()
                    val intent = Intent(context, StarterActivity::class.java).apply {
                        putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                        putExtra(StarterActivity.EXTRA_HOST, "127.0.0.1")
                        putExtra(StarterActivity.EXTRA_PORT, port)
                    }
                    context.startActivity(intent)
                }
            }

            val adbPairViewModel = remember { AdbPairViewModel(context) }
            val adbPairFinished by adbPairViewModel.finished.observeAsState(false)
            val adbPairResult by adbPairViewModel.result.observeAsState()

            LaunchedEffect(activeDialog) {
                if (activeDialog == "adb_pair" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    adbPairViewModel.reset()
                    adbPairViewModel.adbMdns?.start()
                    val intent = AdbPairingService.startIntent(context)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        try {
                            context.startForegroundService(intent)
                        } catch (e: Throwable) {
                            context.startService(intent)
                        }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                } else if (activeDialog != "adb_pair") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        adbPairViewModel.adbMdns?.stop()
                    }
                    context.startService(AdbPairingService.stopIntent(context))
                }

                if (activeDialog == "adb_connect") {
                    homeModel.userStopped = false
                    TcpAdbManager.onManualStartInitiated()

                    if (ShizukuSettings.isTcpModeEnabled()) {
                        val configuredPort = ShizukuSettings.getTcpPort()
                        val reachable = withContext(Dispatchers.IO) {
                            AdbStarterHelper.isPortReachable(AdbStarterHelper.LOCALHOST, configuredPort)
                        }
                        if (reachable) {
                            val intent = Intent(context, StarterActivity::class.java).apply {
                                putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                                putExtra(StarterActivity.EXTRA_HOST, AdbStarterHelper.LOCALHOST)
                                putExtra(StarterActivity.EXTRA_PORT, configuredPort)
                            }
                            context.startActivity(intent)
                            activeDialog = null
                            return@LaunchedEffect
                        }
                    }

                    // Automatically check for system TCP port first regardless of version
                    val adbTcpPort = EnvironmentUtils.getAdbTcpPort()
                    if (adbTcpPort > 0) {
                        val intent = Intent(context, StarterActivity::class.java).apply {
                            putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                            putExtra(StarterActivity.EXTRA_HOST, "127.0.0.1")
                            putExtra(StarterActivity.EXTRA_PORT, adbTcpPort)
                        }
                        context.startActivity(intent)
                        activeDialog = null
                    } else {
                        // If TCP port is not available, ensure discovery is running (force a refresh)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            homeModel.startAutoActivateDiscovery(context, force = true)
                            if (context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
                                val cr = context.contentResolver
                                Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                                Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                                Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
                            }
                        }
                    }
                } else {
                    if (ShizukuSettings.isTcpModeEnabled() || !ShizukuSettings.isAutoActivateWadbEnabled() || homeModel.userStopped || ShizukuSettings.isUserStopped()) {
                        homeModel.stopAutoActivateDiscovery()
                    }
                }
            }

            LaunchedEffect(adbPairFinished) {
                if (adbPairFinished) {
                    activeDialog = null
                }
            }

            LaunchedEffect(adbPairResult) {
                if (adbPairResult != null) {
                    if (adbPairResult is AdbKeyException) {
                        Toast.makeText(context, R.string.adb_error_key_store, Toast.LENGTH_LONG)
                            .apply { setGravity(Gravity.CENTER, 0, 0) }.show()
                    }
                }
            }


            AppScaffold {
                ScreenScaffold(
                    scrollState = scrollState,
                    scrollIndicator = { ScrollIndicator(scrollState) },
                    modifier = Modifier.fillMaxSize()
                ) {
                    @OptIn(ExperimentalWearFoundationApi::class)
                    TransformingLazyColumn(
                        state = scrollState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(localFocusRequester),
                        rotaryScrollableBehavior = if (AppConfig.isMiWatch5Mode) rotarySafeBehavior(scrollState) else defaultRotaryBehavior(scrollState),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 40.dp)
                    ) {
                        item {
                            Text(text = stringResource(R.string.app_name), fontWeight = FontWeight.W900, color = MaterialTheme.colorScheme.primary)
                        }

                        item {
                            ServerStatusCard(status, onActiveDialogChange = { activeDialog = it })
                        }

                        if (adbPermission) {
                            item {
                                ManageAppsCard(status, grantedCount)
                            }
                        }

                        if (running && !adbPermission) {
                            item {
                                AdbPermissionLimitedCard(status)
                            }
                        }

                        if (isPrimaryUser) {
                            item {
                                StartRootCard()
                            }
                            if (itemDfrootVisible) {
                                item {
                                    StartDfrootCard()
                                }
                            }

                            if (itemWirelessAdbVisible) {
                                item {
                                    StartWirelessAdbCard(onActiveDialogChange = { activeDialog = it })
                                }
                            }

                            if (itemAdbVisible) {
                                item {
                                    StartAdbCard(onActiveDialogChange = { activeDialog = it })
                                }
                            }

                        }
                        if (itemTerminalVisible) {
                            item {
                                TerminalCard(status)
                            }
                        }

                        item {
                            val settingsText = stringResource(R.string.action_settings)
                            val aboutText = stringResource(R.string.action_about)

                            DynamicButtonGroup(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                onConfirm = { startActivity(Intent(this@HomeActivity, SettingsActivity::class.java)) },
                                onDismiss = { activeDialog = "about" },
                                confirmText = settingsText,
                                dismissText = aboutText,
                                confirmIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Settings,
                                        contentDescription = settingsText
                                    )
                                },
                                dismissIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Info,
                                        contentDescription = aboutText
                                    )
                                },
                                confirmButtonColors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                dismissButtonColors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }

                    LaunchedEffect(Unit) {
                        localFocusRequester.requestFocus()
                    }
                }
            }

            // 统一对话框 - 移出 ScreenScaffold 以确保动画不受干扰
            ShizukuAlertDialog(
                visible = activeDialog != null,
                onDismissRequest = { activeDialog = null },
                title = when (stickyDialog) {
                    "about" -> stringResource(R.string.action_about)
                    "stop" -> stringResource(R.string.action_stop)
                    "adb_pair" -> stringResource(R.string.dialog_adb_pairing_discovery)
                    "adb_connect" -> stringResource(R.string.dialog_adb_discovery)
                    "adb_command" -> stringResource(R.string.home_adb_button_view_command)
                    "notification_permission" -> stringResource(R.string.notification_settings)
                    else -> ""
                },
                icon = if (stickyDialog == "stop") R.drawable.ic_warning_24 else null,
                iconVector = if (stickyDialog == "notification_permission") Icons.Filled.Notifications else null,
                showIcon = stickyDialog == "stop" || stickyDialog == "notification_permission",
                showButtons = stickyDialog != "adb_connect" || Build.VERSION.SDK_INT < Build.VERSION_CODES.R,
                onConfirm = if (stickyDialog == "stop") {
                    {
                        homeModel.userStopped = true
                        TcpAdbManager.onUserStoppedService()
                        try {
                            Shizuku.exit()
                        } catch (e: Throwable) {
                            LOGGER.e(e, "stopService")
                        }
                        activeDialog = null
                    }
                } else if (stickyDialog == "notification_permission") {
                    {
                        try {
                            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra("android.provider.extra.APP_PACKAGE", packageName)
                            }
                            startActivity(intent)
                        } catch (e: ActivityNotFoundException) {
                            val intent = Intent(Settings.ACTION_SETTINGS)
                            startActivity(intent)
                        }
                        activeDialog = null
                    }
                } else null,
                onDismiss = if (stickyDialog == "stop" || stickyDialog == "notification_permission") {
                    { activeDialog = null }
                } else null,
                content = {
                    when (stickyDialog) {
                        "about" -> AboutDialogTextContent()
                        "stop" -> StopDialogTextContent()
                        "notification_permission" -> {
                            Text(
                                text = stringResource(R.string.adb_pairing_tutorial_content_notification_blocked),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                            )
                        }
                        "adb_pair" -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val steps = listOf(
                                      R.string.adb_pairing_tutorial_content_notification to R.drawable.ic_outline_notifications_active_24,
                                      R.string.dialog_adb_pairing_message to R.drawable.ic_numeric_1_circle_outline_24,
                                      R.string.adb_pairing_tutorial_content_enter_pairing_code to R.drawable.ic_numeric_2_circle_outline_24,
                                      R.string.adb_pairing_tutorial_content_finish to R.drawable.ic_server_ok_24dp
                                  )

                                  for (step in steps) {
                                      val (textRes, iconRes) = step
                                      Card(
                                          onClick = {},
                                          modifier = Modifier
                                              .fillMaxWidth()
                                              .padding(horizontal = 8.dp),
                                          shape = RoundedCornerShape(28.dp),
                                          colors = CardDefaults.cardColors(
                                              containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                          )
                                      ) {
                                          Column(
                                              modifier = Modifier
                                                  .padding(6.dp)
                                                  .fillMaxWidth(),
                                              horizontalAlignment = Alignment.CenterHorizontally
                                          ) {
                                              Icon(
                                                  painter = painterResource(iconRes),
                                                  contentDescription = null,
                                                  modifier = Modifier.size(24.dp),
                                                  tint = MaterialTheme.colorScheme.primary
                                              )
                                              Spacer(modifier = Modifier.height(8.dp))
                                              Text(
                                                  text = stringResource(textRes),
                                                  style = MaterialTheme.typography.bodySmall,
                                                  textAlign = TextAlign.Center
                                              )
                                          }
                                      }
                                  }
                            }
                        }
                        "adb_connect" -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp)
                            ) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    Text(
                                        text = stringResource(R.string.dialog_adb_discovery_message) + "\n\n" + stringResource(R.string.dialog_adb_discovery_message_toggle_wireless_debugging),
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Text(
                                        text = stringResource(R.string.dialog_wireless_adb_not_enabled),
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                Spacer(Modifier.height(8.dp))

                                val port = EnvironmentUtils.getAdbTcpPort()
                                if (port > 0) {
                                    Button(
                                        onClick = {
                                            val intent = Intent(context, StarterActivity::class.java).apply {
                                                putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                                                putExtra(StarterActivity.EXTRA_HOST, "127.0.0.1")
                                                putExtra(StarterActivity.EXTRA_PORT, port)
                                            }
                                            context.startActivity(intent)
                                            activeDialog = null
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                            contentColor = MaterialTheme.colorScheme.primary
                                        )
                                    ) {
                                        Text(text = "$port")
                                    }
                                }
                            }
                        }
                        "adb_command" -> {
                            val adbCommand = Starter.adbCommand
                            val copiedToClipboardText = stringResource(R.string.toast_copied_to_clipboard, adbCommand)
                            val shareTitleText = stringResource(R.string.home_adb_dialog_view_command_button_send)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                            ) {
                                Card(
                                    onClick = {},
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = Color(0xFF1E1E1E),
                                        contentColor = Color(0xFF4AF626)
                                    ),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = adbCommand,
                                            style = MaterialTheme.typography.bodyExtraSmall,
                                            textAlign = TextAlign.Start,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 8.dp)
                                        )
                                    }
                                }

                                val copyText = stringResource(R.string.home_adb_dialog_view_command_copy_button)
                                val sendText = stringResource(R.string.home_adb_dialog_view_command_button_send)

                                DynamicButtonGroup(
                                    onConfirm = {
                                        if (ClipboardUtils.put(context, adbCommand)) {
                                            Toast.makeText(
                                                context,
                                                copiedToClipboardText,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        activeDialog = null
                                    },
                                    onDismiss = {
                                        var intent = Intent(Intent.ACTION_SEND)
                                        intent.type = "text/plain"
                                        intent.putExtra(Intent.EXTRA_TEXT, adbCommand)
                                        intent = Intent.createChooser(
                                            intent,
                                            shareTitleText
                                        )
                                        context.startActivity(intent)
                                        activeDialog = null
                                    },
                                    confirmText = copyText,
                                    dismissText = sendText,
                                    confirmIcon = {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_content_copy_24dp),
                                            contentDescription = copyText,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    },
                                    dismissIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Share,
                                            contentDescription = sendText,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    },
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    when (stickyDialog) {
                        "stop" -> {
                            AlertDialogDefaults.ConfirmButton(
                                onClick = {
                                    homeModel.userStopped = true
                                    TcpAdbManager.onUserStoppedService()
                                    try {
                                        rikka.shizuku.Shizuku.exit()
                                    } catch (e: Throwable) {
                                    }
                                    activeDialog = null
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = stringResource(android.R.string.ok)
                                )
                            }
                        }
                        "adb_connect" -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                AlertDialogDefaults.ConfirmButton(
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        context.startActivity(intent)
                                    }
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_settings_outline_24dp),
                                        contentDescription = stringResource(R.string.development_settings)
                                    )
                                }
                            } else {
                                AlertDialogDefaults.ConfirmButton(
                                    onClick = {
                                        val port = EnvironmentUtils.getAdbTcpPort().let { if (it > 0) it else 5555 }
                                        val intent = Intent(context, StarterActivity::class.java).apply {
                                            putExtra(StarterActivity.EXTRA_IS_ROOT, false)
                                            putExtra(StarterActivity.EXTRA_HOST, "127.0.0.1")
                                            putExtra(StarterActivity.EXTRA_PORT, port)
                                        }
                                        context.startActivity(intent)
                                        activeDialog = null
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = stringResource(android.R.string.ok)
                                    )
                                }
                            }
                        }
                        "adb_pair" -> {
                            AlertDialogDefaults.ConfirmButton(
                                onClick = {
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                                    } catch (e: ActivityNotFoundException) {
                                    }
                                }
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_settings_outline_24dp),
                                    contentDescription = stringResource(R.string.development_settings)
                                )
                            }
                        }
                        "about" -> {
                            AlertDialogDefaults.ConfirmButton(
                                onClick = { activeDialog = null }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = stringResource(android.R.string.ok)
                                )
                            }
                        }
                        "notification_permission" -> {
                            AlertDialogDefaults.ConfirmButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= 33) {
                                        requestPermissions(arrayOf(POST_NOTIFICATIONS), 0)
                                    }
                                    activeDialog = null
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = stringResource(android.R.string.ok)
                                )
                            }
                        }
                    }
                },
                dismissButton = {
                    if (stickyDialog == "stop" || stickyDialog == "adb_pair" || stickyDialog == "adb_command" || stickyDialog == "notification_permission" || stickyDialog == "adb_connect") {
                        AlertDialogDefaults.DismissButton(onClick = { activeDialog = null }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(android.R.string.cancel)
                            )
                        }
                    }
                }
            )
        }
    }

    @Composable
    private fun HomeCard(
        title: String,
        summary: String = "",
        iconRes: Int? = null,
        onClick: (() -> Unit)? = null,
        content: @Composable (ColumnScope.() -> Unit)? = null
    ) {
        Card(
            onClick = { onClick?.invoke() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp, horizontal = 8.dp),
            shape = RoundedCornerShape(28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (iconRes != null) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Text(
                    text = title.toHtml().toAnnotatedString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                if (summary.isNotEmpty()) {
                    Text(
                        text = summary.toHtml().toAnnotatedString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                }
                content?.invoke(this)
            }
        }
    }


    @Composable
    private fun ServerStatusCard(status: ServiceStatus, onActiveDialogChange: (String?) -> Unit) {
        val ok = status.isRunning
        val isRoot = status.uid == 0
        val apiVersion = status.apiVersion
        val patchVersion = status.patchVersion
        val context = this@HomeActivity
        val user = if (isRoot) "root" else "adb"
        val title = if (ok) {
            context.getString(R.string.home_status_service_is_running, context.getString(R.string.app_name))
        } else {
            context.getString(R.string.home_status_service_not_running, context.getString(R.string.app_name))
        }
        val summary = if (ok) {
            if (apiVersion != Shizuku.getLatestServiceVersion() || status.patchVersion != ShizukuApiConstants.SERVER_PATCH_VERSION) {
                context.getString(
                    R.string.home_status_service_version_update, user,
                    "${apiVersion}.${patchVersion}",
                    "${Shizuku.getLatestServiceVersion()}.${ShizukuApiConstants.SERVER_PATCH_VERSION}"
                )
            } else {
                context.getString(R.string.home_status_service_version, user, "${apiVersion}.${patchVersion}")
            }
        } else {
            ""
        }

        HomeCard(
            title = title,
            summary = summary,
            iconRes = if (ok) R.drawable.ic_server_ok_24dp else R.drawable.ic_server_error_24dp,
            onClick = if (ok) {
                { onActiveDialogChange("stop") }
            } else null
        )
    }

    @Composable
    private fun ManageAppsCard(status: ServiceStatus, grantedCount: Int) {
        val context = this@HomeActivity
        val title: String
        val summary: String
        val enabled: Boolean

        if (!status.isRunning) {
            enabled = false
            title = context.getString(R.string.home_app_management_title)
            summary = context.getString(
                R.string.home_status_service_not_running,
                context.getString(R.string.app_name)
            )
        } else {
            enabled = true
            title = context.resources.getQuantityString(
                R.plurals.home_app_management_authorized_apps_count,
                grantedCount,
                grantedCount
            )
            summary = stringResource(R.string.home_manage_authorized_apps)
        }

        HomeCard(
            title = title,
            summary = summary,
            iconRes = R.drawable.ic_settings_outline_24dp,
            onClick = if (enabled) {
                { startActivity(Intent(context, ApplicationManagementActivity::class.java)) }
            } else null
        )
    }

    @Composable
    private fun TerminalCard(status: ServiceStatus) {
        val context = this@HomeActivity
        val summary = if (!status.isRunning) {
            context.getString(R.string.home_status_service_not_running, context.getString(R.string.app_name))
        } else {
            context.getString(R.string.home_terminal_description)
        }

        HomeCard(
            title = context.getString(R.string.home_terminal_title),
            summary = summary,
            iconRes = R.drawable.ic_terminal_24,
            onClick = if (status.isRunning) {
                { startActivity(Intent(context, ShellTutorialActivity::class.java)) }
            } else null
        )
    }

    @Composable
    private fun AdbPermissionLimitedCard(status: ServiceStatus) {
        val context = this@HomeActivity
        HomeCard(
            title = context.getString(R.string.home_adb_is_limited_title),
            summary = context.getString(R.string.home_adb_is_limited_description),
            iconRes = R.drawable.ic_warning_24
        )
    }

    @Composable
    private fun StartRootCard() {
        val context = this@HomeActivity
        HomeCard(
            title = context.getString(R.string.home_root_title),
            iconRes = R.drawable.ic_root_24dp,
            onClick = {
                homeModel.userStopped = false
                TcpAdbManager.onManualStartInitiated()
                val intent = Intent(context, StarterActivity::class.java).apply {
                    putExtra(StarterActivity.EXTRA_IS_ROOT, true)
                }
                context.startActivity(intent)
            }
        )
    }

    @Composable
    private fun StartDfrootCard() {
        val context = this@HomeActivity
        HomeCard(
            title = context.getString(R.string.home_dfroot_title),
            summary = context.getString(R.string.home_dfroot_description),
            iconRes = R.drawable.ic_root_24dp,
            onClick = {
                homeModel.userStopped = false
                TcpAdbManager.onManualStartInitiated()
                context.startActivity(Intent(context, DfrootStarterActivity::class.java))
            }
        )
    }

    private class AdbPairViewModel(context: Context) : ViewModel() {
        private val _result = MutableLiveData<Throwable?>()
        val result = _result as LiveData<Throwable?>

        private val _finished = MutableLiveData(false)
        val finished = _finished as LiveData<Boolean>

        private val _port = MutableLiveData(-1)
        val port = _port as LiveData<Int>

        val adbMdns: AdbMdns? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AdbMdns(context, AdbMdns.TLS_PAIRING) {
                _port.postValue(it)
            }
        } else {
            null
        }

        fun reset() {
            _port.value = -1
            _finished.value = false
            _result.value = null
        }

        override fun onCleared() {
            super.onCleared()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                adbMdns?.stop()
            }
        }
    }

    @Composable
    private fun StartWirelessAdbCard(onActiveDialogChange: (String?) -> Unit) {
        val context = this@HomeActivity
        HomeCard(
            title = context.getString(R.string.home_wireless_adb_title),
            summary = context.getString(R.string.home_wireless_adb_description),
            iconRes = R.drawable.ic_wadb_24
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            DynamicButtonGroup(
                onConfirm = { onActiveDialogChange("adb_connect")},
                confirmText = "connect",
                onDismiss = {
                    val hasNotificationPermission = if (Build.VERSION.SDK_INT >= 33) {
                        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    } else {
                        true
                    }
                    if (!hasNotificationPermission) {
                        onActiveDialogChange("notification_permission")
                    } else {
                        onActiveDialogChange("adb_pair")
                    }
                },
                dismissText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R){"pair"}else{null},
                confirmIcon = {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "connect"
                    )
                },
                dismissIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_baseline_link_24),
                        contentDescription = stringResource(R.string.adb_pairing)
                    )
                },
                confirmButtonColors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                dismissButtonColors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    }

    @Composable
    private fun StartAdbCard(onActiveDialogChange: (String?) -> Unit) {
        val context = this@HomeActivity
        HomeCard(
            title = context.getString(R.string.home_adb_title),
            summary = context.getString(R.string.home_adb_description),
            iconRes = R.drawable.ic_adb_24dp,
            onClick = {
                onActiveDialogChange("adb_command")
  
            }
        )
    }
}
