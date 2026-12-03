package net.primal.android.notes.feed.grid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.librenostr.android.R
import net.primal.android.core.activity.LocalPrimalTheme
import net.primal.android.core.compose.InfiniteLottieAnimation
import net.primal.android.core.compose.PrimalImage
import net.primal.android.core.compose.attachment.model.isMediaUri
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.core.compose.icons.PrimalIcons
import net.primal.android.core.compose.icons.primaliconpack.MediaGalleryFilled
import net.primal.android.core.compose.icons.primaliconpack.MediaVideoFilled
import net.primal.android.events.ui.findNearestOrNull
import net.primal.android.notes.feed.model.FeedPostUi
import net.primal.android.theme.AppTheme
import net.primal.domain.links.EventUriType

@Composable
fun MediaGridItem(
    modifier: Modifier = Modifier,
    item: FeedPostUi,
    maxWidthPx: Int,
) {
    // A note's first link is not always its picture (a web page can be linked before the photo), and
    // a relay-served media grid keeps any note that has a picture or a video somewhere in it.
    val mediaAttachments = item.uris.filter { it.isMediaUri() }
    val firstAttachment = mediaAttachments.firstOrNull() ?: item.uris.firstOrNull()
    val hasMultipleMediaAttachments = mediaAttachments.size > 1
    val cdnResource = firstAttachment?.variants.findNearestOrNull(maxWidthPx = maxWidthPx)
    val animationRawResId = when (LocalPrimalTheme.current.isDarkTheme) {
        true -> R.raw.primal_loader_generic_square_dark
        false -> R.raw.primal_loader_generic_square_light
    }
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopEnd,
    ) {
        PrimalImage(
            modifier = Modifier.fillMaxSize(),
            imageModifier = Modifier.fillMaxSize(),
            model = ImageRequest.Builder(LocalContext.current)
                .data(cdnResource?.mediaUrl ?: firstAttachment?.thumbnailUrl ?: firstAttachment?.url)
                .crossfade(true)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .build(),
            contentScale = ContentScale.Crop,
            loading = {
                InfiniteLottieAnimation(resId = animationRawResId)
            },
        )
        when {
            hasMultipleMediaAttachments -> {
                Icon(
                    modifier = Modifier
                        .padding(top = 4.dp, end = 4.dp)
                        .shadow(elevation = 4.dp, shape = AppTheme.shapes.extraSmall),
                    imageVector = PrimalIcons.MediaGalleryFilled,
                    tint = Color.Unspecified,
                    contentDescription = null,
                )
            }

            firstAttachment?.type == EventUriType.Video -> {
                Icon(
                    modifier = Modifier
                        .padding(top = 4.dp, end = 4.dp)
                        .shadow(elevation = 4.dp, shape = AppTheme.shapes.extraSmall),
                    imageVector = PrimalIcons.MediaVideoFilled,
                    tint = Color.Unspecified,
                    contentDescription = null,
                )
            }
        }
    }
}
