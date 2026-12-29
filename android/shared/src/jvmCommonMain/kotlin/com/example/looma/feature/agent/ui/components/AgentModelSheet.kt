package com.example.looma.feature.agent.ui.components

import org.jetbrains.compose.resources.StringResource

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.agent_effort_always_on
import com.example.looma.shared.resources.agent_effort_high
import com.example.looma.shared.resources.agent_effort_hint
import com.example.looma.shared.resources.agent_effort_low
import com.example.looma.shared.resources.agent_effort_medium
import com.example.looma.shared.resources.agent_effort_off
import com.example.looma.shared.resources.agent_effort_on
import com.example.looma.shared.resources.agent_effort_title
import com.example.looma.shared.resources.agent_effort_unsupported
import com.example.looma.shared.resources.agent_manage_models
import com.example.looma.shared.resources.agent_model_description
import com.example.looma.shared.resources.agent_model_description_local
import com.example.looma.shared.resources.agent_model_sheet_title
import com.example.looma.shared.resources.agent_models_empty
import com.example.looma.shared.resources.dialog_cancel
import com.example.looma.shared.resources.ic_arrow_back
import com.example.looma.shared.resources.ic_chevron_right
import com.example.looma.shared.resources.ic_close
import com.example.looma.shared.resources.models_imported_name
import com.example.looma.shared.resources.models_on_device_label
import com.example.looma.shared.resources.nav_back
import com.example.looma.core.ui.theme.LoomaTokens
import com.example.looma.feature.agent.domain.AgentModelLabel
import com.example.looma.feature.agent.domain.AgentModelOption
import com.example.looma.feature.agent.domain.AgentModelSelection
import com.example.looma.feature.agent.domain.ThinkingEffort
import com.example.looma.feature.agent.ui.providers.labelRes
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class ModelSheetPage { Model, Effort }

private val WheelItemHeight = 56.dp
private const val WheelVisibleItems = 3
private val EffortTrackHeight = 56.dp

private val ConsumeRemainingVerticalScroll = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        Offset(0f, available.y)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        Velocity(0f, available.y)
}

private fun AgentModelOption.matches(selection: AgentModelSelection?): Boolean =
    selection != null && selection.connectionId == connectionId && selection.modelId == modelId

private fun effortLabelRes(effort: ThinkingEffort): StringResource = when (effort) {
    ThinkingEffort.OFF -> Res.string.agent_effort_off
    ThinkingEffort.LOW -> Res.string.agent_effort_low
    ThinkingEffort.MEDIUM -> Res.string.agent_effort_medium
    ThinkingEffort.HIGH -> Res.string.agent_effort_high
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentModelSheet(
    models: List<AgentModelOption>,
    selection: AgentModelSelection?,
    onSelect: (AgentModelOption) -> Unit,
    onEffort: (ThinkingEffort) -> Unit,
    onManageProviders: () -> Unit,
    onDismiss: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var page by rememberSaveable { mutableStateOf(ModelSheetPage.Model) }
    LaunchedEffect(selection?.efforts) {
        if (page == ModelSheetPage.Effort && (selection == null || selection.efforts.size < 2)) {
            page = ModelSheetPage.Model
        }
    }
    val isEffort = page == ModelSheetPage.Effort
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LoomaTokens.colors.sheet,
        dragHandle = null,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !isEffort),
    ) {
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = isEffort,
        ) { page = ModelSheetPage.Model }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        ) {
            IconButton(
                onClick = { if (isEffort) page = ModelSheetPage.Model else onDismiss() },
                modifier = Modifier.align(Alignment.CenterStart),
                shapes = IconButtonDefaults.shapes(),
            ) {
                SwapIcon(
                    iconRes = if (isEffort) Res.drawable.ic_arrow_back else Res.drawable.ic_close,
                    contentDescription = stringResource(if (isEffort) Res.string.nav_back else Res.string.dialog_cancel),
                )
            }
            SwapText(
                text = stringResource(
                    if (isEffort) Res.string.agent_effort_title else Res.string.agent_model_sheet_title,
                ),
                modifier = Modifier.align(Alignment.Center).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
        }
        AnimatedContent(
            targetState = page,
            modifier = Modifier.clipToBounds(),
            transitionSpec = {
                val direction = if (targetState == ModelSheetPage.Effort) 1 else -1
                (slideInHorizontally(motion.defaultSpatialSpec()) { direction * it / 5 } + fadeIn(motion.fastEffectsSpec()))
                    .togetherWith(
                        slideOutHorizontally(motion.defaultSpatialSpec()) { -direction * it / 5 } +
                            fadeOut(motion.fastEffectsSpec()),
                    )
                    .using(SizeTransform(clip = true) { _, _ -> motion.defaultSpatialSpec() })
            },
            label = "agentModelSheetPage",
        ) { current ->
            when (current) {
                ModelSheetPage.Model -> ModelPage(
                    models = models,
                    selection = selection,
                    onSelect = onSelect,
                    onOpenEffort = { page = ModelSheetPage.Effort },
                    onManageProviders = onManageProviders,
                )
                ModelSheetPage.Effort -> EffortPage(selection = selection, onEffort = onEffort)
            }
        }
    }
}

