package com.example.looma.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val PageMaxWidth = 640.dp
val DesktopPageMaxWidth = 960.dp

@Composable
fun windowWidthDp(): Dp {
    val width = LocalWindowInfo.current.containerSize.width
    return with(LocalDensity.current) { width.toDp() }
}

@Composable
fun isCompactWindow(): Boolean = windowWidthDp() < CompactWidthLimit

@Composable
fun isExpandedWindow(): Boolean = windowWidthDp() >= ExpandedWidthLimit

@Composable
fun pageMargin(): Dp = if (isCompactWindow()) 16.dp else 24.dp

@Composable
fun adaptivePageMaxWidth(): Dp = if (isExpandedWindow()) DesktopPageMaxWidth else PageMaxWidth

private val CompactWidthLimit = 600.dp
val ExpandedWidthLimit = 840.dp
