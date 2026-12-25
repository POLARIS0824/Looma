package com.example.looma.desktop

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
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
        val safeWidth = widthDp.coerceAtLeast(MinWindowWidthDp)
        val safeHeight = heightDp.coerceAtLeast(MinWindowHeightDp)
        dataStore.edit { prefs ->
            prefs[KeyWidthDp] = safeWidth
            prefs[KeyHeightDp] = safeHeight
            prefs[KeyMaximized] = maximized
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
