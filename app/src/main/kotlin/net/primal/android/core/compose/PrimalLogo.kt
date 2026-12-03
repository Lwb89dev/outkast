package net.primal.android.core.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import com.librenostr.android.R
import net.primal.android.core.compose.icons.withPixelTheme

@Composable
fun PrimalLogo(modifier: Modifier = Modifier, showBackground: Boolean = false) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        Image(
            painter = painterResource(id = R.drawable.outkast_icon).withPixelTheme(),
            contentDescription = "OUTKAST",
        )
    }
}
