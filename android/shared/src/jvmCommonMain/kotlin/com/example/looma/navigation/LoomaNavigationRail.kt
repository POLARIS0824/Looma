package com.example.looma.navigation

import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.DrawableResource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalWideNavigationRail
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailState
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.app_name
import com.example.looma.shared.resources.drawer_agent
import com.example.looma.shared.resources.drawer_notes
import com.example.looma.shared.resources.drawer_settings
import com.example.looma.shared.resources.drawer_trash
import com.example.looma.shared.resources.ic_delete
import com.example.looma.shared.resources.ic_menu
import com.example.looma.shared.resources.ic_neurology
import com.example.looma.shared.resources.ic_note
import com.example.looma.shared.resources.ic_settings
import com.example.looma.shared.resources.nav_collapse_rail
import com.example.looma.shared.resources.nav_expand_rail
import com.example.looma.shared.resources.nav_rail_collapsed
import com.example.looma.shared.resources.nav_rail_expanded
import com.example.looma.core.ui.theme.LoomaTokens
import kotlinx.coroutines.launch

enum class LoomaDestination(
    val label: StringResource,
    val icon: DrawableResource,
) {
    Notes(Res.string.drawer_notes, Res.drawable.ic_note),
    Agent(Res.string.drawer_agent, Res.drawable.ic_neurology),
    Trash(Res.string.drawer_trash, Res.drawable.ic_delete),
    Settings(Res.string.drawer_settings, Res.drawable.ic_settings),
}

@Composable
fun LoomaNavigationRail(
    state: WideNavigationRailState,
    compact: Boolean,
    current: LoomaDestination?,
    vaultName: String,
    onSelect: (LoomaDestination) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val expanded = state.targetValue == WideNavigationRailValue.Expanded
    Row(modifier) {
        when {
            current == null -> Unit
            compact -> ModalWideNavigationRail(
                state = state,
                hideOnCollapse = true,
                header = { RailTitle(vaultName) },
            ) {
                RailItems(current = current, railExpanded = true, onSelect = onSelect)
            }

            else -> WideNavigationRail(
                state = state,
                header = { RailToggle(state = state, expanded = expanded, vaultName = vaultName) },
            ) {
                RailItems(current = current, railExpanded = expanded, onSelect = onSelect)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) { content() }
    }
}

@Composable
private fun RailItems(
    current: LoomaDestination,
    railExpanded: Boolean,
    onSelect: (LoomaDestination) -> Unit,
) {
    LoomaDestination.entries.forEach { destination ->
        WideNavigationRailItem(
            selected = destination == current,
            onClick = { onSelect(destination) },
            icon = { Icon(painter = painterResource(destination.icon), contentDescription = null) },
            label = { Text(stringResource(destination.label)) },
            railExpanded = railExpanded,
        )
    }
}

@Composable
private fun RailTitle(vaultName: String) {
    val appName = stringResource(Res.string.app_name)
    Column(
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = appName,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        if (vaultName.isNotBlank() && vaultName != appName) {
            Text(
                text = vaultName,
                style = LoomaTokens.type.cardMeta,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun RailToggle(state: WideNavigationRailState, expanded: Boolean, vaultName: String) {
    val scope = rememberCoroutineScope()
    val description = stringResource(
        if (expanded) Res.string.nav_collapse_rail else Res.string.nav_expand_rail,
    )
    val stateText = stringResource(
        if (expanded) Res.string.nav_rail_expanded else Res.string.nav_rail_collapsed,
    )
    Column {
        IconButton(
            onClick = { scope.launch { state.toggle() } },
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier
                .padding(start = 24.dp)
                .semantics { stateDescription = stateText },
        ) {
            Icon(painter = painterResource(Res.drawable.ic_menu), contentDescription = description)
        }
        if (expanded) RailTitle(vaultName)
    }
}
