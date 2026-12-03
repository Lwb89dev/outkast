package net.primal.android.core.compose.icons

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import net.primal.android.theme.AppTheme

@Composable
fun rememberIconPainter(imageVector: ImageVector): Painter = rememberVectorPainter(imageVector).withPixelTheme()

@Composable
fun Painter.withPixelTheme(enabled: Boolean = AppTheme.isPixelTheme): Painter =
    if (enabled) remember(this) { PixelArtPainter(this) } else this

/**
 * Draws the original asset on a logical pixel grid and scales it with nearest-neighbor sampling.
 * The cached image is untinted so the caller can still animate color and opacity.
 */
private class PixelArtPainter(private val source: Painter) : Painter() {
    override val intrinsicSize: Size get() = source.intrinsicSize

    private var image: ImageBitmap? = null
    private var imageDirection: LayoutDirection? = null
    private var alpha = 1f
    private var colorFilter: ColorFilter? = null

    override fun applyAlpha(alpha: Float): Boolean {
        this.alpha = alpha
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        this.colorFilter = colorFilter
        return true
    }

    override fun DrawScope.onDraw() {
        val pixelSize = 1.5.dp.toPx()
        val width = (size.width / pixelSize).roundToInt().coerceAtLeast(1)
        val height = (size.height / pixelSize).roundToInt().coerceAtLeast(1)
        val cached = image
        val bitmap = if (cached != null && cached.width == width && cached.height == height &&
            imageDirection == layoutDirection
        ) {
            cached
        } else {
            ImageBitmap(width, height).also { bitmap ->
                CanvasDrawScope().draw(
                    density = this,
                    layoutDirection = layoutDirection,
                    canvas = Canvas(bitmap),
                    size = Size(width.toFloat(), height.toFloat()),
                ) {
                    with(source) { draw(size) }
                }
                image = bitmap
                imageDirection = layoutDirection
            }
        }

        drawImage(
            image = bitmap,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            alpha = alpha,
            colorFilter = colorFilter,
            filterQuality = FilterQuality.None,
        )
    }
}