@Composable
private fun ModelPage(
    models: List<AgentModelOption>,
    selection: AgentModelSelection?,
    onSelect: (AgentModelOption) -> Unit,
    onOpenEffort: () -> Unit,
    onManageProviders: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
    ) {
        if (models.isEmpty()) {
            Text(
                stringResource(Res.string.agent_models_empty),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ModelWheel(models = models, selection = selection, onSelect = onSelect, onOpenEffort = onOpenEffort)
            if (selection != null) {
                Text(
                    text = if (selection.isLocal) {
                        stringResource(Res.string.agent_model_description_local)
                    } else {
                        stringResource(Res.string.agent_model_description, selection.connectionName)
                    },
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        FilledTonalButton(
            onClick = onManageProviders,
            modifier = Modifier.padding(top = 16.dp).align(Alignment.CenterHorizontally),
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(stringResource(Res.string.agent_manage_models))
        }
    }
}

@Composable
private fun ModelWheel(
    models: List<AgentModelOption>,
    selection: AgentModelSelection?,
    onSelect: (AgentModelOption) -> Unit,
    onOpenEffort: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val scope = rememberCoroutineScope()
    val selected = models.indexOfFirst { it.matches(selection) }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected)
    val centered by remember(listState) { derivedStateOf { listState.centeredIndex() } }
    val select by rememberUpdatedState(onSelect)
    val currentModels by rememberUpdatedState(models)
    val currentSelection by rememberUpdatedState(selection)
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.centeredIndex() }
            .filter { !it.first }
            .map { it.second }
            .distinctUntilChanged()
            .collect { index ->
                val option = currentModels.getOrNull(index) ?: return@collect
                if (!option.matches(currentSelection)) select(option)
            }
    }
    LaunchedEffect(selected) {
        if (!listState.isScrollInProgress && listState.centeredIndex() != selected) {
            listState.animateScrollToItem(selected)
        }
    }
    Box(Modifier.fillMaxWidth().height(WheelItemHeight * WheelVisibleItems), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth().height(WheelItemHeight)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(ConsumeRemainingVerticalScroll),
            contentPadding = PaddingValues(vertical = WheelItemHeight * (WheelVisibleItems / 2)),
            flingBehavior = rememberSnapFlingBehavior(listState),
        ) {
            itemsIndexed(models, key = { _, model -> model.key }) { index, model ->
                val isCentered = index == centered
                val labelColor by animateColorAsState(
                    targetValue = if (isCentered) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = motion.fastEffectsSpec(),
                    label = "modelWheelLabelColor",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(WheelItemHeight)
                        .graphicsLayer {
                            val info = listState.layoutInfo
                            val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return@graphicsLayer
                            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                            val distance = ((item.offset + item.size / 2f - center) / item.size).coerceIn(-2f, 2f)
                            val amount = abs(distance)
                            scaleX = 1f - 0.1f * amount
                            scaleY = 1f - 0.1f * amount
                            alpha = 1f - 0.4f * amount
                            rotationX = -18f * distance
                        }
                        .clip(CircleShape)
                        .clickable(enabled = !isCentered) { scope.launch { listState.animateScrollToItem(index) } }
                        .padding(start = 20.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = when (val label = model.displayLabel) {
                                AgentModelLabel.OnDevice -> stringResource(Res.string.models_on_device_label)
                                AgentModelLabel.ImportedModel -> stringResource(Res.string.models_imported_name)
                                is AgentModelLabel.Text -> label.value
                            },
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.titleMedium,
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val preset = model.preset
                        Text(
                            text = if (model.isLocal || preset == null) {
                                stringResource(Res.string.models_on_device_label)
                            } else {
                                stringResource(preset.labelRes())
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (isCentered && model.matches(selection) && selection != null) {
                        if (selection.efforts.size > 1) {
                            EffortMeterButton(
                                efforts = selection.efforts,
                                current = selection.effort,
                                onClick = onOpenEffort,
                            )
                        } else if (selection.effort != ThinkingEffort.OFF) {
                            Text(
                                text = stringResource(Res.string.agent_effort_always_on),
                                modifier = Modifier.padding(horizontal = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListState.centeredIndex(): Int {
    val info = layoutInfo
    val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index
        ?: firstVisibleItemIndex
}

@Composable
private fun EffortMeterButton(efforts: List<ThinkingEffort>, current: ThinkingEffort, onClick: () -> Unit) {
    val motion = MaterialTheme.motionScheme
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = stringResource(Res.string.agent_effort_title), onClick = onClick)
            .padding(start = 10.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            efforts.forEach { effort ->
                val active = effort == current
                val height by animateDpAsState(if (active) 12.dp else 4.dp, motion.fastSpatialSpec(), label = "effortDot")
                Box(
                    Modifier.size(width = 4.dp, height = height).background(
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    ),
                )
            }
        }
        Text(
            text = stringResource(effortLabelRes(current)),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_right),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EffortPage(selection: AgentModelSelection?, onEffort: (ThinkingEffort) -> Unit) {
    val efforts = selection?.efforts.orEmpty()
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (selection == null || efforts.size < 2) {
            Text(
                stringResource(Res.string.agent_effort_unsupported),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val label = if (efforts.size == 2 && selection.effort != ThinkingEffort.OFF) {
            stringResource(Res.string.agent_effort_on)
        } else {
            stringResource(effortLabelRes(selection.effort))
        }
        SwapText(
            text = label,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        if (efforts.size == 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                efforts.forEachIndexed { index, effort ->
                    val optionLabel = if (effort == ThinkingEffort.OFF) {
                        stringResource(Res.string.agent_effort_off)
                    } else {
                        stringResource(Res.string.agent_effort_on)
                    }
                    FilledTonalToggleButton(
                        checked = selection.effort == effort,
                        onCheckedChange = { if (it) onEffort(effort) },
                        shapes = if (index == 0) {
                            ButtonGroupDefaults.connectedLeadingButtonShapes()
                        } else {
                            ButtonGroupDefaults.connectedTrailingButtonShapes()
                        },
                        modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                    ) {
                        Text(optionLabel, maxLines = 1)
                    }
                }
            }
        } else {
            val initialIndex = efforts.indexOf(selection.effort).coerceAtLeast(0).toFloat()
            val sliderState = remember(efforts) {
                SliderState(
                    value = initialIndex,
                    steps = efforts.size - 2,
                    trackRange = 0f..(efforts.size - 1).toFloat(),
                )
            }
            LaunchedEffect(selection.effort) {
                val index = efforts.indexOf(selection.effort).coerceAtLeast(0).toFloat()
                if (sliderState.value != index) sliderState.value = index
            }
            val interaction = remember { MutableInteractionSource() }
            val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            val fillColor = MaterialTheme.colorScheme.primary
            val onFillColor = MaterialTheme.colorScheme.onPrimary
            val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
            Slider(
                state = sliderState,
                onValueChange = { value ->
                    sliderState.value = value
                    efforts.getOrNull(value.roundToInt())?.let(onEffort)
                },
                modifier = Modifier.fillMaxWidth().semantics { stateDescription = label },
                interactionSource = interaction,
                thumb = { Box(Modifier.size(1.dp)) },
                track = { state ->
                    val count = efforts.size
                    val fraction = (state.value / (count - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                    Canvas(
                        Modifier
                            .fillMaxWidth()
                            .height(EffortTrackHeight)
                            .clip(CircleShape),
                    ) {
                        val radius = size.height / 2f
                        drawRoundRect(
                            color = trackColor,
                            cornerRadius = CornerRadius(radius, radius),
                        )
                        val fillWidth = (size.height + (size.width - size.height) * fraction)
                            .coerceIn(size.height, size.width)
                        drawRoundRect(
                            color = fillColor,
                            size = Size(fillWidth, size.height),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                        val barX = (fillWidth - 14.dp.toPx()).coerceIn(radius, size.width - 14.dp.toPx())
                        val barHalf = 11.dp.toPx()
                        drawLine(
                            color = onFillColor,
                            start = Offset(barX, size.height / 2f - barHalf),
                            end = Offset(barX, size.height / 2f + barHalf),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        val dotRadius = 2.5.dp.toPx()
                        val stepSpan = (size.width - size.height) / (count - 1).coerceAtLeast(1)
                        for (i in 0 until count) {
                            val cx = radius + stepSpan * i
                            if (abs(cx - barX) > 10.dp.toPx()) {
                                drawCircle(
                                    color = if (cx < fillWidth) onFillColor else dotColor,
                                    radius = dotRadius,
                                    center = Offset(cx, size.height / 2f),
                                )
                            }
                        }
                    }
                },
            )
        }
        Text(
            stringResource(Res.string.agent_effort_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
