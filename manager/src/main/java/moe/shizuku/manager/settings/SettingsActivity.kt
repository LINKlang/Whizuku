package moe.shizuku.manager.settings

import android.content.ComponentName
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TitleCard
import kotlinx.coroutines.launch
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.app.ThemeHelper
import moe.shizuku.manager.ktx.defaultRotaryBehavior
import moe.shizuku.manager.ktx.isComponentEnabled
import moe.shizuku.manager.ktx.rotarySafeBehavior
import moe.shizuku.manager.ktx.setComponentEnabled
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.adb.DisableFailureReason
import moe.shizuku.manager.adb.DisableTcpResult
import moe.shizuku.manager.adb.TcpAdbManager
import moe.shizuku.manager.adb.TcpAdbStatus
import moe.shizuku.manager.adb.TcpAdbUiState
import moe.shizuku.manager.receiver.BootCompleteReceiver
import moe.shizuku.manager.ui.components.ShizukuAlertDialog
import moe.shizuku.manager.ui.theme.WearAppTheme
import moe.shizuku.manager.utils.CustomTabsHelper
import rikka.material.app.LocaleDelegate
import rikka.shizuku.manager.ShizukuLocales
import java.util.Locale

class SettingsActivity : AppActivity() {

    enum class SettingsScreen {
        Main, Language
    }

    override fun onApplyUserThemeResource(theme: Resources.Theme, isDecorView: Boolean) {
        super.onApplyUserThemeResource(theme, isDecorView)
        theme.applyStyle(R.style.ThemeOverlay_Rikka_Material3_Preference, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            SettingsActivityWatchContent()
        }
    }

    override fun onResume() {
        super.onResume()
        TcpAdbManager.refreshStatus()
    }

