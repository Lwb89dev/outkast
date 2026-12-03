package net.primal.android.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import net.primal.android.theme.colors.ExtraColorScheme
import net.primal.android.theme.colors.ExtraColorSchemeProvider
import net.primal.android.theme.colors.LocalExtraColors
import net.primal.android.theme.domain.PrimalTheme

private val LocalPixelTheme = compositionLocalOf { false }

@ReadOnlyComposable
@Composable
fun defaultPrimalTheme(): PrimalTheme {
    return findThemeOrDefault(isDark = isSystemInDarkTheme())
}

fun findThemeOrDefault(isDark: Boolean): PrimalTheme {
    return if (isDark) PrimalTheme.OutkastDark else PrimalTheme.OutkastLight
}

@Composable
fun PrimalTheme(primalTheme: PrimalTheme, content: @Composable () -> Unit) {
    ExtraColorSchemeProvider(extraColorScheme = primalTheme.extraColorScheme) {
        CompositionLocalProvider(LocalPixelTheme provides primalTheme.isPixelTheme) {
            MaterialTheme(
                colorScheme = primalTheme.colorScheme,
                shapes = primalTheme.shapes,
                typography = primalTheme.typography,
                content = content,
            )
        }
    }
}

object AppTheme {

    val isPixelTheme: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalPixelTheme.current

    val colorScheme: ColorScheme
        @Composable
        get() = MaterialTheme.colorScheme

    val extraColorScheme: ExtraColorScheme
        @Composable
        get() = LocalExtraColors.current

    val typography: Typography
        @Composable
        get() = MaterialTheme.typography

    val shapes: Shapes
        @Composable
        get() = MaterialTheme.shapes

    val outkastTokens: OutkastTokens
        @Composable
        get() = rememberOutkastTokens()
}
