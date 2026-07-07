package moe.shizuku.manager.management

import android.content.pm.PackageInfo
import android.os.Bundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.Helps
import moe.shizuku.manager.R
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.authorization.AuthorizationManager
import moe.shizuku.manager.ktx.defaultRotaryBehavior
import moe.shizuku.manager.ktx.rotarySafeBehavior
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.ui.components.ShizukuAlertDialog
import moe.shizuku.manager.ui.theme.WearAppTheme
import moe.shizuku.manager.utils.AppIconCache
import moe.shizuku.manager.utils.ShizukuSystemApis
import moe.shizuku.manager.utils.UserHandleCompat
import rikka.lifecycle.Status
import rikka.shizuku.Shizuku

class ApplicationManagementActivity : AppActivity() {

    private val viewModel by appsViewModel()

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        if (!isFinishing) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!Shizuku.pingBinder()) {
            finish()
            return
        }

        setContentView(ComposeView(this).apply {
            setContent {
                AppManagementWatchContent()
            }
        })

        Shizuku.addBinderDeadListener(binderDeadListener)
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    private fun AppManagementWatchContent() {
        val packagesState by viewModel.packages.observeAsState()
        val scrollState = rememberTransformingLazyColumnState()
        val coroutineScope = rememberCoroutineScope()
        val context = this@ApplicationManagementActivity
        var adbLimitedDialogData by remember { mutableStateOf<Pair<String, String>?>(null) }

        LaunchedEffect(Unit) {
            if (viewModel.packages.value == null) {
                viewModel.load()
            }
        }

        WearAppTheme {
            val localFocusRequester = remember { FocusRequester() }
            AppScaffold {
                ScreenScaffold(
                    scrollState = scrollState,
                    scrollIndicator = { ScrollIndicator(scrollState) },
                    modifier = Modifier.fillMaxSize()
                ) {
                    TransformingLazyColumn(
                        state = scrollState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(localFocusRequester),
                        rotaryScrollableBehavior = if (AppConfig.isMiWatch5Mode) rotarySafeBehavior(scrollState) else defaultRotaryBehavior(scrollState),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 48.dp)
                    ) {
                        val packages = packagesState?.data ?: emptyList()
                        if (packages.isEmpty() && packagesState?.status == Status.SUCCESS) {
                            item {
                                Text(
                                    text = stringResource(R.string.home_app_management_empty),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        } else {
                            items(packages) { pkg ->
                                AppItem(pkg) { title, message ->
                                    adbLimitedDialogData = title to message
                                }
                            }
                        }
                    }
                    LaunchedEffect(Unit) {
                        localFocusRequester.requestFocus()
                    }
                }
            }

            adbLimitedDialogData?.let { (title, message) ->
                var visible by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { visible = true }

                ShizukuAlertDialog(
                    visible = visible,
                    onDismissRequest = {
                        visible = false
                        adbLimitedDialogData = null
                    },
                    title = title,
                    onConfirm = {
                        visible = false
                        adbLimitedDialogData = null
                    },
                    content = {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)
                        )
                    }
                )
            }
        }
    }

    @Composable
    private fun AppItem(
        pkg: PackageInfo,
        onAdbLimited: (String, String) -> Unit
    ) {
        val context = this@ApplicationManagementActivity
        val ai = pkg.applicationInfo!!
        val packageName = pkg.packageName
        val uid = ai.uid
        val userId = UserHandleCompat.getUserId(uid)

        var granted by remember { mutableStateOf(AuthorizationManager.granted(packageName, uid)) }

        val icon = remember {
            AppIconCache.getOrLoadBitmap(
                context,
                ai,
                userId,
                context.resources.getDimensionPixelOffset(R.dimen.default_app_icon_size)
            )
        }

        val label = remember {
            if (userId != UserHandleCompat.myUserId()) {
                val userInfo = ShizukuSystemApis.getUserInfo(userId)
                "${ai.loadLabel(context.packageManager)} - ${userInfo.name} ($userId)"
            } else {
                ai.loadLabel(context.packageManager).toString()
            }
        }

        SwitchButton (
            checked = granted,
            onCheckedChange = { checked ->
                try {
                    if (checked) {
                        AuthorizationManager.grant(packageName, uid)
                    } else {
                        AuthorizationManager.revoke(packageName, uid)
                    }
                    granted = checked
                    viewModel.load(true)
                } catch (e: SecurityException) {
                    val shizukuUid = try {
                        Shizuku.getUid()
                    } catch (ex: Throwable) {
                        -1
                    }
                    if (shizukuUid != 0) {
                        onAdbLimited(
                            context.getString(R.string.app_management_dialog_adb_is_limited_title),
                            context.getString(R.string.app_management_dialog_adb_is_limited_message, Helps.ADB.get()).toHtml().toString()
                        )
                    }
                }
            },
            label = {
                Text(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            secondaryLabel = {
                Text(
                    text = packageName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            icon = {
                icon?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(ChipDefaults.IconSize)
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
        )
    }

    override fun onDestroy() {
        super.onDestroy()

        Shizuku.removeBinderDeadListener(binderDeadListener)
    }

    override fun onResume() {
        super.onResume()
    }
}
