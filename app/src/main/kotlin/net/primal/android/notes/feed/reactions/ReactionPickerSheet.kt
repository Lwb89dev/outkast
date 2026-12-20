package net.primal.android.notes.feed.reactions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.librenostr.android.R
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.picker.EmojiPickerUiEvent
import net.primal.android.emoji.picker.EmojiPickerViewModel
import net.primal.android.emoji.picker.EmojiProviderTab
import net.primal.android.emoji.picker.EmojiProviderTabsRow
import net.primal.android.emoji.picker.EmojiSearchBar
import net.primal.android.emoji.picker.EmojiSubPackChips
import net.primal.android.emoji.picker.EmojiTabContent
import net.primal.android.theme.AppTheme

/** What a heart gets replaced by in one tap, before opening the whole emoji list. */
internal val QUICK_REACTIONS = listOf("❤️", "👍", "😂", "🔥", "😮", "😢")

private const val PICKER_HEIGHT_DP = 340

/**
 * The sheet a long press on a note's heart opens: a few common reactions in one row, and under them
 * the unified tabbed emoji picker with search across Traditional Unicode emoji, OUTKAST built-in
 * packs, the account's NIP-30 packs, and live Nostr relay packs.
 *
 * A standard emoji is handed to [onEmojiSelected] as the reaction's own text (NIP-25 sends the
 * emoji itself as the content of the reaction event); a custom one goes to [onCustomEmojiSelected],
 * which sends `:shortcode:` with the `emoji` tag (NIP-30). Either way the sheet closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReactionPickerSheet(
    onDismissRequest: () -> Unit,
    onEmojiSelected: (String) -> Unit,
    onCustomEmojiSelected: (CustomEmoji) -> Unit,
    emojiPickerViewModel: EmojiPickerViewModel = hiltViewModel(),
) {
    val state by emojiPickerViewModel.state.collectAsState()
    LaunchedEffect(emojiPickerViewModel) {
        emojiPickerViewModel.setEvent(EmojiPickerUiEvent.PickerShown(initialTab = EmojiProviderTab.Traditional))
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // The emoji list scrolls vertically inside the sheet: without this the sheet's own drag steals the
        // gesture on the native AndroidView picker. Tapping outside or going back still closes it.
        sheetGesturesEnabled = state.selectedTab != EmojiProviderTab.Traditional || state.searchQuery.isNotBlank(),
        containerColor = AppTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.navigationBarsPadding().imePadding()) {
            Text(
                modifier = Modifier.padding(horizontal = 24.dp),
                text = stringResource(id = R.string.reaction_picker_title),
                style = AppTheme.typography.titleMedium,
                color = AppTheme.colorScheme.onSurface,
            )
            QuickReactionsRow(onEmojiSelected = onEmojiSelected)
            EmojiSearchBar(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                query = state.searchQuery,
                activeTab = state.selectedTab,
                onQueryChange = { emojiPickerViewModel.setEvent(EmojiPickerUiEvent.UpdateSearchQuery(it)) },
            )
            Spacer(modifier = Modifier.height(8.dp))
            EmojiProviderTabsRow(
                modifier = Modifier.padding(horizontal = 16.dp),
                selectedTab = state.selectedTab,
                userPackCount = state.userPacks.size,
                onTabSelected = { emojiPickerViewModel.setEvent(EmojiPickerUiEvent.SelectTab(it)) },
            )
            if (state.subPackOptions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                EmojiSubPackChips(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    packs = state.subPackOptions,
                    selectedAddress = state.selectedSubPackAddress,
                    onSelectAddress = { emojiPickerViewModel.setEvent(EmojiPickerUiEvent.SelectSubPack(it)) },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            EmojiTabContent(
                state = state,
                onUnicodeEmojiSelected = onEmojiSelected,
                onCustomEmojiSelected = onCustomEmojiSelected,
                onEvent = emojiPickerViewModel::setEvent,
                onManagePacks = null,
                modifier = Modifier
                    .weight(weight = 1f, fill = false)
                    .fillMaxWidth()
                    .height(PICKER_HEIGHT_DP.dp)
                    .padding(horizontal = 16.dp),
                traditionalFooter = {
                    EmojiKeyboardInput(onEmojiSelected = onEmojiSelected)
                },
            )
        }
    }
}

@Composable
private fun QuickReactionsRow(onEmojiSelected: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        QUICK_REACTIONS.forEach { emoji ->
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { onEmojiSelected(emoji) },
                contentAlignment = Alignment.Center,
            ) {
                Text(text = emoji, fontSize = 28.sp)
            }
        }
    }
}

@Composable
private fun EmojiKeyboardInput(onEmojiSelected: (String) -> Unit) {
    var reaction by remember { mutableStateOf("") }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = reaction,
            onValueChange = { reaction = it },
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(R.string.reaction_keyboard_label)) },
            singleLine = true,
        )
        TextButton(onClick = { onEmojiSelected(reaction.trim()) }, enabled = reaction.isNotBlank()) {
            Text(stringResource(R.string.reaction_keyboard_send))
        }
    }
}
