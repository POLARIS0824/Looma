package com.example.looma.desktop

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import java.awt.Dimension
import java.awt.GraphicsConfiguration
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.Window
import java.beans.PropertyChangeListener
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

const val MinWindowWidthDp = 720f
const val MinWindowHeightDp = 520f
const val DefaultWindowWidthDp = 1200f
const val DefaultWindowHeightDp = 800f
const val MinZoomScale = 0.75f
const val MaxZoomScale = 2.0f
const val ZoomStep = 0.1f
const val DefaultZoomScale = 1.0f

data class ScreenBounds(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

data class DesktopWindowStateData(
    val widthDp: Float = DefaultWindowWidthDp,
    val heightDp: Float = DefaultWindowHeightDp,
    val xDp: Float? = null,
    val yDp: Float? = null,
    val maximized: Boolean = false,
    val zoomScale: Float = DefaultZoomScale,
)

fun coerceZoomScale(scale: Float): Float {
    val clamped = scale.coerceIn(MinZoomScale, MaxZoomScale)
    return (clamped * 100f).roundToInt() / 100f
}

fun zoomInScale(current: Float): Float = coerceZoomScale(current + ZoomStep)

fun zoomOutScale(current: Float): Float = coerceZoomScale(current - ZoomStep)

fun currentScreenWorkAreas(): List<ScreenBounds> {
    if (GraphicsEnvironment.isHeadless()) return emptyList()
    return runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.mapNotNull { device ->
            workAreaFor(device.defaultConfiguration)
        }
    }.getOrDefault(emptyList())
}

fun currentWindowWorkArea(window: Window): ScreenBounds? {
    if (GraphicsEnvironment.isHeadless()) return null
    return runCatching {
        window.graphicsConfiguration?.let(::workAreaFor)
            ?: currentScreenWorkAreas().firstOrNull()
    }.getOrNull()
}

private fun workAreaFor(config: GraphicsConfiguration): ScreenBounds? {
    val bounds = config.bounds
    val insets = runCatching { Toolkit.getDefaultToolkit().getScreenInsets(config) }.getOrNull()
    val left = insets?.left ?: 0
    val right = insets?.right ?: 0
    val top = insets?.top ?: 0
    val bottom = insets?.bottom ?: 0
    val width = bounds.width - left - right
    val height = bounds.height - top - bottom
    if (width <= 0 || height <= 0) return null
    return ScreenBounds(
        x = (bounds.x + left).toFloat(),
        y = (bounds.y + top).toFloat(),
        width = width.toFloat(),
        height = height.toFloat(),
    )
}

fun clampWindowState(
    data: DesktopWindowStateData,
    screens: List<ScreenBounds>,
): DesktopWindowStateData {
    val baseWidth = data.widthDp.takeIf { it.isFinite() }?.coerceAtLeast(MinWindowWidthDp) ?: DefaultWindowWidthDp
    val baseHeight = data.heightDp.takeIf { it.isFinite() }?.coerceAtLeast(MinWindowHeightDp) ?: DefaultWindowHeightDp
    if (screens.isEmpty()) {
        return data.copy(
            widthDp = baseWidth,
            heightDp = baseHeight,
        )
    }

    val savedX = data.xDp?.takeIf { it.isFinite() }
    val savedY = data.yDp?.takeIf { it.isFinite() }
    if (savedX == null || savedY == null) {
        val primary = screens.first()
        return data.copy(
            widthDp = clampDimension(baseWidth, MinWindowWidthDp, primary.width),
            heightDp = clampDimension(baseHeight, MinWindowHeightDp, primary.height),
            xDp = null,
            yDp = null,
        )
    }

    val target = screens
        .map { screen -> screen to intersectionArea(savedX, savedY, baseWidth, baseHeight, screen) }
        .filter { (_, area) -> area > 0f }
        .maxByOrNull { (_, area) -> area }
        ?.first

    if (target == null) {
        val primary = screens.first()
        return data.copy(
            widthDp = clampDimension(baseWidth, MinWindowWidthDp, primary.width),
            heightDp = clampDimension(baseHeight, MinWindowHeightDp, primary.height),
            xDp = null,
            yDp = null,
        )
    }

    val clampedWidth = clampDimension(baseWidth, MinWindowWidthDp, target.width)
    val clampedHeight = clampDimension(baseHeight, MinWindowHeightDp, target.height)
    val maxX = target.x + target.width - clampedWidth
    val maxY = target.y + target.height - clampedHeight
    return data.copy(
        widthDp = clampedWidth,
        heightDp = clampedHeight,
        xDp = savedX.coerceIn(target.x, maxX),
        yDp = savedY.coerceIn(target.y, maxY),
    )
}

fun computeMinimumWindowSize(
    zoomScale: Float,
    workArea: ScreenBounds?,
): Dimension {
    val safeScale = coerceZoomScale(zoomScale)
    val desiredWidth = (MinWindowWidthDp * safeScale).roundToInt().coerceAtLeast(1)
    val desiredHeight = (MinWindowHeightDp * safeScale).roundToInt().coerceAtLeast(1)
    if (workArea == null) {
        return Dimension(desiredWidth, desiredHeight)
    }
    val maxWidth = workArea.width.roundToInt().coerceAtLeast(1)
    val maxHeight = workArea.height.roundToInt().coerceAtLeast(1)
    return Dimension(
        desiredWidth.coerceAtMost(maxWidth),
        desiredHeight.coerceAtMost(maxHeight),
    )
}

