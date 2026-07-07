package moe.shizuku.manager.home

import android.app.Dialog
import android.os.Bundle
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog as ComposeDialog
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.*
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.R
import moe.shizuku.manager.ktx.defaultRotaryBehavior
import moe.shizuku.manager.ktx.rotarySafeBehavior
import moe.shizuku.manager.ui.components.DynamicButtonGroup
import moe.shizuku.manager.ui.theme.WearAppTheme

class WadbNotEnabledDialogFragment : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()

        if (resources.getBoolean(R.bool.is_watch)) {
            val dialog = Dialog(context, R.style.WearDialogFragmentTheme)
            dialog.setContentView(ComposeView(context).apply {
                setContent {
                    WadbNotEnabledDialogWatchContent()
                }
            })
            dialog.setCanceledOnTouchOutside(false)
            return dialog
        }

        return MaterialAlertDialogBuilder(context)
            .setMessage(R.string.dialog_wireless_adb_not_enabled)
            .setPositiveButton(android.R.string.ok, null)
            .create()
    }

    @OptIn(ExperimentalWearFoundationApi::class)
    @Composable
    private fun WadbNotEnabledDialogWatchContent() {
        val scrollState = rememberTransformingLazyColumnState()

        WearAppTheme {
            val localFocusRequester = remember { FocusRequester() }

            if (AppConfig.isMiWatch5Mode) {
                ComposeDialog(onDismissRequest = { dismiss() }) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        TransformingLazyColumn(
                            state = scrollState,
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(localFocusRequester),
                            rotaryScrollableBehavior = rotarySafeBehavior(scrollState),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 24.dp)
                        ) {
                            item {
                                Text(
                                    text = stringResource(R.string.home_wireless_adb_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            item {
                                Text(
                                    text = stringResource(R.string.dialog_wireless_adb_not_enabled),
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }

                            item {
                                DynamicButtonGroup(
                                    onConfirm = { dismiss() },
                                    onDismiss = { dismiss() },
                                    confirmText = stringResource(android.R.string.ok),
                                    modifier = Modifier.padding(top = 16.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                ScreenScaffold(
                    scrollState = scrollState,
                    modifier = Modifier.fillMaxSize()
                ) {
                    TransformingLazyColumn(
                        state = scrollState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(localFocusRequester),
                        rotaryScrollableBehavior = defaultRotaryBehavior(scrollState),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 48.dp)
                    ) {
                        item {
                            Text(
                                text = stringResource(R.string.home_wireless_adb_title),
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                            )
                        }

                        item {
                            Text(
                                text = stringResource(R.string.dialog_wireless_adb_not_enabled),
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }

                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Button(
                                    onClick = { dismiss() }
                                ) {
                                    Text(stringResource(android.R.string.ok))
                                }
                            }
                        }
                    }
                }
            }

            LaunchedEffect(Unit) {
                localFocusRequester.requestFocus()
            }
        }
    }

    fun show(fragmentManager: FragmentManager) {
        if (fragmentManager.isStateSaved) return
        show(fragmentManager, javaClass.simpleName)
    }
}