    @Composable
    private fun SettingsActivityWatchContent() {
        val context = LocalContext.current
        val coroutineScope = rememberCoroutineScope()
        var currentScreen by remember { mutableStateOf(SettingsScreen.Main) }

        // Settings states
        val componentName = remember { ComponentName(context.packageName, BootCompleteReceiver::class.java.name) }
        var startOnBoot by remember { mutableStateOf(context.packageManager.isComponentEnabled(componentName)) }
        var blackNightTheme by remember { mutableStateOf(ThemeHelper.isBlackNightTheme(context)) }
        var useSystemColor by remember { mutableStateOf(ThemeHelper.isUsingSystemColor()) }

        var itemDfroot by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_DFROOT)) }
        var itemWirelessAdb by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_WIRELESS_ADB)) }
        var autoActivateWadb by remember { mutableStateOf(ShizukuSettings.isAutoActivateWadbEnabled()) }
        var itemAdb by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_ADB)) }
        var itemTerminal by remember { mutableStateOf(ShizukuSettings.isItemVisible(ShizukuSettings.ITEM_TERMINAL)) }

        val tcpUiState by TcpAdbManager.uiState.collectAsState()
        var showTcpSecurityDialog by remember { mutableStateOf(false) }
        var disableFailureReason by remember { mutableStateOf<DisableFailureReason?>(null) }

        WearAppTheme {
            AppScaffold {
                Crossfade(targetState = currentScreen, label = "settings_fade") { screen ->
                    when (screen) {
                        SettingsScreen.Main -> {
                            SettingsMainScreen(
                                startOnBoot = startOnBoot,
                                onStartOnBootChange = {
                                    context.packageManager.setComponentEnabled(componentName, it)
                                    startOnBoot = context.packageManager.isComponentEnabled(componentName)
                                },
                                blackNightTheme = blackNightTheme,
                                onBlackNightThemeChange = {
                                    ShizukuSettings.setBlackNightThemeState(it)
                                    blackNightTheme = it
                                },
                                useSystemColor = useSystemColor,
                                onUseSystemColorChange = {
                                    ShizukuSettings.setUsingSystemColorState(it)
                                    useSystemColor = it
                                },
                                itemDfroot = itemDfroot,
                                onItemDfrootChange = {
                                    ShizukuSettings.setItemVisible(ShizukuSettings.ITEM_DFROOT, it)
                                    itemDfroot = it
                                },
                                itemWirelessAdb = itemWirelessAdb,
                                onItemWirelessAdbChange = {
                                    ShizukuSettings.setItemVisible(ShizukuSettings.ITEM_WIRELESS_ADB, it)
                                    itemWirelessAdb = it
                                },
                                autoActivateWadb = autoActivateWadb,
                                onAutoActivateWadbChange = {
                                    ShizukuSettings.setAutoActivateWadbEnabled(it)
                                    autoActivateWadb = it
                                },
                                tcpUiState = tcpUiState,
                                onTcpModeChange = { enabled ->
                                    if (enabled) {
                                        if (!ShizukuSettings.isTcpSecurityNoticeAccepted()) {
                                            showTcpSecurityDialog = true
                                        } else {
                                            coroutineScope.launch {
                                                TcpAdbManager.enableTcpMode(context)
                                            }
                                        }
                                    } else {
                                        coroutineScope.launch {
                                            val result = TcpAdbManager.disableTcpMode(context)
                                            if (result is DisableTcpResult.Failed) {
                                                disableFailureReason = result.reason
                                            }
                                        }
                                    }
                                },
                                onRetryTcpMode = {
                                    coroutineScope.launch {
                                        TcpAdbManager.enableTcpMode(context)
                                    }
                                },
                                itemAdb = itemAdb,
                                onItemAdbChange = {
                                    ShizukuSettings.setItemVisible(ShizukuSettings.ITEM_ADB, it)
                                    itemAdb = it
                                },
                                itemTerminal = itemTerminal,
                                onItemTerminalChange = {
                                    ShizukuSettings.setItemVisible(ShizukuSettings.ITEM_TERMINAL, it)
                                    itemTerminal = it
                                },
                                onNavigateToLanguage = { currentScreen = SettingsScreen.Language }
                            )
                        }
                        SettingsScreen.Language -> {
                            BackHandler { currentScreen = SettingsScreen.Main }
                            LanguageSelectionScreen(
                                onSelected = { currentScreen = SettingsScreen.Main }
                            )
                        }
                    }
                }
            }

            ShizukuAlertDialog(
                visible = showTcpSecurityDialog,
                onDismissRequest = { showTcpSecurityDialog = false },
                title = stringResource(R.string.tcp_mode_security_title),
                icon = R.drawable.ic_warning_24,
                showIcon = true,
                onConfirm = {
                    ShizukuSettings.setTcpSecurityNoticeAccepted(true)
                    showTcpSecurityDialog = false
                    coroutineScope.launch {
                        TcpAdbManager.enableTcpMode(context)
                    }
                },
                onDismiss = { showTcpSecurityDialog = false },
                content = {
                    Text(
                        text = stringResource(R.string.tcp_mode_security_message),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            )

            ShizukuAlertDialog(
                visible = disableFailureReason != null,
                onDismissRequest = { disableFailureReason = null },
                title = stringResource(R.string.tcp_mode_disable_failed_title),
                icon = R.drawable.ic_warning_24,
                showIcon = true,
                onConfirm = { disableFailureReason = null },
                content = {
                    val failureMessageRes = when (disableFailureReason) {
                        DisableFailureReason.AUTHORIZATION_REQUIRED -> R.string.tcp_mode_disable_failed_auth
                        DisableFailureReason.USB_REQUEST_FAILED -> R.string.tcp_mode_disable_failed_request
                        DisableFailureReason.PORT_STILL_OPEN, null -> R.string.tcp_mode_disable_failed_still_open
                    }
                    Text(
                        text = stringResource(failureMessageRes),
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            )
        }
    }

    @Composable
    private fun tcpModeStatusLabel(status: TcpAdbStatus): String {
        val resId = when (status) {
            TcpAdbStatus.DISABLED -> R.string.tcp_mode_status_disabled
            TcpAdbStatus.WAITING_FOR_PAIRING -> R.string.tcp_mode_status_waiting_pairing
            TcpAdbStatus.SWITCHING_TO_TCP -> R.string.tcp_mode_status_switching
            TcpAdbStatus.CONNECTING_LOCAL_ADB -> R.string.tcp_mode_status_connecting
            TcpAdbStatus.ENABLED -> R.string.tcp_mode_status_enabled
            TcpAdbStatus.ADB_UNAVAILABLE -> R.string.tcp_mode_status_unavailable
            TcpAdbStatus.AUTHORIZATION_REQUIRED -> R.string.tcp_mode_status_auth_required
            TcpAdbStatus.DISABLING -> R.string.tcp_mode_status_disabling
        }
        return stringResource(resId)
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    private fun SettingsMainScreen(
        startOnBoot: Boolean,
        onStartOnBootChange: (Boolean) -> Unit,
        blackNightTheme: Boolean,
        onBlackNightThemeChange: (Boolean) -> Unit,
        useSystemColor: Boolean,
        onUseSystemColorChange: (Boolean) -> Unit,
        itemDfroot: Boolean,
        onItemDfrootChange: (Boolean) -> Unit,
        itemWirelessAdb: Boolean,
        onItemWirelessAdbChange: (Boolean) -> Unit,
        autoActivateWadb: Boolean,
        onAutoActivateWadbChange: (Boolean) -> Unit,
        tcpUiState: TcpAdbUiState,
        onTcpModeChange: (Boolean) -> Unit,
        onRetryTcpMode: () -> Unit,
        itemAdb: Boolean,
        onItemAdbChange: (Boolean) -> Unit,
        itemTerminal: Boolean,
        onItemTerminalChange: (Boolean) -> Unit,
        onNavigateToLanguage: () -> Unit
    ) {
        val scrollState = rememberTransformingLazyColumnState()
        val coroutineScope = rememberCoroutineScope()
        val focusRequester = remember { FocusRequester() }
        val context = LocalContext.current

        ScreenScaffold(
            scrollState = scrollState,
            scrollIndicator = { ScrollIndicator(scrollState) },
            modifier = Modifier.fillMaxSize()
        ) {
            TransformingLazyColumn(
                state = scrollState,
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(focusRequester),
                rotaryScrollableBehavior = if (AppConfig.isMiWatch5Mode) rotarySafeBehavior(scrollState) else defaultRotaryBehavior(scrollState),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 48.dp)
            ) {
                // Startup
                item {
                    ListHeader {
                        Text(stringResource(R.string.settings_startup))
                    }
                }
                item {
                    SwitchButton(
                        checked = startOnBoot,
                        onCheckedChange = onStartOnBootChange,
                        label = { Text(stringResource(R.string.settings_start_on_boot)) },
                        secondaryLabel = { Text(stringResource(R.string.settings_start_on_boot_summary)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    SwitchButton(
                        checked = autoActivateWadb,
                        onCheckedChange = onAutoActivateWadbChange,
                        label = { Text(stringResource(R.string.settings_auto_activate_wadb)) },
                        secondaryLabel = { Text(stringResource(R.string.settings_auto_activate_wadb_summary)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    SwitchButton(
                        checked = tcpUiState.enabled,
                        onCheckedChange = onTcpModeChange,
                        enabled = !tcpUiState.isBusy,
                        label = { Text(stringResource(R.string.settings_tcp_mode)) },
                        secondaryLabel = { Text(tcpModeStatusLabel(tcpUiState.status)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (tcpUiState.enabled && !tcpUiState.isBusy &&
                    (tcpUiState.status != TcpAdbStatus.ENABLED || !tcpUiState.serviceRunning)
                ) {
                    item {
                        val actionTitleRes = if (tcpUiState.status == TcpAdbStatus.ENABLED) {
                            R.string.tcp_mode_action_start_local
                        } else {
                            R.string.tcp_mode_action_retry
                        }
                        val hintRes = when (tcpUiState.status) {
                            TcpAdbStatus.WAITING_FOR_PAIRING -> R.string.tcp_mode_hint_pairing
                            TcpAdbStatus.AUTHORIZATION_REQUIRED -> R.string.tcp_mode_hint_auth
                            TcpAdbStatus.ENABLED -> R.string.tcp_mode_hint_start_local
                            else -> R.string.tcp_mode_hint_unavailable
                        }
                        TitleCard(
                            onClick = onRetryTcpMode,
                            title = { Text(stringResource(actionTitleRes)) },
                            subtitle = { Text(stringResource(hintRes)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Home Items
                item {
                    ListHeader {
                        Text(stringResource(R.string.settings_home_items))
                    }
                }
                item {
                    SwitchButton(
                        checked = itemDfroot,
                        onCheckedChange = onItemDfrootChange,
                        label = { Text(stringResource(R.string.settings_item_dfroot)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    SwitchButton(
                        checked = itemWirelessAdb,
                        onCheckedChange = onItemWirelessAdbChange,
                        label = { Text(stringResource(R.string.settings_item_wireless_adb)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    SwitchButton(
                        checked = itemAdb,
                        onCheckedChange = onItemAdbChange,
                        label = { Text(stringResource(R.string.settings_item_adb)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    SwitchButton(
                        checked = itemTerminal,
                        onCheckedChange = onItemTerminalChange,
                        label = { Text(stringResource(R.string.settings_item_terminal)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Language
                item {
                    ListHeader {
                        Text(stringResource(R.string.settings_language))
                    }
                }
                item {
                    val currentTag = ShizukuSettings.getPreferences().getString(ShizukuSettings.LANGUAGE, "SYSTEM")
                    val currentLocale = ShizukuSettings.getLocale()
                    
                    val subtitle = if (currentTag == "SYSTEM") {
                        stringResource(R.string.follow_system)
                    } else {
                        if (currentLocale.script.isNotEmpty())
                            currentLocale.getDisplayScript(currentLocale)
                        else
                            currentLocale.getDisplayName(currentLocale)
                    }

                    TitleCard(
                        onClick = onNavigateToLanguage,
                        title = { Text(stringResource(R.string.settings_language)) },
                        subtitle = { Text(subtitle) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    val contributors = stringResource(R.string.translation_contributors).toHtml().toString()
                    if (contributors.isNotBlank()) {
                        TitleCard(
                            onClick = {},
                            title = { Text(stringResource(R.string.settings_translation_contributors)) },
                            subtitle = { Text(contributors) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                item {
                    TitleCard(
                        onClick = {
                            CustomTabsHelper.launchUrlOrCopy(context, context.getString(R.string.translation_url))
                        },
                        title = { Text(stringResource(R.string.settings_translation)) },
                        subtitle = { Text(stringResource(R.string.settings_translation_summary, stringResource(R.string.app_name))) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // User Interface
                item {
                    ListHeader {
                        Text(stringResource(R.string.settings_user_interface))
                    }
                }
                item {
                    SwitchButton(
                        checked = blackNightTheme,
                        onCheckedChange = onBlackNightThemeChange,
                        label = { Text(stringResource(R.string.settings_black_night_theme)) },
                        secondaryLabel = { Text(stringResource(R.string.settings_black_night_theme_summary)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    item {
                        SwitchButton(
                            checked = useSystemColor,
                            onCheckedChange = onUseSystemColorChange,
                            label = { Text(stringResource(R.string.settings_use_system_color)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }
        }
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    private fun LanguageSelectionScreen(onSelected: () -> Unit) {
        val scrollState = rememberTransformingLazyColumnState()
        val coroutineScope = rememberCoroutineScope()
        val focusRequester = remember { FocusRequester() }
        val currentLocale = ShizukuSettings.getLocale()
        val currentTag = ShizukuSettings.getPreferences().getString(ShizukuSettings.LANGUAGE, "SYSTEM")
        val localeTags = ShizukuLocales.LOCALES
        val displayLocaleTags = ShizukuLocales.DISPLAY_LOCALES

        ScreenScaffold(
            scrollState = scrollState,
            scrollIndicator = { ScrollIndicator(scrollState) },
            modifier = Modifier.fillMaxSize()
        ) {
            TransformingLazyColumn(
                state = scrollState,
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(focusRequester),
                rotaryScrollableBehavior = if (AppConfig.isMiWatch5Mode) rotarySafeBehavior(scrollState) else defaultRotaryBehavior(scrollState),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 48.dp)
            ) {
                item {
                    ListHeader {
                        Text(
                            text = stringResource(R.string.settings_language),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                items(displayLocaleTags.size) { index ->
                    val tag = localeTags[index]
                    val displayTag = displayLocaleTags[index]
                    val isSelected = tag == currentTag

                    val label: String
                    val secondaryLabel: String?

                    if (index == 0) {
                        label = stringResource(R.string.follow_system)
                        secondaryLabel = null
                    } else {
                        val locale = Locale.forLanguageTag(displayTag)
                        val localeName = if (locale.script.isNotEmpty())
                            locale.getDisplayScript(locale)
                        else
                            locale.getDisplayName(locale)

                        val localizedLocaleName = if (locale.script.isNotEmpty())
                            locale.getDisplayScript(currentLocale)
                        else
                            locale.getDisplayName(currentLocale)

                        if (isSelected) {
                            label = localizedLocaleName
                            secondaryLabel = null
                        } else {
                            label = localeName
                            secondaryLabel = localizedLocaleName
                        }
                    }

                    Button(
                        onClick = {
                            ShizukuSettings.getPreferences().edit().putString(ShizukuSettings.LANGUAGE, tag).apply()
                            val locale: Locale = if ("SYSTEM" == tag) {
                                LocaleDelegate.systemLocale
                            } else {
                                Locale.forLanguageTag(tag)
                            }
                            LocaleDelegate.defaultLocale = locale
                            onSelected()
                            recreate()
                        },
                        colors = if (isSelected) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                            secondaryLabel?.let {
                                Text(
                                    text = it,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
            }
        }
    }
}
