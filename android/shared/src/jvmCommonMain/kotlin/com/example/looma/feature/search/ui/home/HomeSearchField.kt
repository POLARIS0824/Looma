package com.example.looma.feature.search.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_clear_search_description
import com.example.looma.shared.resources.home_close_search_description
import com.example.looma.shared.resources.home_search_placeholder
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_close
import com.example.looma.core.ui.theme.searchInputFieldColors
import kotlinx.coroutines.launch

@Stable
class HomeSearchInputState(
    val field: TextFieldState,
) {
    var keyboardDismissRequest by mutableIntStateOf(0)
        private set

    fun submit(bar: SearchBarState, onSearchSubmit: () -> Unit) {
        onSearchSubmit()
        if (bar.currentValue == SearchBarValue.Expanded) keyboardDismissRequest++
    }
}

@Composable
fun rememberHomeSearchInputState(initialQuery: String = ""): HomeSearchInputState {
    val field = rememberTextFieldState(initialText = initialQuery)
    return remember(field) { HomeSearchInputState(field) }
}

@Composable
fun HomeSearchField(
    vaultName: String,
    bar: SearchBarState,
    input: HomeSearchInputState,
    onSearchSubmit: () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val textFieldState = input.field
    val expanded = bar.currentValue == SearchBarValue.Expanded
    val scope = rememberCoroutineScope()
    val keyboard by rememberUpdatedState(LocalSoftwareKeyboardController.current)
    SearchBarDefaults.InputField(
        textFieldState = textFieldState,
        searchBarState = bar,
        modifier = modifier.fillMaxWidth().testTag("home_search_field"),
        colors = searchInputFieldColors(),
        textStyle = MaterialTheme.typography.bodyLarge,
        onSearch = { input.submit(bar, onSearchSubmit) },
        placeholder = {
            Text(
                text = stringResource(Res.string.home_search_placeholder, vaultName),
                modifier = Modifier.clearAndSetSemantics {},
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        },
        leadingIcon = {
            AnimatedVisibility(
                visible = expanded,
                enter = searchIconEnter(Alignment.Start),
                exit = searchIconExit(Alignment.Start),
            ) {
                IconButton(
                    onClick = {
                        keyboard?.hide()
                        scope.launch { bar.animateToCollapsed() }
                    },
                    modifier = Modifier.testTag("home_search_close"),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_arrow_back),
                        contentDescription = stringResource(Res.string.home_close_search_description),
                    )
                }
            }
        },
        trailingIcon = {
            val hasText by remember(textFieldState) {
                derivedStateOf { textFieldState.text.isNotEmpty() }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(
                    visible = !expanded,
                    enter = searchIconEnter(Alignment.End),
                    exit = searchIconExit(Alignment.End),
                ) {
                    trailing()
                }
                AnimatedVisibility(
                    visible = expanded && hasText,
                    enter = searchIconEnter(Alignment.End),
                    exit = searchIconExit(Alignment.End),
                ) {
                    IconButton(
                        onClick = { textFieldState.setTextAndPlaceCursorAtEnd("") },
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_close),
                            contentDescription = stringResource(Res.string.home_clear_search_description),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun searchIconEnter(align: Alignment.Horizontal): EnterTransition {
    val motion = MaterialTheme.motionScheme
    return fadeIn(motion.fastEffectsSpec()) +
        expandHorizontally(expandFrom = align, animationSpec = motion.fastSpatialSpec())
}

@Composable
private fun searchIconExit(align: Alignment.Horizontal): ExitTransition {
    val motion = MaterialTheme.motionScheme
    return fadeOut(motion.fastEffectsSpec()) +
        shrinkHorizontally(shrinkTowards = align, animationSpec = motion.fastSpatialSpec())
}
