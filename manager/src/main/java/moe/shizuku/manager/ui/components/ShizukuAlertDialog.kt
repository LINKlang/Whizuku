package moe.shizuku.manager.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog as ComposeDialog
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import moe.shizuku.manager.AppConfig
import moe.shizuku.manager.ktx.rotarySafeBehavior

/**
 * Standardized Shizuku Alert Dialog for Wear OS.
 * Supports both standard Wear OS Material 3 style and Mi Watch 5 rectangular style.
 */
@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun ShizukuAlertDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    title: String,
    icon: Int? = null,
    iconPainter: Painter? = null,
    iconVector: ImageVector? = null,
    showIcon: Boolean = true,
    showButtons: Boolean = true,
    confirmText: String? = null,
    dismissText: String? = null,
    onConfirm: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    confirmButton: @Composable (RowScope.() -> Unit)? = null,
    dismissButton: @Composable (RowScope.() -> Unit)? = null,
    content: @Composable (() -> Unit)? = null
) {
    val scrollState = rememberTransformingLazyColumnState()
    val localFocusRequester = remember { FocusRequester() }

    if (visible) {
        LaunchedEffect(Unit) {
            localFocusRequester.requestFocus()
        }
    }

    if (AppConfig.isMiWatch5Mode) {
        if (visible) {
            ComposeDialog(onDismissRequest = onDismissRequest) {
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
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (showIcon) {
                                    if (iconPainter != null) {
                                        Icon(
                                            painter = iconPainter,
                                            contentDescription = null,
                                            modifier = Modifier.size(32.dp),
                                            tint = Color.Unspecified
                                        )
                                        Spacer(Modifier.height(8.dp))
                                    } else if (iconVector != null) {
                                        Icon(
                                            imageVector = iconVector,
                                            contentDescription = null,
                                            modifier = Modifier.size(32.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.height(8.dp))
                                    } else if (icon != null) {
                                        Icon(
                                            painter = painterResource(icon),
                                            contentDescription = null,
                                            modifier = Modifier.size(32.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                                Text(
                                    text = title,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        item {
                            content?.invoke()
                        }
                        if (showButtons && (onConfirm != null || onDismiss != null)) {
                            item {
                                DynamicButtonGroup(
                                    onConfirm = { onConfirm?.invoke() },
                                    onDismiss = { onDismiss?.invoke() },
                                    confirmText = confirmText ?: stringResource(android.R.string.ok),
                                    dismissText = dismissText,
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    } else {
        AlertDialog(
            visible = visible,
            onDismissRequest = onDismissRequest,
            icon = if (showIcon) {
                if (iconPainter != null) {
                    {
                        Spacer(Modifier.height(24.dp))
                        Icon(
                            painter = iconPainter,
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = Color.Unspecified
                        )
                    }
                } else if (iconVector != null) {
                    {
                        Spacer(Modifier.height(24.dp))
                        Icon(
                            imageVector = iconVector,
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (icon != null) {
                    {
                        Spacer(Modifier.height(24.dp))
                        Icon(
                            painter = painterResource(icon),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                } else null
            } else null,
            title = {
                Text(
                    text = title,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleSmall
                )
            },
            text = content,
            confirmButton = if (showButtons) {
                confirmButton ?: {
                    if (onConfirm != null) {
                        AlertDialogDefaults.ConfirmButton(onClick = onConfirm) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = confirmText ?: stringResource(android.R.string.ok)
                            )
                        }
                    }
                }
            } else ({}),
            dismissButton =
                dismissButton ?: {
                    if (onDismiss != null) {
                        AlertDialogDefaults.DismissButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = dismissText ?: stringResource(android.R.string.cancel)
                            )
                        }
                    }
                }

        )
    }
}
