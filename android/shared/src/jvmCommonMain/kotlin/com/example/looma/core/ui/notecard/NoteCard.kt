package com.example.looma.core.ui.notecard

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.home_empty_note
import com.example.looma.shared.resources.home_select_note_label
import com.example.looma.core.model.ImageSource
import com.example.looma.core.ui.image.rememberImageRequest
import com.example.looma.core.ui.markdown.MarkdownDensity
import com.example.looma.core.ui.markdown.MarkdownPreview
import com.example.looma.core.ui.theme.LoomaPreviewTypography
import com.example.looma.core.ui.theme.LoomaTokens

@Immutable
data class NoteCardColors(
    val container: Color,
    val title: Color,
    val body: Color,
) {
    val icon: Color get() = body
    val selectedCheck: Color get() = body
}

@Composable
fun noteCardColors(isSelected: Boolean): NoteCardColors {
    val scheme = MaterialTheme.colorScheme
    val colors = LoomaTokens.colors
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val container by animateColorAsState(
        targetValue = if (isSelected) scheme.secondaryContainer else colors.card,
        animationSpec = spec,
        label = "cardContainer",
    )
    val title by animateColorAsState(
        targetValue = if (isSelected) scheme.onSecondaryContainer else scheme.onSurface,
        animationSpec = spec,
        label = "cardTitle",
    )
    val body by animateColorAsState(
        targetValue = if (isSelected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        animationSpec = spec,
        label = "cardBody",
    )
    return NoteCardColors(
        container = container,
        title = title,
        body = body,
    )
}

private val LocalAnimatedCardContainerColor = staticCompositionLocalOf<State<Color>?> { null }

@Composable
fun NoteCard(
    title: AnnotatedString,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onCtrlClick: (() -> Unit)? = null,
    onShiftClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    coverPath: String? = null,
    titleMaxLines: Int = 2,
    tags: List<AnnotatedString> = emptyList(),
    tagMaxLines: Int = 1,
    body: @Composable ColumnScope.(NoteCardColors) -> Unit,
) {
    val selectLabel = stringResource(Res.string.home_select_note_label)
    val scheme = MaterialTheme.colorScheme
    val tokenColors = LoomaTokens.colors
    val targetContainer = if (isSelected) scheme.secondaryContainer else tokenColors.card
    val targetTitle = if (isSelected) scheme.onSecondaryContainer else scheme.onSurface
    val targetBody = if (isSelected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    val containerColorState = animateColorAsState(
        targetValue = targetContainer,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "cardContainer",
    )
    val targetColors = remember(targetContainer, targetTitle, targetBody) {
        NoteCardColors(
            container = targetContainer,
            title = targetTitle,
            body = targetBody,
        )
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics { selected = isSelected },
        shape = MaterialTheme.shapes.largeIncreased,
        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = targetTitle),
        border = if (isSelected) BorderStroke(2.dp, scheme.primary) else null,
    ) {
        val modifierClickModifier = if (onCtrlClick != null || onShiftClick != null) {
            Modifier.pointerInput(onCtrlClick, onShiftClick) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val mods = currentEvent.keyboardModifiers
                    val handled = when {
                        mods.isShiftPressed && onShiftClick != null -> {
                            onShiftClick()
                            true
                        }
                        (mods.isCtrlPressed || mods.isMetaPressed) && onCtrlClick != null -> {
                            onCtrlClick()
                            true
                        }
                        else -> false
                    }
                    if (handled) {
                        down.consume()
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                }
            }
        } else {
            Modifier
        }
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawRect(containerColorState.value) }
                .then(modifierClickModifier)
                .combinedClickable(
                    onClickLabel = onClickLabel,
                    onLongClickLabel = if (onLongClick != null) selectLabel else null,
                    onLongClick = onLongClick,
                    onClick = onClick,
                ),
        ) {
            coverPath?.let { path ->
                AsyncImage(
                    model = rememberImageRequest(ImageSource.Local(path)),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = targetTitle,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                CompositionLocalProvider(LocalAnimatedCardContainerColor provides containerColorState) {
                    body(targetColors)
                }
                if (tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tags.forEach { tag ->
                            NoteCardChip(tag, isSelected, maxLines = tagMaxLines)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FadedMarkdownPreview(
    markdown: String,
    bodyColor: Color,
    containerColor: Color,
    emptyTextStyle: TextStyle,
    modifier: Modifier = Modifier,
    previewTypography: LoomaPreviewTypography? = null,
    onSelectedContainer: Boolean = false,
) {
    if (markdown.isBlank()) {
        Text(
            text = stringResource(Res.string.home_empty_note),
            style = emptyTextStyle,
            color = bodyColor,
            modifier = modifier,
        )
    } else {
        val animatedContainer = LocalAnimatedCardContainerColor.current
        Box(
            modifier
                .clipToBounds()
                .drawWithCache {
                    val fadeColor = animatedContainer?.value ?: containerColor
                    val fadeBrush = Brush.verticalGradient(
                        0.72f to Color.Transparent,
                        1f to fadeColor,
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(fadeBrush)
                    }
                },
        ) {
            MarkdownPreview(
                markdown = markdown,
                density = MarkdownDensity.Compact,
                typography = previewTypography,
                textColor = bodyColor,
                onSelectedContainer = onSelectedContainer,
            )
        }
    }
}

@Composable
private fun NoteCardChip(label: AnnotatedString, onSelectedCard: Boolean, maxLines: Int) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (onSelectedCard) LoomaTokens.colors.card else LoomaTokens.colors.cardInset,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = LoomaTokens.type.cardMeta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
