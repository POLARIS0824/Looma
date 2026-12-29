package com.example.looma.core.ui.notecard

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.ui.LocalNavAnimatedContentScope

val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

@Composable
fun Modifier.sharedCardBounds(
    key: Any,
    isExpanded: Boolean = false,
    cardCornerRadius: Dp = 20.dp,
): Modifier {
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    if (LocalInspectionMode.current) return this
    var isVisible by remember(key, isExpanded) { mutableStateOf(isExpanded) }
    val visibilityModifier = if (isExpanded) {
        this
    } else {
        this.onVisibilityChanged(minFractionVisible = 0.001f) { visible ->
            isVisible = visible
        }
    }
    if (!isVisible) return visibilityModifier
    val animatedScope = LocalNavAnimatedContentScope.current
    val motion = MaterialTheme.motionScheme
    val cornerRadius by animatedScope.transition.animateDp(
        transitionSpec = {
            spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 1000f,
            )
        },
        label = "sharedCardCorner",
    ) { state ->
        val visible = state == EnterExitState.Visible
        if (isExpanded) {
            if (visible) 0.dp else cardCornerRadius
        } else {
            if (visible) cardCornerRadius else 0.dp
        }
    }
    val overlayClip = remember {
        object : SharedTransitionScope.OverlayClip {
            private val path = Path()
            override fun getClipPath(
                sharedContentState: SharedTransitionScope.SharedContentState,
                bounds: Rect,
                layoutDirection: LayoutDirection,
                density: Density,
            ): Path {
                path.rewind()
                val px = with(density) { cornerRadius.toPx() }
                path.addRoundRect(RoundRect(bounds, CornerRadius(px, px)))
                return path
            }
        }
    }
    val enterTransition = if (isExpanded) {
        fadeIn(motion.fastEffectsSpec())
    } else {
        fadeIn(motion.defaultEffectsSpec())
    }
    val exitTransition = if (isExpanded) {
        fadeOut(motion.defaultEffectsSpec())
    } else {
        fadeOut(motion.fastEffectsSpec())
    }
    val resizeMode = if (isExpanded) {
        SharedTransitionScope.ResizeMode.scaleToBounds(
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
        )
    } else {
        SharedTransitionScope.ResizeMode.RemeasureToBounds
    }
    return with(sharedScope) {
        visibilityModifier.sharedBounds(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = animatedScope,
            boundsTransform = { _, _ ->
                spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 1000f,
                )
            },
            enter = enterTransition,
            exit = exitTransition,
            resizeMode = resizeMode,
            zIndexInOverlay = if (isExpanded) 2f else 1f,
            clipInOverlayDuringTransition = overlayClip,
        )
    }
}
