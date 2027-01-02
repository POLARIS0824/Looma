package com.example.looma.core.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import com.example.looma.core.ui.components.isExpandedWindow

internal fun calculateListPaneWidth(
    availableWidth: Dp,
    listPaneRatio: Float = 0.36f,
    minWidth: Dp = 320.dp,
    maxWidth: Dp = 420.dp,
): Dp {
    val effectiveMax = maxWidth.coerceAtMost(availableWidth)
    val effectiveMin = minWidth.coerceAtMost(effectiveMax)
    return (availableWidth * listPaneRatio).coerceIn(effectiveMin, effectiveMax)
}

class ListDetailScene<T : Any>(
    override val key: Any,
    override val previousEntries: List<NavEntry<T>>,
    val listEntry: NavEntry<T>,
    val detailEntry: NavEntry<T>,
    private val listPaneMinWidth: Dp = 320.dp,
    private val listPaneMaxWidth: Dp = 420.dp,
) : Scene<T> {
    override val entries: List<NavEntry<T>> = listOf(listEntry, detailEntry)

    override val content: @Composable () -> Unit = {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val listPaneWidth = calculateListPaneWidth(
                availableWidth = maxWidth,
                minWidth = listPaneMinWidth,
                maxWidth = listPaneMaxWidth,
            )
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(listPaneWidth),
                ) {
                    listEntry.Content()
                }
                VerticalDivider(modifier = Modifier.fillMaxHeight())
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(1f),
                ) {
                    detailEntry.Content()
                }
            }
        }
    }
}

class ListDetailSceneStrategy<T : Any>(
    val isExpanded: Boolean,
    private val listPaneMinWidth: Dp = 320.dp,
    private val listPaneMaxWidth: Dp = 420.dp,
) : SceneStrategy<T> {
    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        if (!isExpanded || entries.size < 2) return null
        val detailEntry = entries.lastOrNull()?.takeIf { DETAIL_PANE_KEY in it.metadata } ?: return null
        val listEntry = entries.dropLast(1).lastOrNull { LIST_PANE_KEY in it.metadata } ?: return null
        return ListDetailScene(
            key = "list-detail:${listEntry.contentKey}",
            previousEntries = entries.dropLast(1),
            listEntry = listEntry,
            detailEntry = detailEntry,
            listPaneMinWidth = listPaneMinWidth,
            listPaneMaxWidth = listPaneMaxWidth,
        )
    }

    companion object {
        const val LIST_PANE_KEY = "com.example.looma.navigation.listPane"
        const val DETAIL_PANE_KEY = "com.example.looma.navigation.detailPane"

        fun listPane(): Map<String, Any> = mapOf(LIST_PANE_KEY to true)

        fun detailPane(): Map<String, Any> = mapOf(DETAIL_PANE_KEY to true)
    }
}

@Composable
fun <T : Any> rememberListDetailSceneStrategy(
    isExpanded: Boolean = isExpandedWindow(),
): ListDetailSceneStrategy<T> = remember(isExpanded) {
    ListDetailSceneStrategy(isExpanded = isExpanded)
}
