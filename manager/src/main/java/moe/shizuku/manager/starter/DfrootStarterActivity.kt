package moe.shizuku.manager.starter

import android.content.Context
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.R
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.TcpAdbManager
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.ktx.defaultRotaryBehavior
import moe.shizuku.manager.ktx.rotarySafeBehavior
import moe.shizuku.manager.ui.theme.WearAppTheme
import rikka.lifecycle.viewModels
import rikka.shizuku.Shizuku

/**
 * 独立入口：通过 DirtyFrag 临时 root 守护进程启动 Whizuku。
 *
 * 供已经通过“一键越狱”拿到 DirtyFrag 临时 root（无 su 二进制）的设备使用。
 */
class DfrootStarterActivity : AppActivity() {

    private val viewModel by viewModels { DfrootStarterViewModel() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply {
            setContent {
                DfrootStarterContent()
            }
        })
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    private fun DfrootStarterContent() {
        val context = LocalContext.current
        val outputChunks by viewModel.output.observeAsState(emptyList())
        val serviceStarted by viewModel.serviceStarted.observeAsState(false)
        val error by viewModel.error.observeAsState()
        val scrollState = rememberTransformingLazyColumnState()

        val outputText = remember(outputChunks, context) {
            outputChunks.render(context)
        }
        val errorText = remember(error, context) {
            error?.resolve(context)
        }

        LaunchedEffect(Unit) {
            viewModel.start()
        }

        LaunchedEffect(serviceStarted) {
            if (serviceStarted) {
                delay(3000)
                if (!isFinishing) finish()
            }
        }

        LaunchedEffect(errorText) {
            if (!errorText.isNullOrEmpty()) {
                scrollState.animateScrollToItem(1)
            }
        }

        WearAppTheme {
            val focusRequester = remember { FocusRequester() }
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
                        Text(
                            text = outputText,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!errorText.isNullOrEmpty()) {
                        item {
                            Text(
                                text = errorText,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            )
                        }
                        item {
                            Button(
                                onClick = { viewModel.retry() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            ) {
                                Text(text = stringResource(R.string.notification_adb_pairing_retry))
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
}

private const val MAX_DFROOT_ATTEMPTS = 3

// Deterministic fatal exit codes from starter.cpp and /system/bin/sh where retrying or waiting is futile:
// 6 = non-root/non-adb uid, 7 = pm path/apk inaccessible, 9 = EPERM killing old server,
// 10 = binder blocked by SELinux, 126 = permission denied, 127 = command not found.
private val FATAL_STARTER_EXIT_CODES = setOf(6, 7, 9, 10, 126, 127)

private sealed class DfrootText {
    data class Raw(val text: String) : DfrootText()
    data class Res(@StringRes val resId: Int, val args: List<Any> = emptyList()) : DfrootText()

    fun resolve(context: Context): String = when (this) {
        is Raw -> text
        is Res -> if (args.isEmpty()) {
            context.getString(resId)
        } else {
            context.getString(resId, *args.toTypedArray())
        }
    }
}

private fun List<DfrootText>.render(context: Context): String = buildString {
    for (entry in this@render) {
        append(entry.resolve(context))
        append('\n')
    }
}.trimEnd()

private class DfrootStarterViewModel : ViewModel() {
    private val chunks = mutableListOf<DfrootText>(
        DfrootText.Res(R.string.dfroot_starting),
        DfrootText.Raw("")
    )
    private val _output = MutableLiveData<List<DfrootText>>(chunks.toList())
    val output: LiveData<List<DfrootText>> = _output

    private val _serviceStarted = MutableLiveData(false)
    val serviceStarted: LiveData<Boolean> = _serviceStarted

    private val _error = MutableLiveData<DfrootText?>()
    val error: LiveData<DfrootText?> = _error

    private var started = false

    private fun append(entry: DfrootText) {
        synchronized(chunks) {
            chunks.add(entry)
            _output.postValue(chunks.toList())
        }
    }

    private fun appendRaw(line: String) = append(DfrootText.Raw(line))

    private fun appendRes(@StringRes resId: Int, vararg args: Any) =
        append(DfrootText.Res(resId, args.toList()))

    fun start() {
        if (started) return
        started = true
        runStart()
    }

    fun retry() {
        synchronized(chunks) {
            chunks.clear()
            chunks.add(DfrootText.Res(R.string.dfroot_starting))
            chunks.add(DfrootText.Raw(""))
            _output.postValue(chunks.toList())
        }
        _error.postValue(null)
        _serviceStarted.postValue(false)
        started = true
        runStart()
    }

    private fun runStart() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!DfrootRoot.isAvailable()) {
                _error.postValue(DfrootText.Res(R.string.dfroot_not_available))
                return@launch
            }

            val command = Starter.internalCommand
            var lastFailure: DfrootText =
                DfrootText.Res(R.string.dfroot_failed_service_timeout, listOf(MAX_DFROOT_ATTEMPTS))

            for (attempt in 1..MAX_DFROOT_ATTEMPTS) {
                if (!isActive) return@launch
                appendRes(R.string.dfroot_attempt, attempt, MAX_DFROOT_ATTEMPTS)

                val result = try {
                    DfrootRoot.exec(command, 30_000L) { line ->
                        if (isActive) appendRaw(line)
                    }
                } catch (e: CancellationException) {
                    throw e
                }

                val shouldWaitForService = when (result) {
                    DfrootRoot.ExecResult.SetupFailed -> {
                        _error.postValue(DfrootText.Res(R.string.dfroot_failed_comm))
                        return@launch
                    }

                    DfrootRoot.ExecResult.Timeout -> {
                        appendRes(R.string.dfroot_daemon_timeout)
                        lastFailure = DfrootText.Res(R.string.dfroot_failed_timeout)
                        false
                    }

                    DfrootRoot.ExecResult.MissingExitCode -> {
                        appendRes(R.string.dfroot_daemon_no_exit_code)
                        lastFailure = DfrootText.Res(
                            R.string.dfroot_failed_service_timeout,
                            listOf(MAX_DFROOT_ATTEMPTS)
                        )
                        true
                    }

                    is DfrootRoot.ExecResult.Exited -> {
                        if (result.code == 0) {
                            lastFailure = DfrootText.Res(
                                R.string.dfroot_failed_service_timeout,
                                listOf(MAX_DFROOT_ATTEMPTS)
                            )
                            true
                        } else {
                            appendRes(R.string.dfroot_daemon_returned, result.code)
                            val failure = DfrootText.Res(R.string.dfroot_failed, listOf(result.code))
                            if (result.code in FATAL_STARTER_EXIT_CODES) {
                                _error.postValue(failure)
                                return@launch
                            }
                            lastFailure = failure
                            false
                        }
                    }
                }

                if (shouldWaitForService) {
                    appendRes(R.string.dfroot_waiting)
                    var found = false
                    // Shizuku server cold start (ART + service registration) can take ~10s on Wear OS.
                    for (i in 1..40) {
                        delay(500)
                        if (!isActive) return@launch
                        if (Shizuku.pingBinder() &&
                            runCatching { Shizuku.getUid() }.getOrDefault(-1) == 0
                        ) {
                            found = true
                            break
                        }
                    }

                    if (found) {
                        ShizukuSettings.setLastLaunchMode(ShizukuSettings.LaunchMethod.DFROOT)
                        TcpAdbManager.onBinderReceived()
                        appendRes(R.string.dfroot_success)
                        _serviceStarted.postValue(true)
                        return@launch
                    }
                }

                if (attempt < MAX_DFROOT_ATTEMPTS) {
                    appendRes(R.string.dfroot_retry)
                    delay(1000)
                }
            }

            _error.postValue(lastFailure)
        }
    }
}
