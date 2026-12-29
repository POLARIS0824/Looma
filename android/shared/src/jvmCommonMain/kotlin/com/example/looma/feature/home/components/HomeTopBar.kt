@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarScrollBehavior
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_sort_description
import com.example.looma.shared.resources.home_switch_to_grid_description
import com.example.looma.shared.resources.home_switch_to_list_description
import com.example.looma.shared.resources.ic_grid
import com.example.looma.shared.resources.ic_swap_vert
import com.example.looma.shared.resources.ic_view_agenda
import com.example.looma.feature.home.HomeCrumb
import com.example.looma.feature.home.HomeSelection
import com.example.looma.feature.home.HomeSelectionActions
import com.example.looma.feature.home.HomeTopBarMode

@Composable
internal fun HomeTopBarHost(
    mode: HomeTopBarMode,
    selection: HomeSelection,
    selectedNoteCount: Int,
    crumbs: List<HomeCrumb>,
    vaultName: String,
    isGridMode: Boolean,
    searchBarState: SearchBarState,
    inputField: @Composable () -> Unit,
    rootScrollBehavior: SearchBarScrollBehavior,
    folderScrollBehavior: TopAppBarScrollBehavior,
    onMenuClick: () -> Unit,
    onAvatarClick: () -> Unit,
    onNavigateUp: () -> Unit,
    onToggleLayout: () -> Unit,
    onSortClick: () -> Unit,
    selectionActions: HomeSelectionActions,
) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = mode,
        transitionSpec = {
            fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
        },
        label = "homeTopBar",
    ) { currentMode ->
        when (currentMode) {
            HomeTopBarMode.Selection -> HomeSelectionBar(
                selection = selection,
                selectedNoteCount = selectedNoteCount,
                actions = selectionActions,
            )

            HomeTopBarMode.Root -> HomeRootTopBar(
                searchBarState = searchBarState,
                inputField = inputField,
                scrollBehavior = rootScrollBehavior,
                onMenuClick = onMenuClick,
                onAvatarClick = onAvatarClick,
            )

            HomeTopBarMode.Folder -> HomeFolderTopBar(
                crumbs = crumbs,
                searchBarState = searchBarState,
                scrollBehavior = folderScrollBehavior,
                vaultName = vaultName,
                isGridMode = isGridMode,
                onNavigateUp = onNavigateUp,
                onToggleLayout = onToggleLayout,
                onSortClick = onSortClick,
            )
        }
    }
}

@Composable
internal fun HomeListControls(
    isGridMode: Boolean,
    onToggleLayout: () -> Unit,
    onSortClick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onToggleLayout, shapes = IconButtonDefaults.shapes()) {
            Icon(
                painter = painterResource(if (isGridMode) Res.drawable.ic_view_agenda else Res.drawable.ic_grid),
                contentDescription = stringResource(
                    if (isGridMode) Res.string.home_switch_to_list_description else Res.string.home_switch_to_grid_description,
                ),
            )
        }
        IconButton(onClick = onSortClick, shapes = IconButtonDefaults.shapes()) {
            Icon(
                painter = painterResource(Res.drawable.ic_swap_vert),
                contentDescription = stringResource(Res.string.home_sort_description),
            )
        }
    }
}
