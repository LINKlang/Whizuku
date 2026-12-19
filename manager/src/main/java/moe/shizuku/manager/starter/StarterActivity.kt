package moe.shizuku.manager.starter

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.annotation.StringRes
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
import rikka.lifecycle.Resource
import rikka.lifecycle.Status
import rikka.lifecycle.viewModels
import rikka.shizuku.Shizuku
import java.net.ConnectException
import javax.net.ssl.SSLProtocolException

private const val MAX_START_ATTEMPTS = 3

private class LocalizedStarterException(
    @StringRes val resId: Int,
    vararg val args: Any
) : Exception()

private sealed class StarterChunk {
    data class Raw(val text: String) : StarterChunk()
    data class Line(
        @StringRes val resId: Int,
        val args: List<Any> = emptyList(),
        val leadingBlankLine: Boolean = false
    ) : StarterChunk()
}

private fun List<StarterChunk>.render(context: Context): String = buildString {
    for (chunk in this@render) {
        when (chunk) {
            is StarterChunk.Raw -> append(chunk.text)
            is StarterChunk.Line -> {
                if (chunk.leadingBlankLine) append('\n')
                if (chunk.args.isEmpty()) {
                    append(context.getString(chunk.resId))
                } else {
                    append(context.getString(chunk.resId, *chunk.args.toTypedArray()))
                }
                append('\n')
            }
        }
    }
}.trim()

class StarterActivity : AppActivity() {

    private val viewModel by viewModels {
        ViewModel(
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
        val context = LocalContext.current
        val outputState by viewModel.output.observeAsState()
        val serviceStarted by viewModel.serviceStarted.observeAsState(false)
        val scrollState = rememberTransformingLazyColumnState()

        val outputChunks = outputState?.data
        val output = remember(outputChunks, context) {
            outputChunks?.render(context) ?: ""
        }
        var errorToDisplay by remember { mutableStateOf<Resource<List<StarterChunk>>?>(null) }

        LaunchedEffect(serviceStarted) {
            if (serviceStarted) {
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
    private fun ShowError(resource: Resource<List<StarterChunk>>, onDismiss: () -> Unit) {
        val error = resource.error ?: return
        val message = when (error) {
            is LocalizedStarterException -> if (error.args.isEmpty()) {
                getString(error.resId)
            } else {
                getString(error.resId, *error.args)
            }
            is AdbKeyException -> getString(R.string.adb_error_key_store)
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
    private val root: Boolean,
    private val host: String?,
    private val port: Int
) : androidx.lifecycle.ViewModel() {

    private val chunks = mutableListOf<StarterChunk>()
    private val _output = MutableLiveData<Resource<List<StarterChunk>>>()
    val output = _output as LiveData<Resource<List<StarterChunk>>>

    private val _serviceStarted = MutableLiveData(false)
    val serviceStarted = _serviceStarted as LiveData<Boolean>

    private var retryCount = 0

    init {
        start()
    }

    fun start() {
        synchronized(chunks) {
            chunks.clear()
            postResultLocked()
        }

        try {
            if (root) {
                startRoot()
            } else {
                startAdb(host!!, port)
            }
        } catch (e: Throwable) {
            postError(e)
        }
    }

    private fun appendRaw(text: String) {
        synchronized(chunks) {
            chunks.add(StarterChunk.Raw(text))
            postResultLocked()
        }
    }

    private fun appendRawLine(line: String) {
        appendRaw("$line\n")
    }

    private fun appendRes(@StringRes resId: Int, vararg args: Any, leadingBlankLine: Boolean = false) {
        synchronized(chunks) {
            chunks.add(StarterChunk.Line(resId, args.toList(), leadingBlankLine))
            postResultLocked()
        }
    }

    private fun reportFailure(@StringRes resId: Int, vararg args: Any) {
        synchronized(chunks) {
            chunks.add(StarterChunk.Line(resId, args.toList(), leadingBlankLine = true))
            postResultLocked(LocalizedStarterException(resId, *args))
        }
    }

    private fun postError(throwable: Throwable, extraRaw: String? = null) {
        synchronized(chunks) {
            if (extraRaw != null) {
                chunks.add(StarterChunk.Raw(extraRaw))
            }
            postResultLocked(throwable)
        }
    }

    private fun postResultLocked(throwable: Throwable? = null) {
        val snapshot = chunks.toList()
        val result = if (throwable == null)
            Resource.success(snapshot)
        else
            Resource.error(throwable, snapshot)
        _output.postValue(result)
    }

    private fun startRoot() {
        appendRes(R.string.start_with_root)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Discard a cached non-root shell before requesting authorization again.
                Shell.getCachedShell()?.takeUnless { it.isRoot }?.close()
                val shell = Shell.getShell()
                if (!isActive) return@launch
                if (!shell.isRoot) {
                    reportFailure(R.string.start_with_root_failed)
                    return@launch
                }

                shell.newJob().add(Starter.internalCommand).to(object : CallbackList<String>() {
                    override fun onAddElement(line: String) {
                        if (viewModelScope.isActive) appendRawLine(line)
                    }
                }).submit { result ->
                    if (!viewModelScope.isActive) return@submit
                    if (result.isSuccess) {
                        waitForService()
                    } else {
                        reportFailure(R.string.starter_root_failed, result.code)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("StarterActivity", "Failed to start root shell", e)
                reportFailure(R.string.starter_shell_failed)
            }
        }
    }

    private fun startAdb(host: String, port: Int) {
        appendRes(R.string.starter_adb, port)

        viewModelScope.launch(Dispatchers.IO) {
            val key = try {
                AdbKey(PreferenceAdbKeyStore(ShizukuSettings.getPreferences()), "shizuku")
            } catch (e: Throwable) {
                e.printStackTrace()
                postError(AdbKeyException(e), "\n" + Log.getStackTraceString(e))
                return@launch
            }

            val client = AdbClient(
                host = host,
                port = port,
                key = key,
                onAuthorizationRequired = {
                    appendRes(R.string.starter_adb_authorization)
                }
            )

            val result = runCatching {
                AdbStarterHelper.withCancellableClient(client) { adb ->
                    adb.connect()
                    adb.shellCommand(Starter.internalCommand) {
                        appendRaw(String(it))
                    }
                }
            }

            result.onSuccess {
                waitForService()
            }.onFailure {
                if (it is CancellationException) throw it
                it.printStackTrace()
                postError(it, "\n" + Log.getStackTraceString(it))
            }
        }
    }

    private fun waitForService() {
        viewModelScope.launch(Dispatchers.IO) {
            appendRes(
                R.string.starter_waiting,
                retryCount + 1,
                MAX_START_ATTEMPTS,
                leadingBlankLine = true
            )

            var found = false
            for (i in 1..20) { // 10 seconds, check every 500ms
                delay(500)
                if (!Shizuku.pingBinder()) continue
                if (root && runCatching { Shizuku.getUid() }.getOrDefault(-1) != 0) continue
                found = true
                break
            }

            if (found) {
                ShizukuSettings.setLastLaunchMode(
                    if (root) ShizukuSettings.LaunchMethod.ROOT else ShizukuSettings.LaunchMethod.ADB
                )
                TcpAdbManager.onBinderReceived()
                appendRes(R.string.starter_success)
                _serviceStarted.postValue(true)
            } else if (retryCount + 1 < MAX_START_ATTEMPTS) {
                retryCount++
                appendRes(R.string.starter_retry)
                delay(1000)
                start()
            } else {
                reportFailure(R.string.starter_timeout, MAX_START_ATTEMPTS)
            }
        }
    }
}
