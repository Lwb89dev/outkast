package net.primal.android.core.compose.fab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librenostr.android.R
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.theme.AppTheme
import net.primal.android.theme.withPixelTheme

@Composable
fun NewPostFloatingActionButton(onNewPostClick: () -> Unit) {
    val buttonShape = CircleShape.withPixelTheme()
    val tokens = AppTheme.outkastTokens
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(buttonShape)
            .background(
                brush = Brush.linearGradient(listOf(tokens.accent, tokens.accentSecondary)),
                shape = buttonShape,
            )
            .clickable(onClick = onNewPostClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            modifier = Modifier.size(25.dp),
            imageVector = Icons.Outlined.Add,
            contentDescription = stringResource(id = R.string.accessibility_new_post),
            tint = AppTheme.colorScheme.onPrimary,
        )
    }
}
