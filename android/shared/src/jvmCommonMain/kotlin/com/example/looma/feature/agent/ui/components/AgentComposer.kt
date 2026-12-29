package com.example.looma.feature.agent.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.agent_choose_model
import com.example.looma.shared.resources.agent_input_placeholder
import com.example.looma.shared.resources.agent_length
import com.example.looma.shared.resources.agent_send
import com.example.looma.shared.resources.agent_stop
import com.example.looma.shared.resources.ic_arrow_up
import com.example.looma.shared.resources.ic_expand_more
import com.example.looma.shared.resources.ic_stop
import com.example.looma.core.ui.components.PageMaxWidth
import com.example.looma.core.ui.components.pageMargin
import com.example.looma.core.ui.theme.LoomaTokens

internal const val AgentQuestionLimit = 1000

@Composable
internal fun AgentComposer(
    input: TextFieldState,
    model: String,
    running: Boolean,
    busy: Boolean,
    sheetOpen: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    var focused by remember { mutableStateOf(false) }
    val expanded = focused || input.text.isNotEmpty() || sheetOpen
    val tooLong = input.text.length > AgentQuestionLimit
    val canSend = input.text.isNotBlank() && !tooLong && !running && !busy
    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = pageMargin(), vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = PageMaxWidth).fillMaxWidth(),
            color = LoomaTokens.colors.searchField,
            shape = MaterialTheme.shapes.largeIncreased,
        ) {
            Column(Modifier.padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        state = input,
                        modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                        placeholder = { Text(stringResource(Res.string.agent_input_placeholder)) },
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                        textStyle = MaterialTheme.typography.bodyLarge,
                        isError = tooLong,
                        supportingText = if (tooLong) {
                            { Text(stringResource(Res.string.agent_length)) }
                        } else {
                            null
                        },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            errorContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                            errorIndicatorColor = Color.Transparent,
                        ),
                    )
                    AnimatedVisibility(
                        visible = !expanded,
                        enter = expandHorizontally(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                        exit = shrinkHorizontally(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        SendButton(running = running, enabled = canSend, onSend = onSend, onStop = onStop)
                    }
                }
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.defaultEffectsSpec()),
                    exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.defaultEffectsSpec()),
                ) {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AgentModelChip(model = model, sheetOpen = sheetOpen, onModel = onModel)
                        Spacer(Modifier.weight(1f))
                        SendButton(running = running, enabled = canSend, onSend = onSend, onStop = onStop)
                    }
                }
            }
        }
    }
}

@Composable
private fun SendButton(running: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    FilledIconButton(
        onClick = if (running) onStop else onSend,
        enabled = running || enabled,
        shapes = IconButtonDefaults.shapes(),
    ) {
        SwapIcon(
            iconRes = if (running) Res.drawable.ic_stop else Res.drawable.ic_arrow_up,
            contentDescription = stringResource(if (running) Res.string.agent_stop else Res.string.agent_send),
        )
    }
}

@Composable
private fun AgentModelChip(model: String, sheetOpen: Boolean, onModel: () -> Unit) {
    val height = SplitButtonDefaults.ExtraSmallContainerHeight
    if (model.isBlank()) {
        FilledTonalButton(
            onClick = onModel,
            modifier = Modifier.height(height),
            shapes = ButtonDefaults.shapesFor(height),
            contentPadding = ButtonDefaults.contentPaddingFor(height),
        ) {
            Text(stringResource(Res.string.agent_choose_model))
        }
        return
    }
    SplitButtonLayout(
        leadingButton = {
            SplitButtonDefaults.TonalLeadingButton(
                onClick = onModel,
                modifier = Modifier.height(height),
                shapes = SplitButtonDefaults.leadingButtonShapesFor(height),
                contentPadding = SplitButtonDefaults.leadingButtonContentPaddingFor(height),
            ) {
                SwapText(model)
            }
        },
        trailingButton = {
            SplitButtonDefaults.TonalTrailingButton(
                checked = sheetOpen,
                onCheckedChange = { onModel() },
                modifier = Modifier.height(height),
                shapes = SplitButtonDefaults.trailingButtonShapesFor(height),
                contentPadding = SplitButtonDefaults.trailingButtonContentPaddingFor(height),
            ) {
                androidx.compose.material3.Icon(
                    painter = painterResource(Res.drawable.ic_expand_more),
                    contentDescription = stringResource(Res.string.agent_choose_model),
                    modifier = Modifier.size(SplitButtonDefaults.trailingButtonIconSizeFor(height)),
                )
            }
        },
    )
}
