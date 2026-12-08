package io.github.aimindseye.sablehealthbridge

import androidx.compose.runtime.Composable

internal data class RingHistoryActions(
    val onRead: (Int, Boolean) -> Unit,
    val onGrant: () -> Unit,
    val onImport: (Boolean) -> Unit,
    val onForget: () -> Unit,
    val onBack: () -> Unit,
    val onSelectionChanged: () -> Unit,
    val autoControls: @Composable () -> Unit = {},
)
