package net.primal.android.emoji.picker

import androidx.compose.runtime.Immutable
import java.text.Normalizer
import net.primal.android.emoji.BuiltInEmojiPacks
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.model.EmojiPack

@Immutable
data class UnicodeEmojiEntry(
    val emoji: String,
    val name: String,
)

/**
 * Pure-Kotlin search engine for both Unicode emoji and NIP-30 custom emoji packs.
 *
 * Normalizes accents, treats `_` and `-` as separators, and maps common Italian keywords to their
 * English Unicode/shortcode counterparts (matching `outkast.app`'s search behavior).
 */
object EmojiSearchEngine {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val SEPARATOR_REGEX = Regex("[\\s_-]+")
    private const val DEFAULT_UNICODE_LIMIT = 120

    private val ITALIAN_ALIASES = mapOf(
        "sorriso" to "smil",
        "felice" to "grin",
        "contento" to "happy",
        "triste" to "sad",
        "pianto" to "cry",
        "piangere" to "cry",
        "lacrime" to "tear",
        "amore" to "love",
        "cuore" to "heart",
        "bacio" to "kiss",
        "occhi" to "eye",
        "arrabbiato" to "angry",
        "rabbia" to "angry",
        "gatto" to "cat",
        "cane" to "dog",
        "scimmia" to "monkey",
        "mano" to "hand",
        "pollice" to "thumb",
        "bandiera" to "flag",
        "italia" to "italy",
        "fuoco" to "fire",
        "sole" to "sun",
        "luna" to "moon",
        "cibo" to "food",
        "risata" to "laugh",
        "ridere" to "laugh",
        "occhiolino" to "wink",
        "fulmine" to "zap",
        "struzzo" to "ostrich",
        "teschio" to "skull",
        "fantasma" to "ghost",
        "alieno" to "alien",
        "festa" to "party",
        "freddo" to "cold",
        "caldo" to "hot",
        "sonno" to "sleep",
        "stanco" to "tired",
        "occhiali" to "sunglasses",
        "paura" to "fear",
        "pensiero" to "thinking",
        "pensare" to "thinking",
        "soldi" to "money",
        "diavolo" to "horns",
    )

    fun tokenizeQuery(query: String): List<String> =
        normalize(query)
            .split(SEPARATOR_REGEX)
            .filter { it.isNotEmpty() }

    fun matchesTokens(tokens: List<String>, searchableText: String): Boolean {
        if (tokens.isEmpty()) return true
        val normalizedTarget = normalize(searchableText)
        val spacedTarget = normalizedTarget.replace('_', ' ').replace('-', ' ')
        return tokens.all { token ->
            val alias = ITALIAN_ALIASES[token]
            spacedTarget.contains(token) ||
                normalizedTarget.contains(token) ||
                (alias != null && (spacedTarget.contains(alias) || normalizedTarget.contains(alias)))
        }
    }

    fun filterPack(pack: EmojiPack, query: String): EmojiPack? {
        val tokens = tokenizeQuery(query)
        return when {
            tokens.isEmpty() || matchesTokens(tokens, "${pack.title} ${pack.identifier}") -> pack
            else -> {
                val matchingEmojis = pack.emojis.filter { emoji ->
                    val metadata = BuiltInEmojiPacks.searchMetadataFor(emoji)
                    matchesTokens(tokens, "${emoji.shortcode} $metadata")
                }
                matchingEmojis.takeIf { it.isNotEmpty() }?.let { pack.copy(emojis = it) }
            }
        }
    }

    fun filterPacks(packs: List<EmojiPack>, query: String): List<EmojiPack> {
        if (query.isBlank()) return packs
        return packs.mapNotNull { filterPack(it, query) }
    }

    fun filterUnicode(
        entries: List<UnicodeEmojiEntry>,
        query: String,
        limit: Int = DEFAULT_UNICODE_LIMIT,
    ): List<UnicodeEmojiEntry> {
        val tokens = tokenizeQuery(query)
        if (tokens.isEmpty()) return emptyList()
        return entries
            .asSequence()
            .filter { entry -> matchesTokens(tokens, "${entry.name} ${entry.emoji}") }
            .take(limit)
            .toList()
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase().trim(), Normalizer.Form.NFD)
            .replace(DIACRITICS_REGEX, "")
}
