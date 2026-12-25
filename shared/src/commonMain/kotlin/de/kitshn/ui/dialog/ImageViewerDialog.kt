package de.kitshn.ui.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import de.kitshn.ui.modifier.loadingPlaceHolder
import de.kitshn.ui.state.translateState

private const val MIN_SCALE = 1f
private const val DOUBLE_TAP_SCALE = 2.5f
private const val MAX_SCALE = 5f
private const val SCROLL_ZOOM_FACTOR = 1.15f

@Composable
fun ImageViewerDialog(
    model: Any?,
    contentDescription: String?,
    title: String = "",
    topAppBarActions: @Composable RowScope.() -> Unit = {},
    onDismiss: () -> Unit
) {
    val modelKey = (model as? ImageRequest)?.data ?: model

    var imageLoadingState by remember(modelKey) {
        mutableStateOf<AsyncImagePainter.State>(
            AsyncImagePainter.State.Loading(null)
        )
    }

    var scale by remember(modelKey) { mutableFloatStateOf(MIN_SCALE) }
    var offset by remember(modelKey) { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(
        targetOffset: Offset,
        targetScale: Float,
        viewportSize: IntSize = containerSize
    ): Offset {
        if (targetScale <= MIN_SCALE || viewportSize.width <= 0 || viewportSize.height <= 0) {
            return Offset.Zero
        }

        val intrinsicSize = (imageLoadingState as? AsyncImagePainter.State.Success)
            ?.painter
            ?.intrinsicSize
            ?.takeIf { it.isSpecified && it.width > 0f && it.height > 0f }

        val fittedWidth: Float
        val fittedHeight: Float
        if (intrinsicSize != null) {
            val fitScale = minOf(
                viewportSize.width / intrinsicSize.width,
                viewportSize.height / intrinsicSize.height
            )
            fittedWidth = intrinsicSize.width * fitScale
            fittedHeight = intrinsicSize.height * fitScale
        } else {
            fittedWidth = viewportSize.width.toFloat()
            fittedHeight = viewportSize.height.toFloat()
        }

        val maxX = ((fittedWidth * targetScale - viewportSize.width) / 2f).coerceAtLeast(0f)
        val maxY = ((fittedHeight * targetScale - viewportSize.height) / 2f).coerceAtLeast(0f)

        return Offset(
            x = targetOffset.x.coerceIn(-maxX, maxX),
            y = targetOffset.y.coerceIn(-maxY, maxY)
        )
    }

    fun applyTransform(
        targetScale: Float,
        focalPoint: Offset,
        pan: Offset = Offset.Zero
    ) {
        val clampedScale = targetScale.coerceIn(MIN_SCALE, MAX_SCALE)
        if (clampedScale <= MIN_SCALE) {
            scale = MIN_SCALE
            offset = Offset.Zero
            return
        }

        val center = Offset(
            containerSize.width / 2f,
            containerSize.height / 2f
        )
        val scaleFactor = clampedScale / scale
        offset = clampOffset(
            targetOffset = offset * scaleFactor + (focalPoint - center) * (1f - scaleFactor) + pan,
            targetScale = clampedScale
        )
        scale = clampedScale
    }

    AdaptiveFullscreenDialog(
        onDismiss = onDismiss,
        forceFullscreen = true,
        title = {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        topAppBarActions = topAppBarActions
    ) { _, _, _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clipToBounds()
                .onSizeChanged { newSize ->
                    containerSize = newSize
                    offset = clampOffset(offset, scale, newSize)
                }
                .pointerInput(modelKey) {
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            if (imageLoadingState !is AsyncImagePainter.State.Success) {
                                return@detectTapGestures
                            }

                            if (scale > MIN_SCALE) {
                                applyTransform(MIN_SCALE, tapOffset)
                            } else {
                                applyTransform(DOUBLE_TAP_SCALE, tapOffset)
                            }
                        }
                    )
                }
                .pointerInput(modelKey) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        if (imageLoadingState !is AsyncImagePainter.State.Success) {
                            return@detectTransformGestures
                        }

                        applyTransform(scale * zoom, centroid, pan)
                    }
                }
                .pointerInput(modelKey) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (
                                event.type == PointerEventType.Scroll &&
                                imageLoadingState is AsyncImagePainter.State.Success
                            ) {
                                val change = event.changes.firstOrNull() ?: continue
                                val scrollY = change.scrollDelta.y
                                if (scrollY != 0f) {
                                    val zoomFactor = if (scrollY < 0f) {
                                        SCROLL_ZOOM_FACTOR
                                    } else {
                                        1f / SCROLL_ZOOM_FACTOR
                                    }
                                    applyTransform(scale * zoomFactor, change.position)
                                    change.consume()
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (model == null || imageLoadingState is AsyncImagePainter.State.Error) {
                Icon(
                    imageVector = Icons.Rounded.BrokenImage,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(48.dp)
                )
            } else {
                AsyncImage(
                    model = model,
                    onState = {
                        imageLoadingState = it
                    },
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .loadingPlaceHolder(
                            loadingState = imageLoadingState.translateState(),
                            shape = RectangleShape
                        )
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }
        }
    }
}
