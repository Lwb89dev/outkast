package net.primal.android.emoji.picker

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aakira.napier.Napier
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.onFailure
import net.primal.core.utils.runCatching
import net.primal.core.utils.serialization.decodeFromJsonStringOrNull

/**
 * Lazy-loaded index of standard Unicode emoji names from `assets/emoji/unicode-catalog.json`
 * (ported from `outkast.app`), used to power instant keyword search on the Traditional emoji tab.
 */
@Singleton
class UnicodeEmojiCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider,
) {

    private val loadMutex = Mutex()

    @Volatile
    private var cachedEntries: List<UnicodeEmojiEntry>? = null

    suspend fun search(query: String): List<UnicodeEmojiEntry> {
        if (query.isBlank()) return emptyList()
        val entries = getEntries()
        return withContext(dispatchers.io()) {
            EmojiSearchEngine.filterUnicode(entries = entries, query = query)
        }
    }

    private suspend fun getEntries(): List<UnicodeEmojiEntry> {
        cachedEntries?.let { return it }
        return loadMutex.withLock {
            cachedEntries?.let { return@withLock it }
            val loaded = withContext(dispatchers.io()) { loadFromAssets() }
            cachedEntries = loaded
            loaded
        }
    }

    private fun loadFromAssets(): List<UnicodeEmojiEntry> {
        val raw = runCatching {
            context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
        }.onFailure {
            Napier.w(it) { "Failed to read $ASSET_PATH" }
        }.getOrNull() ?: return emptyList()

        return parseCatalog(raw)
    }

    @Serializable
    private data class UnicodeCatalogPayload(
        val version: String = "",
        val groups: List<UnicodeGroup> = emptyList(),
        val names: Map<String, String> = emptyMap(),
    )

    @Serializable
    private data class UnicodeGroup(
        val id: String = "",
        val label: String = "",
        val icon: String = "",
        val items: List<String> = emptyList(),
    )

    internal companion object {
        const val ASSET_PATH = "emoji/unicode-catalog.json"
        private const val SKIN_TONE_MIN = 0x1F3FB
        private const val SKIN_TONE_MAX = 0x1F3FF

        internal fun parseCatalog(raw: String): List<UnicodeEmojiEntry> {
            val payload = raw.decodeFromJsonStringOrNull<UnicodeCatalogPayload>() ?: return emptyList()
            val seen = HashSet<String>(payload.names.size)
            return buildList {
                payload.groups.forEach { group ->
                    group.items.forEach { emoji ->
                        if (!emoji.hasSkinToneModifier() && seen.add(emoji)) {
                            val name = payload.names[emoji].orEmpty()
                            add(UnicodeEmojiEntry(emoji = emoji, name = name))
                        }
                    }
                }
            }
        }

        private fun String.hasSkinToneModifier(): Boolean {
            var index = 0
            while (index < length) {
                val codePoint = codePointAt(index)
                if (codePoint in SKIN_TONE_MIN..SKIN_TONE_MAX) return true
                index += Character.charCount(codePoint)
            }
            return false
        }
    }
}