internal const val WindowGraphicsConfigurationProperty = "graphicsConfiguration"

internal fun registerGraphicsConfigurationMinimumSizeListener(
    addListener: (String, PropertyChangeListener) -> Unit,
    removeListener: (String, PropertyChangeListener) -> Unit,
    zoomScaleProvider: () -> Float,
    workAreaProvider: () -> ScreenBounds?,
    applyMinimumSize: (Dimension) -> Unit,
): () -> Unit {
    val listener = PropertyChangeListener {
        applyMinimumSize(
            computeMinimumWindowSize(
                zoomScale = zoomScaleProvider(),
                workArea = workAreaProvider(),
            ),
        )
    }
    addListener(WindowGraphicsConfigurationProperty, listener)
    return {
        removeListener(WindowGraphicsConfigurationProperty, listener)
    }
}

internal fun installWindowMinimumSizeListener(
    window: Window,
    zoomScaleProvider: () -> Float,
    workAreaProvider: (Window) -> ScreenBounds? = ::currentWindowWorkArea,
): () -> Unit = registerGraphicsConfigurationMinimumSizeListener(
    addListener = window::addPropertyChangeListener,
    removeListener = window::removePropertyChangeListener,
    zoomScaleProvider = zoomScaleProvider,
    workAreaProvider = { workAreaProvider(window) },
    applyMinimumSize = { window.minimumSize = it },
)

private fun clampDimension(value: Float, minDp: Float, maxAvailable: Float): Float {
    val safeMax = maxAvailable.coerceAtLeast(1f)
    val safeMin = min(minDp, safeMax)
    return value.coerceIn(safeMin, safeMax)
}

private fun intersectionArea(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    screen: ScreenBounds,
): Float {
    val overlapWidth = min(x + width, screen.x + screen.width) - max(x, screen.x)
    val overlapHeight = min(y + height, screen.y + screen.height) - max(y, screen.y)
    return if (overlapWidth > 0f && overlapHeight > 0f) overlapWidth * overlapHeight else 0f
}

class DesktopWindowPreferences(
    private val dataStore: DataStore<Preferences>,
) {
    val state: Flow<DesktopWindowStateData> = dataStore.data.map(::fromPreferences)

    suspend fun readInitial(): DesktopWindowStateData = state.first()

    suspend fun saveBounds(
        widthDp: Float,
        heightDp: Float,
        xDp: Float?,
        yDp: Float?,
        maximized: Boolean,
    ) {
        if (maximized) {
            dataStore.edit { prefs ->
                prefs[KeyMaximized] = true
            }
            return
        }
        val safeWidth = widthDp.takeIf { it.isFinite() }?.coerceAtLeast(MinWindowWidthDp) ?: DefaultWindowWidthDp
        val safeHeight = heightDp.takeIf { it.isFinite() }?.coerceAtLeast(MinWindowHeightDp) ?: DefaultWindowHeightDp
        dataStore.edit { prefs ->
            prefs[KeyWidthDp] = safeWidth
            prefs[KeyHeightDp] = safeHeight
            prefs[KeyMaximized] = false
            if (xDp != null && yDp != null && xDp.isFinite() && yDp.isFinite()) {
                prefs[KeyXDp] = xDp
                prefs[KeyYDp] = yDp
            }
        }
    }

    suspend fun saveZoomScale(scale: Float) {
        val coerced = coerceZoomScale(scale)
        dataStore.edit { prefs ->
            prefs[KeyZoomScale] = coerced
        }
    }

    private fun fromPreferences(prefs: Preferences): DesktopWindowStateData {
        val width = (prefs[KeyWidthDp] ?: DefaultWindowWidthDp).coerceAtLeast(MinWindowWidthDp)
        val height = (prefs[KeyHeightDp] ?: DefaultWindowHeightDp).coerceAtLeast(MinWindowHeightDp)
        val x = prefs[KeyXDp]?.takeIf { it.isFinite() }
        val y = prefs[KeyYDp]?.takeIf { it.isFinite() }
        val maximized = prefs[KeyMaximized] ?: false
        val zoom = coerceZoomScale(prefs[KeyZoomScale] ?: DefaultZoomScale)
        return DesktopWindowStateData(
            widthDp = width,
            heightDp = height,
            xDp = x,
            yDp = y,
            maximized = maximized,
            zoomScale = zoom,
        )
    }

    private companion object {
        val KeyWidthDp = floatPreferencesKey("window_width_dp")
        val KeyHeightDp = floatPreferencesKey("window_height_dp")
        val KeyXDp = floatPreferencesKey("window_x_dp")
        val KeyYDp = floatPreferencesKey("window_y_dp")
        val KeyMaximized = booleanPreferencesKey("window_maximized")
        val KeyZoomScale = floatPreferencesKey("window_zoom_scale")
    }
}
