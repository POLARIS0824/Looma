@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.components

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_breadcrumb_back_description
import com.example.looma.shared.resources.home_breadcrumb_root
import com.example.looma.shared.resources.home_search_placeholder
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_search
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.home.HomeCrumb
import kotlinx.coroutines.launch

private val SearchAppBarVerticalPadding = 4.dp

@Composable
internal fun HomeFolderTopBar(
    crumbs: List<HomeCrumb>,
    searchBarState: SearchBarState,
    scrollBehavior: TopAppBarScrollBehavior,
    vaultName: String,
    isGridMode: Boolean,
    onNavigateUp: () -> Unit,
    onToggleLayout: () -> Unit,
    onSortClick: () -> Unit,
) {
    val rootLabel = stringResource(Res.string.home_breadcrumb_root)
    val (labels, parentPath) = remember(crumbs, rootLabel) {
        val resolved = crumbs.map { it.label ?: rootLabel }
        resolved to resolved.dropLast(1).joinToString(separator = " / ")
    }
    val scope = rememberCoroutineScope()
    val searchPlaceholder = stringResource(Res.string.home_search_placeholder, vaultName)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val bodyStyle = MaterialTheme.typography.bodyLarge
    val searchFieldPadding = TextFieldDefaults.contentPaddingWithoutLabel()
    val (searchFieldHeight, searchAppBarHeight) = remember(textMeasurer, searchPlaceholder, bodyStyle, density, searchFieldPadding) {
        val searchLineHeight = textMeasurer.measure(
            text = searchPlaceholder,
            style = bodyStyle,
            maxLines = 1,
        ).size.height
        with(density) {
            val textPadding = searchFieldPadding.calculateTopPadding() + searchFieldPadding.calculateBottomPadding()
            val fieldHeight = maxOf(
                SearchBarDefaults.InputFieldHeight.roundToPx(),
                searchLineHeight + textPadding.roundToPx(),
            )
            fieldHeight.toDp() to (fieldHeight + 2 * SearchAppBarVerticalPadding.roundToPx()).toDp()
        }
    }
    TopAppBar(
        expandedHeight = searchAppBarHeight,
        title = {
            Text(
                text = labels.lastOrNull().orEmpty(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        subtitle = {
            Text(
                text = parentPath,
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
            )
        },
        navigationIcon = {
            IconButton(onClick = onNavigateUp, shapes = IconButtonDefaults.shapes()) {
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_back),
                    contentDescription = stringResource(Res.string.home_breadcrumb_back_description),
                )
            }
        },
        actions = {
            SearchBar(
                state = searchBarState,
                inputField = {
                    IconButton(
                        onClick = { scope.launch { searchBarState.animateToExpanded() } },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_search),
                            contentDescription = searchPlaceholder,
                        )
                    }
                },
                modifier = Modifier
                    .height(searchFieldHeight)
                    .graphicsLayer { alpha = 1f - searchBarState.progress },
                shape = CircleShape,
                colors = SearchBarDefaults.colors(containerColor = Color.Transparent),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            )
            HomeListControls(
                isGridMode = isGridMode,
                onToggleLayout = onToggleLayout,
                onSortClick = onSortClick,
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = LoomaTokens.colors.page,
            scrolledContainerColor = LoomaTokens.colors.page,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            subtitleContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        scrollBehavior = scrollBehavior,
    )
}
