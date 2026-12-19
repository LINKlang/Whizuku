package moe.shizuku.manager.starter

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.AppConstants.EXTRA
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.AdbAuthorizationRequiredException
import moe.shizuku.manager.adb.AdbClient
import moe.shizuku.manager.adb.AdbKey
import moe.shizuku.manager.adb.AdbKeyException
import moe.shizuku.manager.adb.AdbPairingRequiredException
import moe.shizuku.manager.adb.AdbStarterHelper
import moe.shizuku.manager.adb.PreferenceAdbKeyStore
import moe.shizuku.manager.adb.TcpAdbManager
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.ktx.defaultRotaryBehavior
import moe.shizuku.manager.ktx.rotarySafeBehavior
import moe.shizuku.manager.ui.components.ShizukuAlertDialog
import moe.shizuku.manager.ui.theme.WearAppTheme
import rikka.core.content.asActivity
import rikka.lifecycle.Resource
import rikka.lifecycle.Status
import rikka.lifecycle.viewModels
import rikka.shizuku.Shizuku
import java.net.ConnectException
import javax.net.ssl.SSLProtocolException

private class NotRootedException : Exception()

class StarterActivity : AppActivity() {

    private val viewModel by viewModels {
        ViewModel(
            this,
            intent.getBooleanExtra(EXTRA_IS_ROOT, true),
            intent.getStringExtra(EXTRA_HOST),
            intent.getIntExtra(EXTRA_PORT, 0)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(ComposeView(this).apply {
            setContent {
                StarterActivityWatchContent()
            }
        })
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    private fun StarterActivityWatchContent() {
        val outputState by viewModel.output.observeAsState()
        val serviceStarted by viewModel.serviceStarted.observeAsState(false)
        val scrollState = rememberTransformingLazyColumnState()
        val coroutineScope = rememberCoroutineScope()

        val output = outputState?.data?.toString()?.trim() ?: ""
        var errorToDisplay by remember { mutableStateOf<Resource<StringBuilder>?>(null) }

        LaunchedEffect(serviceStarted) {
            if (serviceStarted) {
                viewModel.appendOutput("Service started, this window will be automatically closed in 3 seconds")
                delay(3000)
                if (!isFinishing) finish()
            }
        }

        LaunchedEffect(outputState?.status) {
            if (outputState?.status == Status.ERROR) {
                errorToDisplay = outputState
            }
        }

        WearAppTheme {
            val localFocusRequester = remember { FocusRequester() }
            ScreenScaffold(
                scrollState = scrollState,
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
                    item {
                        Text(
                            text = output,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                LaunchedEffect(Unit) {
                    localFocusRequester.requestFocus()
                }
            }

            errorToDisplay?.let {
                ShowError(it) {
                    errorToDisplay = null
                    finish()
                }
            }
        }
    }

    @Composable
    private fun ShowError(resource: Resource<StringBuilder>, onDismiss: () -> Unit) {
        val error = resource.error ?: return
        val message = when (error) {
            is AdbKeyException -> getString(R.string.adb_error_key_store)
            is NotRootedException -> getString(R.string.start_with_root_failed)
            is ConnectException -> getString(R.string.cannot_connect_port)
            is SSLProtocolException, is AdbPairingRequiredException -> getString(R.string.adb_pair_required)
            is AdbAuthorizationRequiredException -> getString(R.string.tcp_mode_status_auth_required)
            else -> error.message ?: error.toString()
        }

        var visible by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            visible = true
        }

        ShizukuAlertDialog(
            visible = visible,
            onDismissRequest = {
                visible = false
                onDismiss()
            },
            title = stringResource(R.string.app_name),
            onConfirm = {
                visible = false
                onDismiss()
            },
            content = {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
        )
    }

    companion object {

        const val EXTRA_IS_ROOT = "$EXTRA.IS_ROOT"
        const val EXTRA_HOST = "$EXTRA.HOST"
        const val EXTRA_PORT = "$EXTRA.PORT"
    }
}

    private class ViewModel(
        private val context: Context,
        private val root: Boolean,
        private val host: String?,
        private val port: Int
    ) : androidx.lifecycle.ViewModel() {

        private val sb = StringBuilder()
        private val _output = MutableLiveData<Resource<StringBuilder>>()
        val output = _output as LiveData<Resource<StringBuilder>>

        private val _serviceStarted = MutableLiveData(false)
        val serviceStarted = _serviceStarted as LiveData<Boolean>

        private var retryCount = 0

        init {
            start()
        }

        fun start() {
            sb.setLength(0)
            postResult()

            try {
                if (root) {
                    startRoot()
                } else {
                    startAdb(host!!, port)
                }
            } catch (e: Throwable) {
                postResult(e)
            }
        }

        fun appendOutput(line: String) {
            sb.appendLine(line)
            postResult()
        }

        private fun postResult(throwable: Throwable? = null) {
            val result = if (throwable == null)
                Resource.success(StringBuilder(sb))
            else
                Resource.error(throwable, StringBuilder(sb))
            _output.postValue(result)
        }

        private fun startRoot() {
            sb.append("Starting with root...").append('\n').append('\n')
            postResult()

            viewModelScope.launch(Dispatchers.IO) {
                if (!Shell.getShell().isRoot) {
                    Shell.getCachedShell()?.close()
                    sb.append('\n').append("Can't open root shell, try again...").append('\n')

                    postResult()
                    if (!Shell.getShell().isRoot) {
                        sb.append('\n').append("Still not :(").append('\n')
                        postResult(NotRootedException())
                        return@launch
                    }
                }

                Shell.cmd(Starter.internalCommand).to(object : CallbackList<String?>() {
                    override fun onAddElement(s: String?) {
                        sb.append(s).append('\n')
                        postResult()
                    }
                }).submit {
                    if (it.code == 0) {
                        waitForService()
                    } else {
                        sb.append('\n').append("Send this to developer may help solve the problem.")
                        postResult()
                    }
                }
            }
        }

        private fun startAdb(host: String, port: Int) {
            sb.append("Starting with wireless adb in port $port...").append('\n').append('\n')
            postResult()

            viewModelScope.launch(Dispatchers.IO) {
                val key = try {
                    AdbKey(PreferenceAdbKeyStore(ShizukuSettings.getPreferences()), "shizuku")
                } catch (e: Throwable) {
                    e.printStackTrace()
                    sb.append('\n').append(Log.getStackTraceString(e))

                    postResult(AdbKeyException(e))
                    return@launch
                }

                val client = AdbClient(
                    host = host,
                    port = port,
                    key = key,
                    onAuthorizationRequired = {
                        sb.appendLine("Waiting for ADB authorization on device...")
                        postResult()
                    }
                )

                val result = runCatching {
                    AdbStarterHelper.withCancellableClient(client) { adb ->
                        adb.connect()
                        adb.shellCommand(Starter.internalCommand) {
                            sb.append(String(it))
                            postResult()
                        }
                    }
                }

                result.onSuccess {
                    waitForService()
                }.onFailure {
                    if (it is CancellationException) throw it
                    it.printStackTrace()
                    sb.append('\n').append(Log.getStackTraceString(it))
                    postResult(it)
                }
            }
        }

        private fun waitForService() {
            viewModelScope.launch(Dispatchers.IO) {
                sb.appendLine().appendLine("Waiting for service (attempt ${retryCount + 1})...")
                postResult()

                var found = false
                for (i in 1..20) { // 10 seconds, check every 500ms
                    delay(500)
                    if (!Shizuku.pingBinder()) continue
                    if (root && runCatching { Shizuku.getUid() }.getOrDefault(-1) != 0) continue
                    found = true
                    break
                }

                if (found) {
                    TcpAdbManager.onBinderReceived()
                    _serviceStarted.postValue(true)
                    postResult()
                } else {
                    if (retryCount < 2) { // 3 attempts total (0, 1, 2)
                        retryCount++
                        sb.appendLine().appendLine("Service not detected, retrying ($retryCount/2)...")
                        postResult()
                        delay(1000)
                        start()
                    } else {
                        sb.appendLine().appendLine("Failed to start service after 3 attempts.")
                        postResult()
                    }
                }
            }
        }
    }
