package com.example.looma.core.ui.markdown

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import coil3.compose.AsyncImage
import com.example.looma.shared.resources.Res
import com.example.looma.shared.resources.ic_retry
import com.example.looma.shared.resources.markdown_image
import com.example.looma.shared.resources.markdown_image_retry
import com.example.looma.core.model.ImageSize
import com.example.looma.core.model.ImageSource
import com.example.looma.core.model.splitImageSize
import com.example.looma.core.ui.components.rememberDelayedVisibility
import com.example.looma.core.ui.image.rememberImageRequest
import com.mikepenz.markdown.compose.LocalReferenceLinkHandler
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.elements.ImageAltTooltip
import com.mikepenz.markdown.model.ImageData
import com.mikepenz.markdown.model.ImageTransformer
import com.mikepenz.markdown.model.ImageWidth
import com.mikepenz.markdown.model.PlaceholderConfig
import com.mikepenz.markdown.utils.resolveImageAlt
import com.mikepenz.markdown.utils.resolveImageLink
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.intellij.markdown.ast.getTextInNode

// 处理块级图片、Wiki 嵌入图片尺寸语法（|width / |widthxheight）、行内图片及加载状态

fun interface ImageSourceResolver {
    fun resolve(link: String, retry: Boolean): ImageSource?

    companion object {
        val None = ImageSourceResolver { _, _ -> null }
    }
}

val LocalImageSourceResolver = staticCompositionLocalOf { ImageSourceResolver.None }

@Composable
internal fun MarkdownImage(model: MarkdownComponentModel, modifier: Modifier = Modifier) {
    val link = model.node.resolveImageLink(model.content, LocalReferenceLinkHandler.current) ?: return
    val (target, linkSize) = splitImageSize(link)
    val (label, altSize) = splitImageSize(model.node.resolveImageAlt(model.content).orEmpty())
    val embed = model.node.getTextInNode(model.content)
    val wikiSize = if (embed.startsWith("![[") && embed.endsWith("]]")) {
        splitImageSize(embed.substring(3, embed.length - 2)).second
    } else {
        null
    }
    val size = altSize ?: wikiSize ?: linkSize
    val reference = if (size != null) "$target|${size.suffix}" else target
    val alt = label.takeIf { it.isNotBlank() }
    var attempt by remember(reference, LocalImageSourceResolver.current) { mutableStateOf(0) }
    val resolution = rememberImageSource(reference, attempt)
    ImageAltTooltip(alt) {
        when (resolution) {
            ImageResolution.Pending -> ImagePlaceholder(placeholderFrameModifier(size))
            ImageResolution.Missing -> ImageFailure(placeholderFrameModifier(size)) { attempt++ }
            is ImageResolution.Found -> key(attempt) {
                val imageSize = resolution.source.size ?: size
                val request = rememberImageRequest(resolution.source, reload = attempt > 0)
                val scale = imageSize.imageContentScale()
                var loadState by remember(request) { mutableStateOf<ImageLoadState>(ImageLoadState.Loading) }
                val aspect = resolution.aspectRatio ?: (loadState as? ImageLoadState.Success)?.aspectRatio
                Box(
                    modifier = imageFrameModifier(imageSize, aspect),
                    propagateMinConstraints = true,
                ) {
                    if (loadState !is ImageLoadState.Error) {
                        AsyncImage(
                            model = request,
                            contentDescription = alt,
                            contentScale = scale,
                            modifier = modifier,
                            onSuccess = { result ->
                                val image = result.result.image
                                val ratio = if (image.width > 0 && image.height > 0) {
                                    image.width.toFloat() / image.height
                                } else {
                                    null
                                }
                                loadState = ImageLoadState.Success(ratio)
                            },
                            onError = { loadState = ImageLoadState.Error },
                        )
                    }
                    when (loadState) {
                        ImageLoadState.Loading -> ImagePlaceholder(
                            if (aspect == null) placeholderFrameModifier(imageSize) else Modifier,
                        )
                        ImageLoadState.Error -> ImageFailure(
                            if (aspect == null) placeholderFrameModifier(imageSize) else Modifier.fillMaxSize(),
                        ) { attempt++ }
                        is ImageLoadState.Success -> Unit
                    }
                }
            }
        }
    }
}

internal object InlineMarkdownImageTransformer : ImageTransformer {
    @Composable
    override fun transform(link: String): ImageData? = null

    override fun placeholderConfig(
        link: String,
        density: Density,
        containerSize: Size,
        imageWidth: ImageWidth,
        imageSize: Size,
        imageSizeChanged: ((String, Size) -> Unit)?,
    ): PlaceholderConfig = PlaceholderConfig(Size(20f, 20f))
}

