package net.primal.android.core.compose.fab

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librenostr.android.R
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.core.compose.icons.PrimalIcons
import net.primal.android.core.compose.icons.primaliconpack.Search
import net.primal.android.theme.AppTheme
import net.primal.android.theme.withPixelTheme

@Composable
fun SearchFloatingActionButton(onSearchClick: () -> Unit) {
    val buttonShape = CircleShape.withPixelTheme()
    FloatingActionButton(
        onClick = onSearchClick,
        modifier = Modifier
            .size(54.dp)
            .clip(buttonShape)
            .background(color = AppTheme.colorScheme.primary, shape = buttonShape),
        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
        containerColor = Color.Unspecified,
        content = {
            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = PrimalIcons.Search,
                contentDescription = stringResource(id = R.string.accessibility_new_post),
                tint = Color.White,
            )
        },
    )
}
