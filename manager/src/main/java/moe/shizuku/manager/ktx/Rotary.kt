package moe.shizuku.manager.ktx

import androidx.compose.runtime.Composable
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults

@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun rotarySafeBehavior(state: TransformingLazyColumnState) = RotaryScrollableDefaults.behavior(
    scrollableState = state,
    hapticFeedbackEnabled = false
)

@OptIn(ExperimentalWearFoundationApi::class)
@Composable
fun defaultRotaryBehavior(state: TransformingLazyColumnState) = RotaryScrollableDefaults.behavior(
    scrollableState = state,
    hapticFeedbackEnabled = true
)
