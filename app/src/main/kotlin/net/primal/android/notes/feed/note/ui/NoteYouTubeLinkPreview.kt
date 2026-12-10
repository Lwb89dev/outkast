package net.primal.android.notes.feed.note.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.milliseconds
import net.primal.android.theme.AppTheme
import net.primal.domain.links.EventUriType

@Composable
fun NoteYouTubeLinkPreview(
    modifier: Modifier,
    url: String,
    title: String?,
    thumbnailUrl: String?,
    thumbnailImageSizeDp: DpSize,
    onClick: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val youTubeVideoId = url.extractYouTubeVideoId()

    Box(modifier = modifier) {
        var embeddedWebState by remember { mutableStateOf(EmbeddedWebPageState.Idle) }
        var previewSize by remember { mutableStateOf(DpSize(width = 0.dp, height = 0.dp)) }

        if (embeddedWebState == EmbeddedWebPageState.Ready || embeddedWebState == EmbeddedWebPageState.Initializing) {
            if (youTubeVideoId != null) {
                NoteEmbeddedWebPagePreview(
                    modifier = Modifier
                        .size(size = previewSize)
                        .clip(AppTheme.shapes.small),
                    url = "https://www.youtube.com/embed/$youTubeVideoId?autoplay=1&fs=1&iv_load_policy=3&loop=1",
                    fullScreenSupported = true,
                    state = embeddedWebState,
                    onPageLoaded = { embeddedWebState = EmbeddedWebPageState.Ready },
                    pageLoadedReadyDelayMillis = 400.milliseconds.inWholeMilliseconds,
                )
            }
        }

        if (embeddedWebState == EmbeddedWebPageState.Idle || embeddedWebState == EmbeddedWebPageState.Initializing) {
            NoteVideoLinkPreview(
                modifier = Modifier.onSizeChanged {
                    with(density) {
                        previewSize = DpSize(width = it.width.toDp(), height = it.height.toDp())
                    }
                },
                title = title,
                thumbnailUrl = thumbnailUrl,
                thumbnailImageSize = thumbnailImageSizeDp,
                type = EventUriType.YouTube,
                loading = embeddedWebState == EmbeddedWebPageState.Initializing,
                onClick = {
                    if (youTubeVideoId != null) {
                        embeddedWebState = EmbeddedWebPageState.Initializing
                    } else {
                        onClick?.invoke()
                    }
                },
            )
        }
    }
}

private val YOUTUBE_HOSTS = setOf(
    "youtube.com",
    "www.youtube.com",
    "m.youtube.com",
    "music.youtube.com",
    "youtu.be",
)

private val YOUTUBE_VIDEO_ID = Regex("^[a-zA-Z0-9_-]{11}$")

@Suppress("ReturnCount")
internal fun String.extractYouTubeVideoId(): String? {
    val uri = Uri.parse(this)
    val host = uri.host?.lowercase() ?: return null
    if (host !in YOUTUBE_HOSTS) return null
    val candidate = when {
        uri.path?.contains("/shorts/") == true || uri.path?.contains("/live/") == true -> uri.lastPathSegment
        host == "youtu.be" -> uri.pathSegments.firstOrNull()
        else -> uri.getQueryParameter("v")
    }
    return candidate?.takeIf { YOUTUBE_VIDEO_ID.matches(it) }
}
