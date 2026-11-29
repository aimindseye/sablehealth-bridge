package io.github.aimindseye.sablehealthbridge

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

private const val EXPANDED_MIN_DP = 520f
private const val MAX_SQUARE_RATIO = 1.12f
private const val MAX_EXPANDED_FONT = 1.3f

/** Presentation only: never changes the authorization or sync policy. */
internal fun expandedSquare(
    widthDp: Float,
    heightDp: Float,
    fontScale: Float,
): Boolean =
    widthDp >= EXPANDED_MIN_DP &&
        heightDp >= EXPANDED_MIN_DP &&
        widthDp <= heightDp * MAX_SQUARE_RATIO &&
        heightDp <= widthDp * MAX_SQUARE_RATIO &&
        fontScale <= MAX_EXPANDED_FONT

@Composable
internal fun d1ExpandedSquare(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    val font = LocalConfiguration.current.fontScale
    return with(LocalDensity.current) {
        expandedSquare(size.width.toDp().value, size.height.toDp().value, font)
    }
}
