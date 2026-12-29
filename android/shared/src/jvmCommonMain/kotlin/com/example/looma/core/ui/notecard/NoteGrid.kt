package com.example.looma.core.ui.notecard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.looma.core.ui.components.LazyStaggeredGridScrollbar
import com.example.looma.core.ui.components.isCompactWindow

private val FabClearance = 96.dp

object NoteGridDefaults {
    val Gap: Dp = 8.dp

    @Composable
    fun margin(): Dp = if (isCompactWindow()) 8.dp else 16.dp

    @Composable
    fun contentPadding(
        bottom: Dp = FabClearance,
        extra: PaddingValues = PaddingValues(0.dp),
    ): PaddingValues {
        val margin = margin()
        val layoutDirection = LocalLayoutDirection.current
        return PaddingValues(
            start = margin + extra.calculateStartPadding(layoutDirection),
            end = margin + extra.calculateEndPadding(layoutDirection),
            top = 8.dp + extra.calculateTopPadding(),
            bottom = bottom + extra.calculateBottomPadding(),
        )
    }
}

@Composable
fun NoteGrid(
    isGridMode: Boolean,
    modifier: Modifier = Modifier,
    state: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    contentPadding: PaddingValues = NoteGridDefaults.contentPadding(),
    content: LazyStaggeredGridScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            state = state,
            columns = if (isGridMode) {
                StaggeredGridCells.Adaptive(minSize = 150.dp)
            } else if (isCompactWindow()) {
                StaggeredGridCells.Fixed(1)
            } else {
                StaggeredGridCells.Adaptive(minSize = 360.dp)
            },
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(NoteGridDefaults.Gap),
            verticalItemSpacing = NoteGridDefaults.Gap,
            content = content,
        )
        LazyStaggeredGridScrollbar(
            state = state,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight(),
        )
    }
}
