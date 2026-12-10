package net.primal.android.networking.relays

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.primal.domain.nostr.NostrEvent

/**
 * Tells whether an event is something the REQ built from [filter] actually asked for.
 *
 * A relay is not trusted to apply the filter it was sent. A valid signature proves who wrote an
 * event, not that it answers the question: without this check any one relay could answer "the newest
 * follow list of Alice" with Mallory's, and the caller would adopt it as Alice's.
 *
 * Only the constraints that say *what* an event is and *whose* it is are enforced: `ids`, `authors`,
 * `kinds` and the single-letter tag filters of NIP-01. `since`, `until`, `limit` and `search` shape
 * how much comes back, and relays are legitimately loose about them.
 */
internal class RelayFilterMatcher(filter: JsonObject) {

    private val ids = filter.values("ids")
    private val authors = filter.values("authors")
    private val kinds = filter.values("kinds")
    private val tagFilters: Map<String, Set<String>> = filter.keys
        .filter { it.length == TAG_FILTER_KEY_LENGTH && it.startsWith("#") }
        .associate { key -> key.substring(1) to filter.values(key).orEmpty() }

    fun matches(event: NostrEvent): Boolean =
        ids.allows(event.id) &&
            authors.allows(event.pubKey) &&
            kinds.allows(event.kind.toString()) &&
            tagFilters.all { (name, wanted) -> event.hasTag(name, wanted) }

    private fun Set<String>?.allows(value: String) = this == null || value.lowercase() in this

    private fun NostrEvent.hasTag(name: String, wanted: Set<String>) =
        tags.any { tag -> tag.stringAt(0) == name && tag.stringAt(1)?.lowercase() in wanted }

    private fun JsonObject.values(key: String): Set<String>? =
        (this[key] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.lowercase() }
            ?.toSet()

    private fun JsonArray.stringAt(index: Int) = (getOrNull(index) as? JsonPrimitive)?.content

    private companion object {
        const val TAG_FILTER_KEY_LENGTH = 2
    }
}
