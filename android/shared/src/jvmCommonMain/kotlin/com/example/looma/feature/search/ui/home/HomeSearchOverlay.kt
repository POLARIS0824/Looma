package com.example.looma.feature.search.ui.home

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.looma.core.index.NoteSort
import com.example.looma.core.model.NoteId
import com.example.looma.core.model.PassageAnchor
import com.example.looma.core.ui.input.DesktopShortcut
import com.example.looma.core.ui.input.desktopShortcuts
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.ui.theme.searchBarColors
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@Composable
fun HomeSearchOverlay(
    viewModel: HomeSearchViewModel,
    bar: SearchBarState,
    input: HomeSearchInputState,
    inputField: @Composable () -> Unit,
    isGridMode: Boolean,
    sort: NoteSort,
    visible: Boolean,
    onOpenNote: (NoteId, PassageAnchor?) -> Unit,
    onOpenSemanticSettings: () -> Unit,
) {
    val searchState by viewModel.uiState.collectAsStateWithLifecycle()
    val textFieldState = input.field
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val collapseOnEscape = Modifier.desktopShortcuts { shortcut ->
        if (shortcut == DesktopShortcut.NavigateBack) {
            keyboard?.hide()
            scope.launch { bar.animateToCollapsed() }
            true
        } else {
            false
        }
    }
    val isSearchExpanded =
        bar.currentValue == SearchBarValue.Expanded ||
            bar.targetValue == SearchBarValue.Expanded

    LaunchedEffect(sort) {
        viewModel.setSort(sort)
    }

    if (isSearchExpanded || !visible) {
        LaunchedEffect(isSearchExpanded, visible) {
            focusManager.clearFocus(force = true)
        }
    }

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.collect { viewModel.setQuery(it) }
    }

    var hasAutoFocusedSearch by remember(bar) {
        mutableStateOf(bar.currentValue == SearchBarValue.Expanded)
    }
    val notifySearchOpened by rememberUpdatedState(viewModel::onOpened)
    val notifySearchClosed by rememberUpdatedState(viewModel::onClosed)
    LaunchedEffect(bar, textFieldState) {
        snapshotFlow { bar.currentValue }
            .drop(1)
            .collect { value ->
                when (value) {
                    SearchBarValue.Expanded -> notifySearchOpened()
                    SearchBarValue.Collapsed -> {
                        hasAutoFocusedSearch = false
                        textFieldState.setTextAndPlaceCursorAtEnd("")
                        notifySearchClosed()
                    }
                }
            }
    }

    val resultsFocusRequester = remember { FocusRequester() }
    val keyboardDismissRequest = input.keyboardDismissRequest
    if (keyboardDismissRequest > 0) {
        LaunchedEffect(keyboardDismissRequest) {
            resultsFocusRequester.requestFocus()
        }
    }

    if (visible) {
        val collapsedColor = LoomaTokens.colors.searchField
        val expandedColor = LoomaTokens.colors.page
        ExpandedFullScreenSearchBar(
            state = bar,
            inputField = {
                var blockMountAutoFocus by remember { mutableStateOf(hasAutoFocusedSearch) }
                val inputFocusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    val shouldRequestFocus = !hasAutoFocusedSearch
                    hasAutoFocusedSearch = true
                    withFrameNanos { }
                    blockMountAutoFocus = false
                    if (shouldRequestFocus) {
                        runCatching { inputFocusRequester.requestFocus() }
                    }
                }
                Box(
                    Modifier
                        .layout { measurable, constraints ->
                            val pad = (8.dp.toPx() * bar.progress).roundToInt()
                            val horizontal = pad * 2
                            val placeable = measurable.measure(constraints.offset(horizontal = -horizontal))
                            layout(constraints.constrainWidth(placeable.width + horizontal), placeable.height) {
                                placeable.placeRelative(pad, 0)
                            }
                        }
                        .focusRequester(inputFocusRequester)
                        .focusProperties {
                            onEnter = {
                                if (blockMountAutoFocus) {
                                    blockMountAutoFocus = false
                                    if (!resultsFocusRequester.requestFocus()) {
                                        cancelFocusChange()
                                    }
                                }
                            }
                        }
                        .focusGroup()
                        .then(collapseOnEscape),
                ) {
                    inputField()
                }
            },
            collapsedShape = CircleShape,
            colors = searchBarColors(containerColor = expandedColor),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(lerp(collapsedColor, expandedColor, bar.progress.coerceIn(0f, 1f)))
                    }
                    .focusRequester(resultsFocusRequester)
                    .focusable()
                    .then(collapseOnEscape)
                    .graphicsLayer {
                        val lift = ((bar.progress - 0.5f) / 0.5f).coerceIn(0f, 1f)
                        translationY = (1f - lift) * 12.dp.toPx()
                    },
            ) {
                val semantic = searchState.semantic
                HomeSemanticSearchControls(
                    state = semantic,
                    onToggle = viewModel::setSemantic,
                    onManage = {
                        keyboard?.hide()
                        onOpenSemanticSettings()
                    },
                    onRetry = viewModel::retrySemantic,
                )
                if (semantic == SemanticMode.Off || semantic.showsResults) {
                    HomeSearchResults(
                        query = searchState.query,
                        results = searchState.results,
                        isGridMode = isGridMode,
                        isSearching = searchState.isSearching,
                        recentSearches = searchState.recentSearches,
                        semanticSearch = semantic.showsResults,
                        onNoteClick = { result ->
                            keyboard?.hide()
                            viewModel.record()
                            onOpenNote(result.id, result.passage)
                        },
                        onRecentSearchClick = { query ->
                            textFieldState.setTextAndPlaceCursorAtEnd(query)
                        },
                    )
                }
            }
        }
    }
}
