package moe.shizuku.manager.legacy

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Html
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import moe.shizuku.manager.home.HomeActivity
import moe.shizuku.manager.R
import moe.shizuku.manager.app.AppActivity
import moe.shizuku.manager.ktx.toHtml
import androidx.core.text.HtmlCompat
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import moe.shizuku.manager.ui.components.ShizukuAlertDialog
import moe.shizuku.manager.ui.theme.WearAppTheme
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

class LegacyIsNotSupportedActivity : AppActivity() {

    companion object {

        /**
         * Activity result: user denied request (only API pre-23).
         */
        private inline val RESULT_CANCELED get() = Activity.RESULT_CANCELED

        /**
         * Activity result: error, such as manager app itself not authorized.
         */
        private const val RESULT_ERROR = 1
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val callingComponent = callingActivity
        if (callingComponent == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val ai = try {
            packageManager.getApplicationInfo(callingComponent.packageName, PackageManager.GET_META_DATA)
        } catch (e: Throwable) {
            finish()
            return
        }

        val label = try {
            ai.loadLabel(packageManager)
        } catch (e: Exception) {
            ai.packageName
        }

        val v3Support = ai.metaData?.getBoolean("moe.shizuku.client.V3_SUPPORT") == true
        if (resources.getBoolean(R.bool.is_watch)) {
            setContentView(ComposeView(this).apply {
                setContent {
                    WearAppTheme {
                        var visible by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) { visible = true }

                        val titleText: String
                        val messageText: String
                        var neutralButtonText: String? = null

                        if (v3Support) {
                            titleText = getString(R.string.dialog_requesting_legacy_title, label)
                            messageText = getString(R.string.dialog_requesting_legacy_message, label).toHtml(HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
                            neutralButtonText = getString(R.string.dialog_requesting_legacy_button_open_shizuku)
                        } else {
                            titleText = getString(R.string.dialog_legacy_not_support_title, label)
                            messageText = getString(R.string.dialog_legacy_not_support_message, label).toHtml(HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
                        }

                        ShizukuAlertDialog(
                            visible = visible,
                            onDismissRequest = {
                                visible = false
                                setResult(RESULT_ERROR)
                                finish()
                            },
                            title = titleText,
                            dismissText = neutralButtonText,
                            onDismiss = if (v3Support) {
                                {
                                    visible = false
                                    startActivity(Intent(this@LegacyIsNotSupportedActivity, HomeActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    setResult(RESULT_ERROR)
                                    finish()
                                }
                            } else null,
                            onConfirm = {
                                visible = false
                                setResult(RESULT_ERROR)
                                finish()
                            },
                            content = {
                                Text(
                                    text = messageText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)
                                )
                            }
                        )
                    }
                }
            })
        } else {
            if (v3Support) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.dialog_requesting_legacy_title, label))
                    .setMessage(getString(R.string.dialog_requesting_legacy_message, label).toHtml(HtmlCompat.FROM_HTML_MODE_LEGACY))
                    .setPositiveButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.dialog_requesting_legacy_button_open_shizuku) { _, _ ->
                        startActivity(Intent(this, HomeActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    .setOnDismissListener {
                        setResult(RESULT_ERROR)
                        finish()
                    }
                    .setCancelable(false)
                    .show()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.dialog_legacy_not_support_title, label))
                    .setMessage(getString(R.string.dialog_legacy_not_support_message, label).toHtml(HtmlCompat.FROM_HTML_MODE_LEGACY))
                    .setPositiveButton(android.R.string.ok, null)
                    .setOnDismissListener {
                        setResult(RESULT_ERROR)
                        finish()
                    }
                    .setCancelable(false)
                    .show()
            }
        }
    }
}
