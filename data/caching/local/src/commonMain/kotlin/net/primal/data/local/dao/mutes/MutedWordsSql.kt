package net.primal.data.local.dao.mutes

/**
 * The start of a subquery over muted words. A query that hides notes completes it with whose words
 * and which text, comparing with `instr(lower(text), MUTED_WORD) > 0`: `instr` takes the word
 * literally, where `LIKE` would read `%` and `_` in it as wildcards.
 *
 * Empty words are skipped. Other clients write to the same mute list, and an empty one would match
 * every note.
 */
const val MUTED_WORDS =
    "SELECT 1 FROM MutedItemData AS MutedWord WHERE MutedWord.type = 'Word' AND trim(MutedWord.item) != ''"

/** The word of the current [MUTED_WORDS] row, ready to compare. SQLite folds the case of ASCII only. */
const val MUTED_WORD = "lower(trim(MutedWord.item))"
