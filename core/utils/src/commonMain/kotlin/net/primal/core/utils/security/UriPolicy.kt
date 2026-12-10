package net.primal.core.utils.security

/**
 * One place that decides which addresses the app will act on. What is acceptable depends on who chose
 * the address and on what is about to be done with it, so there is one question per situation rather
 * than one notion of a "safe URL":
 *
 * - [isSafeExternalLink]: the user tapped it and it is about to be handed to another app.
 * - [isPublicWebEndpoint]: someone else's data names it and the app is about to send a request there.
 * - [isPublicRelay]: someone else's event names it and the app is about to open a WebSocket there.
 *
 * Addresses the user types into settings are not judged by the last two: a relay or a server on the
 * user's own machine or network is a legitimate choice, and theirs to make.
 */
object UriPolicy {

    private val EXTERNAL_LINK_SCHEMES = setOf("https", "http", "mailto", "lightning", "bitcoin", "nostr")
    private val WEB_SCHEMES = setOf("https", "http")
    private val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*$")

    @Suppress("ReturnCount")
    fun isSafeExternalLink(uri: String): Boolean {
        if (uri.any { it.isHidden() }) return false
        val scheme = uri.schemeOrNull() ?: return false
        if (scheme !in EXTERNAL_LINK_SCHEMES) return false
        return scheme !in WEB_SCHEMES || webHostOf(uri) != null
    }

    /** `https` anywhere on the public internet, or `http` to an onion service. */
    fun isPublicWebEndpoint(url: String): Boolean = isPublic(url, secure = "https", onionOnly = "http")

    /** `wss` anywhere on the public internet, or `ws` to an onion service. */
    fun isPublicRelay(url: String): Boolean = isPublic(url.trim(), secure = "wss", onionOnly = "ws")

    @Suppress("ReturnCount")
    private fun isPublic(
        url: String,
        secure: String,
        onionOnly: String,
    ): Boolean {
        if (url.any { it.isHidden() || it.isWhitespace() }) return false
        val scheme = url.schemeOrNull()
        val host = webHostOf(url) ?: return false
        if (LocalHosts.isLocal(host)) return false
        return scheme == secure || (scheme == onionOnly && host.removeSuffix(".").endsWith(".onion"))
    }

    /**
     * The host of a `scheme://authority/...` address, or null when the authority is one that different
     * parsers read differently: user info before an `@`, or a backslash, which browsers treat as `/`.
     */
    private fun webHostOf(url: String): String? {
        val afterScheme = url.substringAfter("://", missingDelimiterValue = "")
        val authority = afterScheme.takeWhile { it != '/' && it != '?' && it != '#' }
        if (authority.any { it == '@' || it == '\\' || it.isWhitespace() }) return null

        val host = if (authority.startsWith("[")) {
            authority.substringAfter("[").substringBefore("]", missingDelimiterValue = "")
        } else {
            authority.substringBefore(":")
        }
        return host.lowercase().ifEmpty { null }
    }

    private fun String.schemeOrNull(): String? =
        substringBefore(':', missingDelimiterValue = "").takeIf { SCHEME.matches(it) }?.lowercase()

    /** Control characters, and the invisible ones that make a link read differently from where it goes. */
    private fun Char.isHidden() = isISOControl() || category == CharCategory.FORMAT
}
