package net.primal.android.emoji.picker

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import java.io.File
import net.primal.android.emoji.BuiltInEmojiPacks
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.model.EmojiPack
import org.junit.Test

class EmojiSearchEngineTest {

    @Test
    fun filterPacks_matchesOutkastFacesByEnglishNameAndShortcode() {
        val results = EmojiSearchEngine.filterPacks(BuiltInEmojiPacks.all, "heart eyes")

        val shortcodes = results.flatMap { it.emojis }.map { it.shortcode }
        shortcodes shouldContain "outkast_heart_eyes"
        shortcodes shouldContain "outkast_cat_heart_eyes"
    }

    @Test
    fun filterPacks_matchesOutkastFacesByItalianAlias() {
        val catResults = EmojiSearchEngine.filterPacks(BuiltInEmojiPacks.all, "gatto")
        val catShortcodes = catResults.flatMap { it.emojis }.map { it.shortcode }
        catShortcodes shouldContain "outkast_grinning_cat"

        val zapResults = EmojiSearchEngine.filterPacks(BuiltInEmojiPacks.all, "fulmine")
        val zapShortcodes = zapResults.flatMap { it.emojis }.map { it.shortcode }
        zapShortcodes shouldContain "ostrich_zap"
    }

    @Test
    fun filterPacks_matchesOutkastFacesByUnicodeGlyph() {
        val results = EmojiSearchEngine.filterPacks(BuiltInEmojiPacks.all, "😂")

        results.flatMap { it.emojis }.map { it.shortcode } shouldContain "outkast_tears_of_joy"
    }

    @Test
    fun filterPacks_matchesWholePackWhenPackTitleMatchesQuery() {
        val pack = EmojiPack(
            ownerPubkey = "pk",
            identifier = "bitcoin-memes",
            title = "Bitcoin Pack",
            emojis = listOf(
                CustomEmoji("sats", "https://example.com/sats.png"),
                CustomEmoji("hodl", "https://example.com/hodl.png"),
            ),
        )

        val filtered = EmojiSearchEngine.filterPacks(listOf(pack), "bitcoin")

        filtered.size shouldBe 1
        filtered.first().emojis.map { it.shortcode } shouldBe listOf("sats", "hodl")
    }

    @Test
    fun filterUnicode_matchesWithAccentsAndItalianAliases() {
        val catalog = listOf(
            UnicodeEmojiEntry("❤️", "red heart"),
            UnicodeEmojiEntry("🔥", "fire"),
            UnicodeEmojiEntry("😂", "face with tears of joy"),
        )

        EmojiSearchEngine.filterUnicode(catalog, "cuore").map { it.emoji } shouldBe listOf("❤️")
        EmojiSearchEngine.filterUnicode(catalog, "fuoco").map { it.emoji } shouldBe listOf("🔥")
        EmojiSearchEngine.filterUnicode(catalog, "lacrime").shouldNotBeEmpty()
    }

    @Test
    fun bundledUnicodeCatalogAsset_parsesAndSearchesEndToEnd() {
        val assetFile = File("src/main/assets/emoji/unicode-catalog.json")
        assetFile.exists() shouldBe true

        val entries = UnicodeEmojiCatalog.parseCatalog(assetFile.readText())
        entries.size shouldBeGreaterThan 1_500

        EmojiSearchEngine.filterUnicode(entries, "fuoco").map { it.emoji } shouldContain "🔥"
        EmojiSearchEngine.filterUnicode(entries, "cuore").map { it.emoji } shouldContain "❤️"
    }
}
