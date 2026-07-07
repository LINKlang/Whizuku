package moe.shizuku.manager.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.*
import kotlinx.coroutines.delay

@Composable
fun DynamicButtonGroup(
    modifier: Modifier = Modifier,
    onConfirm: () -> Unit,
    onDismiss: (() -> Unit)? = null,
    confirmText: String,
    dismissText: String? = null,
    confirmIcon: @Composable (() -> Unit)? = null,
    dismissIcon: @Composable (() -> Unit)? = null,
    confirmButtonColors: IconButtonColors? = null,
    dismissButtonColors: IconButtonColors? = null
) {
    val confirmInteractionSource = remember { MutableInteractionSource() }
    val dismissInteractionSource = remember { MutableInteractionSource() }

    ButtonGroup(
        modifier = modifier
            .fillMaxWidth(),
        spacing = 6.dp
    ) {
        FilledIconButton(
            onClick = onConfirm,
            interactionSource = confirmInteractionSource,
            shapes = IconButtonDefaults.animatedShapes(),
            colors = confirmButtonColors ?: IconButtonDefaults.filledIconButtonColors(),
            modifier = Modifier.animateWidth(confirmInteractionSource)
        ) {
            if (confirmIcon != null) {
                confirmIcon()
            } else {
                Text(
                    text = confirmText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        if (dismissText != null && onDismiss != null) {
            FilledIconButton(
                onClick = onDismiss,
                interactionSource = dismissInteractionSource,
                shapes = IconButtonDefaults.animatedShapes(),
                colors = dismissButtonColors ?: IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier.animateWidth(dismissInteractionSource)
            ) {
                if (dismissIcon != null) {
                    dismissIcon()
                } else {
                    Text(
                        text = dismissText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}
