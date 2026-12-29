@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.example.looma.feature.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarScrollBehavior
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_avatar_description
import com.example.looma.shared.resources.home_avatar_letter
import com.example.looma.shared.resources.home_menu_description
import com.example.looma.shared.resources.ic_menu
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.core.ui.theme.searchBarColors

@Composable
internal fun HomeRootTopBar(
    searchBarState: SearchBarState,
    inputField: @Composable () -> Unit,
    scrollBehavior: SearchBarScrollBehavior,
    onMenuClick: () -> Unit,
    onAvatarClick: () -> Unit,
) {
    val pageColor = LoomaTokens.colors.page
    AppBarWithSearch(
        state = searchBarState,
        modifier = Modifier.background(pageColor),
        scrollBehavior = scrollBehavior,
        colors = SearchBarDefaults.appBarWithSearchColors(
            searchBarColors = searchBarColors(),
            scrolledSearchBarContainerColor = LoomaTokens.colors.searchField,
            appBarContainerColor = pageColor,
            scrolledAppBarContainerColor = pageColor,
            appBarNavigationIconColor = MaterialTheme.colorScheme.onSurface,
            appBarActionIconColor = MaterialTheme.colorScheme.onSurface,
        ),
        inputField = inputField,
        navigationIcon = {
            IconButton(
                onClick = onMenuClick,
                modifier = Modifier.graphicsLayer { alpha = 1f - searchBarState.progress },
                shapes = IconButtonDefaults.shapes(),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_menu),
                    contentDescription = stringResource(Res.string.home_menu_description),
                )
            }
        },
        actions = {
            HomeAvatarButton(
                onClick = onAvatarClick,
                modifier = Modifier
                    .graphicsLayer { alpha = 1f - searchBarState.progress }
                    .padding(start = 8.dp, end = 8.dp),
            )
        },
    )
}

@Composable
private fun HomeAvatarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val avatarDescription = stringResource(Res.string.home_avatar_description)
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(40.dp)
            .semantics { contentDescription = avatarDescription },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(Res.string.home_avatar_letter),
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
        }
    }
}
