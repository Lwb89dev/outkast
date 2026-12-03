package net.primal.android.profile.details.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import com.librenostr.android.R
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.profile.details.MEDIA_TAB_INDEX
import net.primal.android.profile.details.NOTES_TAB_INDEX
import net.primal.android.profile.details.READS_TAB_INDEX
import net.primal.android.profile.details.REPLIES_TAB_INDEX
import net.primal.android.theme.AppTheme
import net.primal.android.core.compose.icons.OutkastNavigationIcons

internal const val PROFILE_TAB_COUNT = 4

@Composable
fun ProfileTabs(
    selectedTabIndex: Int,
    onNotesCountClick: () -> Unit,
    onRepliesCountClick: () -> Unit,
    onReadsCountClick: () -> Unit,
    onMediaCountClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SecondaryTabRow(
        modifier = modifier,
        selectedTabIndex = selectedTabIndex,
        containerColor = AppTheme.colorScheme.surfaceVariant,
        divider = { },
        indicator = {
            TabRowDefaults.SecondaryIndicator(
                modifier = Modifier.tabIndicatorOffset(selectedTabIndex),
                height = 4.dp,
                color = AppTheme.colorScheme.tertiary,
            )
        },
    ) {
        CustomTab(
            modifier = Modifier.fillMaxWidth(),
            selected = selectedTabIndex == NOTES_TAB_INDEX,
            onClick = onNotesCountClick,
            icon = OutkastNavigationIcons.Notes,
            label = stringResource(id = R.string.profile_notes_stat),
        )

        CustomTab(
            modifier = Modifier.fillMaxWidth(),
            selected = selectedTabIndex == REPLIES_TAB_INDEX,
            onClick = onRepliesCountClick,
            icon = OutkastNavigationIcons.Replies,
            label = stringResource(id = R.string.profile_replies_stat),
        )

        CustomTab(
            selected = selectedTabIndex == READS_TAB_INDEX,
            onClick = onReadsCountClick,
            icon = OutkastNavigationIcons.Reads,
            label = stringResource(id = R.string.profile_reads_stat),
        )

        CustomTab(
            selected = selectedTabIndex == MEDIA_TAB_INDEX,
            onClick = onMediaCountClick,
            icon = OutkastNavigationIcons.Media,
            label = stringResource(id = R.string.profile_media_stat),
        )
    }
}

@Composable
private fun CustomTab(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    Tab(
        modifier = modifier,
        selected = selected,
        onClick = onClick,
        selectedContentColor = Color.Unspecified,
        content = {
            Column(
                modifier = Modifier.padding(vertical = 7.dp),
            ) {
                Icon(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 1.dp).size(20.dp),
                    imageVector = icon,
                    contentDescription = label,
                    tint = AppTheme.colorScheme.onPrimary,
                )
                Text(
                    modifier = Modifier.fillMaxWidth(),
                    text = label,
                    style = AppTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = AppTheme.extraColorScheme.onSurfaceVariantAlt4,
                )
            }
        },
    )
}
