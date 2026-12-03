package net.primal.android.theme.domain

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import com.librenostr.android.R
import net.primal.android.theme.PixelShapes
import net.primal.android.theme.PixelTypography
import net.primal.android.theme.PrimalShapes
import net.primal.android.theme.PrimalTypography
import net.primal.android.theme.colors.ExtraColorScheme
import net.primal.android.theme.colors.outkastDarkColorScheme
import net.primal.android.theme.colors.outkastDarkExtraColorScheme
import net.primal.android.theme.colors.outkastLightColorScheme
import net.primal.android.theme.colors.outkastLightExtraColorScheme

enum class PrimalTheme(
    val themeName: String,
    val colorScheme: ColorScheme,
    val extraColorScheme: ExtraColorScheme,
    val isDarkTheme: Boolean,
    val logoId: Int,
    @StringRes val displayNameRes: Int,
    val typography: Typography = PrimalTypography,
    val shapes: Shapes = PrimalShapes,
    val isPixelTheme: Boolean = false,
) {
    OutkastDark(
        themeName = "outkast-dark",
        colorScheme = outkastDarkColorScheme,
        extraColorScheme = outkastDarkExtraColorScheme,
        isDarkTheme = true,
        logoId = R.drawable.outkast_icon_monochrome,
        displayNameRes = R.string.settings_appearance_theme_outkast_dark,
    ),

    OutkastLight(
        themeName = "outkast-light",
        colorScheme = outkastLightColorScheme,
        extraColorScheme = outkastLightExtraColorScheme,
        isDarkTheme = false,
        logoId = R.drawable.outkast_icon_monochrome,
        displayNameRes = R.string.settings_appearance_theme_outkast_light,
    ),

    OutkastPixelDark(
        themeName = "outkast-pixel-dark",
        colorScheme = outkastDarkColorScheme,
        extraColorScheme = outkastDarkExtraColorScheme,
        isDarkTheme = true,
        logoId = R.drawable.outkast_icon_monochrome,
        displayNameRes = R.string.settings_appearance_theme_pixel_dark,
        typography = PixelTypography,
        shapes = PixelShapes,
        isPixelTheme = true,
    ),

    OutkastPixelLight(
        themeName = "outkast-pixel-light",
        colorScheme = outkastLightColorScheme,
        extraColorScheme = outkastLightExtraColorScheme,
        isDarkTheme = false,
        logoId = R.drawable.outkast_icon_monochrome,
        displayNameRes = R.string.settings_appearance_theme_pixel_light,
        typography = PixelTypography,
        shapes = PixelShapes,
        isPixelTheme = true,
    ),
    ;

    val inverse: PrimalTheme
        get() = when (this) {
            OutkastDark -> OutkastLight
            OutkastLight -> OutkastDark
            OutkastPixelDark -> OutkastPixelLight
            OutkastPixelLight -> OutkastPixelDark
        }

    companion object {
        fun valueOf(themeName: String): PrimalTheme? {
            return when (themeName) {
                // Preserve every value written by earlier LibreNostr releases.
                "sunset", "midnight", "midnight-relay", "dark-pixel", "dark-green-pixel", "fire" -> OutkastDark
                "sunrise", "ice", "ice-relay", "light-pixel", "green-pixel", "fire-light" -> OutkastLight
                else -> enumValues<PrimalTheme>().find { it.themeName == themeName }
            }
        }
    }
}
