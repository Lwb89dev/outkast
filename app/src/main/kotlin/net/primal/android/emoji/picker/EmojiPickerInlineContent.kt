package net.primal.android.emoji.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librenostr.android.R
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.model.EmojiPack
import net.primal.android.theme.AppTheme

private const val INLINE_PANEL_MAX_HEIGHT_DP = 330
private const val INLINE_GRID_HEIGHT_DP = 188

/**
 * The composer's tabbed emoji panel, shown above the toolbar like the GIF panel:
 * a search bar at the top, ordered provider tabs (Traditional, OUTKAST, Your packs, Nostr),
 * optional sub-pack filter pills, a categorized grid, and a shortcut into Settings to create
 * or manage packs.
 */
@Composable
fun EmojiPickerInlineContent(
    viewModel: EmojiPickerViewModel,
    onDismiss: () -> Unit,
    onUnicodeEmojiSelected: (String) -> Unit,
    onCustomEmojiSelected: (CustomEmoji) -> Unit,
    onManagePacks: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(viewModel) {
        viewModel.setEvent(EmojiPickerUiEvent.PickerShown(initialTab = EmojiProviderTab.Outkast))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = INLINE_PANEL_MAX_HEIGHT_DP.dp)
            .shadow(18.dp, RoundedCornerShape(22.dp))
            .background(AppTheme.colorScheme.surfaceVariant, RoundedCornerShape(22.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EmojiSearchBar(
                modifier = Modifier.weight(1f),
                query = state.searchQuery,
                activeTab = state.selectedTab,
                onQueryChange = { viewModel.setEvent(EmojiPickerUiEvent.UpdateSearchQuery(it)) },
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(id = R.string.emoji_picker_close),
                    tint = AppTheme.colorScheme.onSurface,
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        EmojiProviderTabsRow(
            selectedTab = state.selectedTab,
            userPackCount = state.userPacks.size,
            onTabSelected = { viewModel.setEvent(EmojiPickerUiEvent.SelectTab(it)) },
        )
        if (state.subPackOptions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            EmojiSubPackChips(
                packs = state.subPackOptions,
                selectedAddress = state.selectedSubPackAddress,
                onSelectAddress = { viewModel.setEvent(EmojiPickerUiEvent.SelectSubPack(it)) },
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        EmojiTabContent(
            state = state,
            onUnicodeEmojiSelected = onUnicodeEmojiSelected,
            onCustomEmojiSelected = onCustomEmojiSelected,
            onEvent = viewModel::setEvent,
            onManagePacks = onManagePacks,
            modifier = Modifier
                .weight(weight = 1f, fill = false)
                .fillMaxWidth()
                .height(INLINE_GRID_HEIGHT_DP.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onManagePacks) {
                Text(text = stringResource(id = R.string.emoji_picker_manage_packs))
            }
        }
    }
}

/** A pack's title, or the label of the account's loose emoji (which have no pack and no title). */
@Composable
fun EmojiPack.displayTitle(): String = title.ifBlank { stringResource(id = R.string.emoji_picker_my_emoji) }
