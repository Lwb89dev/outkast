package net.primal.android.emoji

import androidx.annotation.DrawableRes
import com.librenostr.android.R
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.model.EmojiPack

/**
 * Emoji packs that ship with the app: always in the picker, nothing to fetch or subscribe to.
 *
 * Two copies of each image, for two different readers:
 * - LibreNostr itself draws the bundled drawable ([localDrawableFor]), so the pack shows instantly
 *   and offline, in the picker and in every note that uses it;
 * - everyone else gets the URL in the note's `emoji` tag, which has to be a public web address
 *   another client can fetch. It points at the pack's PNGs in the project's public repository
 *   (`assets/emoji/librenostr-ostrich-pack/`), served by GitHub as `image/png` with CORS open, so
 *   web clients can draw it too.
 */
object BuiltInEmojiPacks {

    private const val OSTRICH_PACK_BASE_URL =
        "https://raw.githubusercontent.com/Lwb89dev/outkast/main/assets/emoji/librenostr-ostrich-pack"

    private data class BuiltInEmoji(
        val shortcode: String,
        val fileName: String,
        @DrawableRes val drawable: Int,
        val keywords: String,
    ) {
        val url: String get() = "$OSTRICH_PACK_BASE_URL/$fileName"
    }

    // Same names and files as assets/emoji/librenostr-ostrich-pack/manifest.json.
    private val ostrichEmojis = listOf(
        BuiltInEmoji(
            shortcode = "ostrich_happy",
            fileName = "ostrich-happy.png",
            drawable = R.drawable.librenostr_ostrich_happy,
            keywords = "happy smile grin ostrich",
        ),
        BuiltInEmoji(
            shortcode = "ostrich_love",
            fileName = "ostrich-love.png",
            drawable = R.drawable.librenostr_ostrich_love,
            keywords = "love heart ostrich",
        ),
        BuiltInEmoji(
            shortcode = "ostrich_shocked",
            fileName = "ostrich-shocked.png",
            drawable = R.drawable.librenostr_ostrich_shocked,
            keywords = "shocked surprised wow ostrich",
        ),
        BuiltInEmoji(
            shortcode = "ostrich_thinking",
            fileName = "ostrich-thinking.png",
            drawable = R.drawable.librenostr_ostrich_thinking,
            keywords = "thinking hmm ostrich",
        ),
        BuiltInEmoji(
            shortcode = "ostrich_sleepy",
            fileName = "ostrich-sleepy.png",
            drawable = R.drawable.librenostr_ostrich_sleepy,
            keywords = "sleepy tired zzz ostrich",
        ),
        BuiltInEmoji(
            shortcode = "ostrich_zap",
            fileName = "ostrich-zap.png",
            drawable = R.drawable.librenostr_ostrich_zap,
            keywords = "zap lightning bitcoin bolt ostrich",
        ),
    )

    private val drawablesByUrl: Map<String, Int> = ostrichEmojis.associate { it.url to it.drawable }
    private val ostrichKeywordsByUrl: Map<String, String> = ostrichEmojis.associate { it.url to it.keywords }

    val outkastFacesPack = EmojiPack(
        ownerPubkey = "",
        identifier = OutkastFacesCatalog.PACK_IDENTIFIER,
        title = OutkastFacesCatalog.PACK_TITLE,
        emojis = OutkastFacesCatalog.emojis,
        isBuiltIn = true,
    )

    val ostrichPack = EmojiPack(
        ownerPubkey = "",
        identifier = "librenostr-ostrich",
        title = "OUTKAST Legacy Ostrich",
        emojis = ostrichEmojis.map { CustomEmoji(shortcode = it.shortcode, url = it.url) },
        isBuiltIn = true,
    )

    val all: List<EmojiPack> = listOf(outkastFacesPack, ostrichPack)

    /**
     * The bundled drawable resource for a built-in emoji's public URL, or null for any other URL.
     * Matched on the exact URL, not the shortcode: someone else's `:ostrich_happy:` pointing
     * elsewhere is their image, and must be drawn as such.
     */
    @DrawableRes
    fun localDrawableFor(url: String): Int? = drawablesByUrl[url]

    /**
     * The Coil image model for a built-in emoji's public URL — either a bundled drawable resource
     * or an `android_asset` URI — or null for any non-bundled URL.
     */
    fun localModelFor(url: String): Any? = drawablesByUrl[url] ?: OutkastFacesCatalog.localAssetUriFor(url)

    /** Extra search keywords (Unicode name, matching glyph, synonyms) for a built-in emoji. */
    fun searchMetadataFor(emoji: CustomEmoji): String =
        OutkastFacesCatalog.searchTextFor(emoji.url)
            ?: ostrichKeywordsByUrl[emoji.url]
            ?: ""
}
