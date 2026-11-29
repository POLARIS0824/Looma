package com.example.looma.ui.components

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.navigation3.ui.LocalNavAnimatedContentScope

val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

fun noteSharedBoundsKey(vaultId: String, relativePath: String): String =
    "note-card:$vaultId:$relativePath"

@Composable
fun Modifier.noteSharedBounds(key: String): Modifier {
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    if (LocalInspectionMode.current) return this
    val animatedScope = LocalNavAnimatedContentScope.current
    val motion = MaterialTheme.motionScheme
    return with(sharedScope) {
        this@noteSharedBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = animatedScope,
            boundsTransform = { _, _ -> motion.defaultSpatialSpec() },
        )
    }
}
