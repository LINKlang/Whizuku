package moe.shizuku.manager.authorization

import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.core.graphics.drawable.toBitmap
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import moe.shizuku.manager.R
import moe.shizuku.manager.ktx.toAnnotatedString
import moe.shizuku.manager.ktx.toHtml
import moe.shizuku.manager.ui.components.ShizukuAlertDialog
import moe.shizuku.manager.ui.theme.WearAppTheme
import moe.shizuku.manager.utils.Logger.LOGGER
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME
import rikka.shizuku.server.ktx.workerHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class RequestPermissionActivity : ComponentActivity() {

    private fun setResult(requestUid: Int, requestPid: Int, requestCode: Int, allowed: Boolean, onetime: Boolean) {
        val data = Bundle()
        data.putBoolean(REQUEST_PERMISSION_REPLY_ALLOWED, allowed)
        data.putBoolean(REQUEST_PERMISSION_REPLY_IS_ONETIME, onetime)
        try {
            Shizuku.dispatchPermissionConfirmationResult(requestUid, requestPid, requestCode, data)
        } catch (e: Throwable) {
            LOGGER.e("dispatchPermissionConfirmationResult")
        }
        finish()
    }

    private fun waitForBinder(): Boolean {
        val countDownLatch = CountDownLatch(1)

        val listener = object : Shizuku.OnBinderReceivedListener {
            override fun onBinderReceived() {
                countDownLatch.countDown()
                Shizuku.removeBinderReceivedListener(this)
            }
        }

        Shizuku.addBinderReceivedListenerSticky(listener, workerHandler)

        return try {
            countDownLatch.await(5, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            LOGGER.e(e, "Binder not received in 5s")
            false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!waitForBinder()) {
            finish()
            return
        }

        val uid = intent.getIntExtra("uid", -1)
        val pid = intent.getIntExtra("pid", -1)
        val requestCode = intent.getIntExtra("requestCode", -1)
        val ai = intent.getParcelableExtra<ApplicationInfo>("applicationInfo")
        if (uid == -1 || pid == -1 || ai == null) {
            finish()
            return
        }

        val label = try {
            ai.loadLabel(packageManager).toString()
        } catch (e: Exception) {
            ai.packageName
        }

        val appIcon = try {
            ai.loadIcon(packageManager)
        } catch (e: Exception) {
            null
        }

        setContent {
            WearAppTheme {
                val iconPainter = remember(appIcon) {
                    appIcon?.let { BitmapPainter(it.toBitmap().asImageBitmap()) }
                }
                var show by remember { mutableStateOf(true) }
                var resultSent by remember { mutableStateOf(false) }
                var pendingResult by remember { mutableStateOf<ResultData?>(null) }

                LaunchedEffect(show) {
                    if (!show) {
                        delay(200)
                        pendingResult?.let {
                            setResult(uid, pid, requestCode, it.allowed, it.onetime)
                        }
                    }
                }

                ShizukuAlertDialog(
                    visible = show,
                    onDismissRequest = {
                        pendingResult = ResultData(allowed = false, onetime = true)
                        show = false
                    },
                    title = label,
                    iconPainter = iconPainter,
                    onConfirm = {
                        pendingResult = ResultData(allowed = true, onetime = false)
                        show = false
                    },
                    onDismiss = {
                        pendingResult = ResultData(allowed = false, onetime = true)
                        show = false
                    },
                    content = {
                        val template = stringResource(R.string.permission_warning_template)
                        val description = stringResource(R.string.permission_group_description)
                        val formattedText = remember(label, description) {
                            String.format(template, label, description).toHtml().toAnnotatedString()
                        }
                        Text(
                            text = formattedText,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        AlertDialogDefaults.ConfirmButton(
                            onClick = {
                                pendingResult = ResultData(allowed = true, onetime = false)
                                show = false
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = stringResource(android.R.string.ok)
                            )
                        }
                    },
                    dismissButton = {
                        AlertDialogDefaults.DismissButton(
                            onClick = {
                                pendingResult = ResultData(allowed = false, onetime = true)
                                show = false
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(android.R.string.cancel)
                            )
                        }
                    }
                )
            }
        }
    }

    private data class ResultData(val allowed: Boolean, val onetime: Boolean)
}
