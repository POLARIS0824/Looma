package com.example.looma.core.ui.image

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.LocalPlatformContext
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Precision
import com.example.looma.core.model.ImageSource
import java.io.File

@Composable
fun rememberImageRequest(source: ImageSource, reload: Boolean = false): ImageRequest =
    rememberImageRequest(LocalPlatformContext.current, source, reload)

@Composable
fun rememberImageRequest(
    context: PlatformContext,
    source: ImageSource,
    reload: Boolean = false,
): ImageRequest = remember(context, source, reload) {
    ImageRequest.Builder(context)
        .data(source.coilModel())
        .apply {
            if (reload) {
                memoryCachePolicy(CachePolicy.WRITE_ONLY)
                diskCachePolicy(CachePolicy.WRITE_ONLY)
            }
        }
        .build()
}

fun createImageLoader(context: PlatformContext): ImageLoader =
    ImageLoader.Builder(context)
        .precision(Precision.INEXACT)
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("image_cache"))
                .build()
        }
        .build()

private fun ImageSource.coilModel(): Any = when (this) {
    is ImageSource.Local -> File(path)
    is ImageSource.Remote -> url
}
