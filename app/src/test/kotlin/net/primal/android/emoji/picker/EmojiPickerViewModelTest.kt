package net.primal.android.emoji.picker

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.primal.android.emoji.BuiltInEmojiPacks
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.model.EmojiPack
import net.primal.android.emoji.model.UserEmojiList
import net.primal.android.emoji.repository.CustomEmojiRepository
import net.primal.android.emoji.repository.EmojiLibrary
import net.primal.core.testing.CoroutinesTestRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@ExperimentalCoroutinesApi
@RunWith(AndroidJUnit4::class)
class EmojiPickerViewModelTest {

    @get:Rule
    val coroutineTestRule = CoroutinesTestRule()

    private fun samplePack(
        owner: String = "pk1",
        id: String = "memes",
        title: String = "Memes",
        shortcode: String = "pepe",
    ) = EmojiPack(
        ownerPubkey = owner,
        identifier = id,
        title = title,
        emojis = listOf(CustomEmoji(shortcode = shortcode, url = "https://example.com/$shortcode.png")),
    )

    private fun createViewModel(
        libraryFlow: MutableStateFlow<EmojiLibrary> = MutableStateFlow(EmojiLibrary()),
        discovered: List<EmojiPack> = emptyList(),
        unicodeResults: List<UnicodeEmojiEntry> = emptyList(),
    ): Pair<EmojiPickerViewModel, CustomEmojiRepository> {
        val repo = mockk<CustomEmojiRepository>(relaxed = true) {
            every { library } returns libraryFlow
            coEvery { discoverPacks(any()) } returns discovered
        }
        val catalog = mockk<UnicodeEmojiCatalog> {
            coEvery { search(any()) } returns unicodeResults
        }
        return EmojiPickerViewModel(customEmojiRepository = repo, unicodeEmojiCatalog = catalog) to repo
    }

    @Test
    fun pickerShown_setsInitialTabOnceAndClearsStaleSearchOnReopen() =
        runTest {
            val (viewModel, repo) = createViewModel()

            viewModel.setEvent(EmojiPickerUiEvent.PickerShown(EmojiProviderTab.Traditional))
            advanceUntilIdle()
            viewModel.state.value.selectedTab shouldBe EmojiProviderTab.Traditional
            coVerify(exactly = 1) { repo.ensureFresh(any()) }

            viewModel.setEvent(EmojiPickerUiEvent.SelectTab(EmojiProviderTab.Outkast))
            viewModel.setEvent(EmojiPickerUiEvent.UpdateSearchQuery("cat"))
            advanceUntilIdle()
            viewModel.state.value.searchQuery shouldBe "cat"

            viewModel.setEvent(EmojiPickerUiEvent.PickerShown(EmojiProviderTab.Traditional))
            advanceUntilIdle()
            viewModel.state.value.selectedTab shouldBe EmojiProviderTab.Outkast
            viewModel.state.value.searchQuery shouldBe ""
        }

    @Test
    fun outkastTab_supportsSubPackFilteringAndSearch() =
        runTest {
            val (viewModel, _) = createViewModel()
            viewModel.setEvent(EmojiPickerUiEvent.PickerShown(EmojiProviderTab.Outkast))
            advanceUntilIdle()

            viewModel.state.value.subPackOptions.map { it.identifier } shouldBe
                listOf("outkast-faces", "librenostr-ostrich")

            viewModel.setEvent(EmojiPickerUiEvent.SelectSubPack(BuiltInEmojiPacks.ostrichPack.address))
            viewModel.state.value.visibleCustomPacks.map { it.identifier } shouldBe listOf("librenostr-ostrich")

            viewModel.setEvent(EmojiPickerUiEvent.SelectSubPack(null))
            viewModel.setEvent(EmojiPickerUiEvent.UpdateSearchQuery("skull"))
            val shortcodes = viewModel.state.value.visibleCustomPacks.flatMap { it.emojis }.map { it.shortcode }
            shortcodes shouldContain "outkast_skull"
        }

    @Test
    fun myPacksTab_separatesUserPacksFromBuiltInPacks() =
        runTest {
            val userPack = samplePack(id = "cats", title = "Cats", shortcode = "nyan")
            val libraryFlow = MutableStateFlow(
                EmojiLibrary(
                    userId = "me",
                    userList = UserEmojiList(packAddresses = listOf(userPack.address)),
                    packs = mapOf(userPack.address to userPack),
                ),
            )
            val (viewModel, _) = createViewModel(libraryFlow = libraryFlow)
            advanceUntilIdle()

            viewModel.setEvent(EmojiPickerUiEvent.SelectTab(EmojiProviderTab.MyPacks))
            viewModel.state.value.userPacks.map { it.identifier } shouldBe listOf("cats")
            viewModel.state.value.visibleCustomPacks.map { it.identifier } shouldBe listOf("cats")
        }

    @Test
    fun discoverTab_fetchesPacksLazilyAndCanAddPackToUserList() =
        runTest {
            val relayPack = samplePack(owner = "relayOwner", id = "nostr_pack", title = "Nostr", shortcode = "shaka")
            val (viewModel, repo) = createViewModel(discovered = listOf(relayPack))

            coVerify(exactly = 0) { repo.discoverPacks(any()) }

            viewModel.setEvent(EmojiPickerUiEvent.SelectTab(EmojiProviderTab.Discover))
            advanceUntilIdle()

            coVerify(exactly = 1) { repo.discoverPacks(any()) }
            viewModel.state.value.discoveredPacks shouldBe listOf(relayPack)

            viewModel.setEvent(EmojiPickerUiEvent.AddDiscoveredPack(relayPack))
            advanceUntilIdle()

            coVerify(exactly = 1) { repo.addPackToList(relayPack) }
        }

    @Test
    fun traditionalTab_searchesUnicodeCatalogWhenQueryIsEntered() =
        runTest {
            val expected = listOf(UnicodeEmojiEntry("🔥", "fire"))
            val (viewModel, _) = createViewModel(unicodeResults = expected)

            viewModel.setEvent(EmojiPickerUiEvent.PickerShown(EmojiProviderTab.Traditional))
            viewModel.setEvent(EmojiPickerUiEvent.UpdateSearchQuery("fire"))
            advanceUntilIdle()

            viewModel.state.value.unicodeSearchResults shouldBe expected
            viewModel.state.value.searchingUnicode shouldBe false
        }
}