@Composable
internal fun InlineMarkdownImage(link: String) {
    var attempt by remember(link, LocalImageSourceResolver.current) { mutableStateOf(0) }
    val resolution = rememberImageSource(link, attempt, readAspectRatio = false)
    key(link, attempt, resolution) {
        var failed by remember { mutableStateOf(false) }
        when {
            failed || resolution == ImageResolution.Missing -> ImageFailure(Modifier.fillMaxSize()) { attempt++ }
            resolution is ImageResolution.Found -> AsyncImage(
                model = rememberImageRequest(resolution.source, reload = attempt > 0),
                modifier = Modifier.fillMaxSize(),
                contentDescription = stringResource(Res.string.markdown_image),
                onError = { failed = true },
            )
            else -> ImagePlaceholder(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun rememberImageSource(link: String, attempt: Int, readAspectRatio: Boolean = true): ImageResolution {
    val resolver = LocalImageSourceResolver.current
    var resolved by remember(link, resolver, readAspectRatio, attempt) {
        mutableStateOf<ImageResolution>(ImageResolution.Pending)
    }
    LaunchedEffect(link, resolver, readAspectRatio, attempt) {
        resolved = withContext(Dispatchers.IO) {
            val source = resolver.resolve(link, retry = attempt > 0)
                ?: return@withContext ImageResolution.Missing
            ImageResolution.Found(source, if (readAspectRatio) source.aspectRatio() else null)
        }
    }
    return resolved
}

private fun ImageSource.aspectRatio(): Float? = when (this) {
    is ImageSource.Local -> runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val rotation = when (bounds.outMimeType) {
            "image/jpeg", "image/webp", "image/heic", "image/heif" ->
                runCatching { ExifInterface(path).rotationDegrees }.getOrDefault(0)
            else -> 0
        }
        if (rotation % 180 == 0) bounds.outWidth.toFloat() / bounds.outHeight
        else bounds.outHeight.toFloat() / bounds.outWidth
    }.getOrNull()
    is ImageSource.Remote -> null
}

private sealed interface ImageResolution {
    data object Pending : ImageResolution
    data object Missing : ImageResolution
    data class Found(val source: ImageSource, val aspectRatio: Float?) : ImageResolution
}

private sealed interface ImageLoadState {
    data object Loading : ImageLoadState
    data object Error : ImageLoadState
    data class Success(val aspectRatio: Float?) : ImageLoadState
}

@Composable
private fun ImageFailure(modifier: Modifier, onRetry: () -> Unit) {
    val retry = stringResource(Res.string.markdown_image_retry)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Layout(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onRetry),
        content = {
            Text(retry, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Icon(painterResource(Res.drawable.ic_retry), contentDescription = retry, tint = color)
        },
    ) { measurables, constraints ->
        val showText = constraints.maxWidth >= 64.dp.roundToPx() && constraints.maxHeight >= 32.dp.roundToPx()
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeable = measurables[if (showText) 0 else 1].measure(childConstraints)
        val width = constraints.constrainWidth(placeable.width)
        val height = constraints.constrainHeight(placeable.height)
        layout(width, height) {
            placeable.placeRelative(
                x = (width - placeable.width) / 2,
                y = (height - placeable.height) / 2,
            )
        }
    }
}

@Composable
private fun ImagePlaceholder(modifier: Modifier) {
    val alpha = animateFloatAsState(
        targetValue = if (rememberDelayedVisibility(active = true)) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "image-placeholder",
    )
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha.value }
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

private fun imageFrameModifier(size: ImageSize?, aspectRatio: Float?): Modifier = Modifier.layout { measurable, constraints ->
    val limits = Constraints.fitPrioritizingWidth(
        minWidth = constraints.minWidth,
        maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else MaxImageDimension.roundToPx(),
        minHeight = constraints.minHeight,
        maxHeight = MaxImageDimension.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight),
    )
    val width = size?.width?.dp?.roundToPx()?.let(limits::constrainWidth)
    val height = size?.height?.dp?.roundToPx()?.let(limits::constrainHeight)
    val frame = when {
        width != null && height != null -> Constraints.fixed(width, height)
        aspectRatio != null -> {
            val ratio = aspectRatio.toDouble()
            val preferredWidth = width?.toDouble() ?: height?.times(ratio) ?: limits.maxWidth.toDouble()
            val fittedWidth = minOf(preferredWidth, limits.maxWidth.toDouble(), limits.maxHeight * ratio)
            Constraints.fixed(
                limits.constrainWidth(fittedWidth.roundToInt().coerceAtLeast(1)),
                limits.constrainHeight((fittedWidth / ratio).roundToInt().coerceAtLeast(1)),
            )
        }
        else -> limits.copy(
            minWidth = width ?: if (height == null) limits.maxWidth else limits.minWidth,
            maxWidth = width ?: limits.maxWidth,
            minHeight = height ?: limits.minHeight,
            maxHeight = height ?: limits.maxHeight,
        )
    }
    val placeable = measurable.measure(frame)
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

private fun placeholderFrameModifier(size: ImageSize?): Modifier = imageFrameModifier(size, 4f / 3f)

private val MaxImageDimension = 2048.dp

private fun ImageSize?.imageContentScale(): ContentScale =
    if (this?.width != null && height != null) ContentScale.FillBounds else ContentScale.Fit
