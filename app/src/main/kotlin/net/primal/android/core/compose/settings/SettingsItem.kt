package net.primal.android.core.compose.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.theme.AppTheme

@Composable
fun SettingsItem(
    headlineText: String,
    modifier: Modifier = Modifier,
    supportText: String? = null,
    leadingIcon: ImageVector? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    colors: ListItemColors = ListItemDefaults.colors(
        containerColor = AppTheme.colorScheme.surfaceVariant,
    ),
) {
    ListItem(
        modifier = modifier.clickable(
            enabled = enabled && onClick != null,
            onClick = { onClick?.invoke() },
        ),
        headlineContent = {
            Text(
                modifier = Modifier.padding(bottom = 4.dp),
                text = headlineText,
                style = AppTheme.typography.bodyLarge,
                color = if (enabled) {
                    AppTheme.colorScheme.onSurface
                } else {
                    AppTheme.extraColorScheme.onSurfaceVariantAlt3
                },
            )
        },
        leadingContent = leadingIcon?.let { icon ->
            {
                Icon(
                    modifier = Modifier
                        .size(28.dp)
                        .padding(vertical = 2.dp),
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) {
                        AppTheme.colorScheme.primary
                    } else {
                        AppTheme.extraColorScheme.onSurfaceVariantAlt3
                    },
                )
            }
        },
        supportingContent = if (supportText != null) {
            {
                Text(
                    modifier = Modifier.padding(top = 4.dp),
                    text = supportText,
                    style = AppTheme.typography.bodySmall,
                    // extraColorScheme.onSurfaceVariantAlt1 is tuned per theme specifically for
                    // this kind of muted text; a flat alpha over the plain onSurface color instead
                    // made the description unreadable on both ends of the Pixel/Fire families —
                    // too dark to see on their dark variants, too light to see on their light ones.
                    color = if (enabled) {
                        AppTheme.extraColorScheme.onSurfaceVariantAlt1
                    } else {
                        AppTheme.extraColorScheme.onSurfaceVariantAlt4
                    },
                )
            }
        } else {
            null
        },
        trailingContent = trailingContent,
        colors = colors,
    )
}
