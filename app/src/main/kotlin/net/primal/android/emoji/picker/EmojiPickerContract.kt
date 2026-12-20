package net.primal.android.emoji.picker

import androidx.compose.runtime.Immutable
import net.primal.android.emoji.BuiltInEmojiPacks
import net.primal.android.emoji.model.EmojiPack

/**
 * Ordered emoji sources shown as top-level tabs in the unified emoji picker.
 *
 * Designed as an extensible provider strip: adding a future custom-emoji source is a new entry
 * here plus its backing packs/search feed in [EmojiPickerViewModel].
 */
enum class EmojiProviderTab {
    Traditional,
    Outkast,
    MyPacks,
    Discover,
}

@Immutable
data class EmojiPickerUiState(
    val selectedTab: EmojiProviderTab = EmojiProviderTab.Outkast,
    val searchQuery: String = "",
    val selectedSubPackAddress: String? = null,
    val outkastPacks: List<EmojiPack> = BuiltInEmojiPacks.all,
    val userPacks: List<EmojiPack> = emptyList(),
    val discoveredPacks: List<EmojiPack> = emptyList(),
    val enabledAddresses: Set<String> = emptySet(),
    val busyPackAddresses: Set<String> = emptySet(),
    val discovering: Boolean = false,
    val discoverLoaded: Boolean = false,
    val unicodeSearchResults: List<UnicodeEmojiEntry> = emptyList(),
    val searchingUnicode: Boolean = false,
) {
    /** Packs for the active custom-emoji tab, filtered by sub-pack chip and [searchQuery]. */
    val visibleCustomPacks: List<EmojiPack>
        get() {
            val source = when (selectedTab) {
                EmojiProviderTab.Traditional -> emptyList()
                EmojiProviderTab.Outkast -> outkastPacks
                EmojiProviderTab.MyPacks -> userPacks
                EmojiProviderTab.Discover -> discoveredPacks
            }
            val scoped = if (selectedSubPackAddress != null && selectedTab != EmojiProviderTab.Discover) {
                source.filter { it.address == selectedSubPackAddress }
            } else {
                source
            }
            return EmojiSearchEngine.filterPacks(scoped, searchQuery)
        }

    /** Sub-pack filter pills shown beneath the search bar when the active provider has 2+ packs. */
    val subPackOptions: List<EmojiPack>
        get() = when (selectedTab) {
            EmojiProviderTab.Outkast -> outkastPacks
            EmojiProviderTab.MyPacks -> userPacks
            EmojiProviderTab.Traditional, EmojiProviderTab.Discover -> emptyList()
        }.takeIf { it.size > 1 }.orEmpty()
}

sealed class EmojiPickerUiEvent {
    data class PickerShown(val initialTab: EmojiProviderTab) : EmojiPickerUiEvent()
    data class SelectTab(val tab: EmojiProviderTab) : EmojiPickerUiEvent()
    data class SelectSubPack(val address: String?) : EmojiPickerUiEvent()
    data class UpdateSearchQuery(val query: String) : EmojiPickerUiEvent()
    data object RefreshDiscover : EmojiPickerUiEvent()
    data class AddDiscoveredPack(val pack: EmojiPack) : EmojiPickerUiEvent()
}
