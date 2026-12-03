package net.primal.android.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.LayoutDirection

val PrimalShapes = Shapes(
    extraSmall = ShapeDefaults.ExtraSmall,
    small = ShapeDefaults.Small,
    medium = ShapeDefaults.Medium,
    large = ShapeDefaults.Large,
    extraLarge = ShapeDefaults.ExtraLarge,
)

val PixelShapes = Shapes(
    extraSmall = PrimalShapes.extraSmall.pixelated(),
    small = PrimalShapes.small.pixelated(),
    medium = PrimalShapes.medium.pixelated(),
    large = PrimalShapes.large.pixelated(),
    extraLarge = PrimalShapes.extraLarge.pixelated(),
)

internal fun CornerBasedShape.pixelated(): CornerBasedShape = PixelCornerShape(this)

@Composable
@ReadOnlyComposable
internal fun CornerBasedShape.withPixelTheme(): CornerBasedShape = if (AppTheme.isPixelTheme) pixelated() else this

private data class PixelCornerShape(
    private val corners: CornerBasedShape,
) : CornerBasedShape(corners.topStart, corners.topEnd, corners.bottomEnd, corners.bottomStart) {

    override fun createOutline(
        size: Size,
        topStart: Float,
        topEnd: Float,
        bottomEnd: Float,
        bottomStart: Float,
        layoutDirection: LayoutDirection,
    ): Outline {
        val isLtr = layoutDirection == LayoutDirection.Ltr
        val topLeft = if (isLtr) topStart else topEnd
        val topRight = if (isLtr) topEnd else topStart
        val bottomRight = if (isLtr) bottomEnd else bottomStart
        val bottomLeft = if (isLtr) bottomStart else bottomEnd

        return Outline.Generic(
            Path().apply {
                moveTo(topLeft, 0f)
                stepCorner(size.width - topRight, 0f, topRight, 1f, 0f)
                stepCorner(size.width, size.height - bottomRight, bottomRight, 0f, 1f)
                stepCorner(bottomLeft, size.height, bottomLeft, -1f, 0f)
                stepCorner(0f, topLeft, topLeft, 0f, -1f)
                close()
            },
        )
    }

    override fun copy(
        topStart: CornerSize,
        topEnd: CornerSize,
        bottomEnd: CornerSize,
        bottomStart: CornerSize,
    ): CornerBasedShape = corners.copy(topStart, topEnd, bottomEnd, bottomStart).pixelated()
}

private fun Path.stepCorner(x: Float, y: Float, radius: Float, dx: Float, dy: Float) {
    fun step(along: Float, inward: Float) {
        lineTo(x + radius * (along * dx - inward * dy), y + radius * (along * dy + inward * dx))
    }
    step(0f, 0f)
    step(0.5f, 0f)
    step(0.5f, 0.2f)
    step(0.8f, 0.2f)
    step(0.8f, 0.5f)
    step(1f, 0.5f)
    step(1f, 1f)
}
