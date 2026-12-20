package net.primal.android.emoji.picker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aakira.napier.Napier
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.primal.android.emoji.BuiltInEmojiPacks
import net.primal.android.emoji.model.EmojiPack
import net.primal.android.emoji.repository.CustomEmojiRepository
import net.primal.core.utils.onFailure
import net.primal.core.utils.onSuccess
import net.primal.core.utils.runCatching

/**
 * Feeds both the composer's inline emoji panel and the note reaction picker sheet.
 *
 * Exposes ordered provider tabs (Traditional Unicode, OUTKAST built-in packs, the account's saved
 * NIP-30 packs, and live Nostr relay discovery) with unified instant search across whichever tab
 * is active.
 */
@HiltViewModel
class EmojiPickerViewModel @Inject constructor(
    private val customEmojiRepository: CustomEmojiRepository,
    private val unicodeEmojiCatalog: UnicodeEmojiCatalog,
) : ViewModel() {

    private val _state = MutableStateFlow(EmojiPickerUiState())
    val state: StateFlow<EmojiPickerUiState> = _state.asStateFlow()

    private var initialized = false
    private var discoverJob: Job? = null
    private var unicodeSearchJob: Job? = null

    init {
        observeLibrary()
    }

    private fun observeLibrary() =
        viewModelScope.launch {
            customEmojiRepository.library.collect { library ->
                val userPacks = library.enabledPacks.filterNot { it.isBuiltIn }
                val enabledAddresses = library.userList?.packAddresses.orEmpty().toSet()
                _state.update { current ->
                    val validSubPack = current.selectedSubPackAddress?.takeIf { addr ->
                        when (current.selectedTab) {
                            EmojiProviderTab.Outkast -> BuiltInEmojiPacks.all.any { it.address == addr }
                            EmojiProviderTab.MyPacks -> userPacks.any { it.address == addr }
                            else -> false
                        }
                    }
                    current.copy(
                        outkastPacks = BuiltInEmojiPacks.all,
                        userPacks = userPacks,
                        enabledAddresses = enabledAddresses,
                        selectedSubPackAddress = validSubPack,
                    )
                }
            }
        }

    fun setEvent(event: EmojiPickerUiEvent) {
        when (event) {
            is EmojiPickerUiEvent.PickerShown -> onPickerShown(event.initialTab)
            is EmojiPickerUiEvent.SelectTab -> onSelectTab(event.tab)
            is EmojiPickerUiEvent.SelectSubPack -> _state.update { it.copy(selectedSubPackAddress = event.address) }
            is EmojiPickerUiEvent.UpdateSearchQuery -> onSearchQueryChanged(event.query)
            EmojiPickerUiEvent.RefreshDiscover -> loadDiscoveredPacks(force = true)
            is EmojiPickerUiEvent.AddDiscoveredPack -> addDiscoveredPack(event.pack)
        }
    }

    private fun onPickerShown(initialTab: EmojiProviderTab) {
        if (!initialized) {
            initialized = true
            _state.update { it.copy(selectedTab = initialTab, selectedSubPackAddress = null) }
            if (initialTab == EmojiProviderTab.Discover) {
                loadDiscoveredPacks(force = false)
            }
        } else if (_state.value.searchQuery.isNotEmpty()) {
            // Reopening the picker should not leave a stale filter hiding the user's emoji.
            onSearchQueryChanged("")
        }
        viewModelScope.launch {
            runCatching { customEmojiRepository.ensureFresh() }
                .onFailure { Napier.w(it) { "Could not refresh the emoji library" } }
        }
    }

    private fun onSelectTab(tab: EmojiProviderTab) {
        _state.update { it.copy(selectedTab = tab, selectedSubPackAddress = null) }
        val query = _state.value.searchQuery
        if (tab == EmojiProviderTab.Traditional && query.isNotBlank()) {
            runUnicodeSearch(query)
        }
        if (tab == EmojiProviderTab.Discover && !_state.value.discoverLoaded) {
            loadDiscoveredPacks(force = false)
        }
    }

    private fun onSearchQueryChanged(query: String) {
        _state.update { it.copy(searchQuery = query) }
        if (_state.value.selectedTab == EmojiProviderTab.Traditional) {
            runUnicodeSearch(query)
        } else if (query.isBlank()) {
            unicodeSearchJob?.cancel()
            _state.update { it.copy(unicodeSearchResults = emptyList(), searchingUnicode = false) }
        }
    }

    private fun runUnicodeSearch(query: String) {
        unicodeSearchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(unicodeSearchResults = emptyList(), searchingUnicode = false) }
            return
        }
        unicodeSearchJob = viewModelScope.launch {
            _state.update { it.copy(searchingUnicode = true) }
            val results = unicodeEmojiCatalog.search(query)
            _state.update { current ->
                if (current.searchQuery == query) {
                    current.copy(unicodeSearchResults = results, searchingUnicode = false)
                } else {
                    current
                }
            }
        }
    }

    private fun loadDiscoveredPacks(force: Boolean) {
        if (!force && (_state.value.discovering || _state.value.discoverLoaded)) return
        discoverJob?.cancel()
        discoverJob = viewModelScope.launch {
            _state.update { it.copy(discovering = true) }
            runCatching { customEmojiRepository.discoverPacks() }
                .onSuccess { packs ->
                    _state.update {
                        it.copy(
                            discoveredPacks = packs,
                            discovering = false,
                            discoverLoaded = true,
                        )
                    }
                }
                .onFailure { error ->
                    Napier.w(error) { "Could not discover emoji packs from relays" }
                    _state.update { it.copy(discovering = false, discoverLoaded = true) }
                }
        }
    }

    private fun addDiscoveredPack(pack: EmojiPack) {
        if (pack.address in _state.value.busyPackAddresses || pack.address in _state.value.enabledAddresses) return
        viewModelScope.launch {
            _state.update { it.copy(busyPackAddresses = it.busyPackAddresses + pack.address) }
            runCatching { customEmojiRepository.addPackToList(pack) }
                .onFailure { Napier.w(it) { "Could not add emoji pack ${pack.address}" } }
            _state.update { it.copy(busyPackAddresses = it.busyPackAddresses - pack.address) }
        }
    }
}
