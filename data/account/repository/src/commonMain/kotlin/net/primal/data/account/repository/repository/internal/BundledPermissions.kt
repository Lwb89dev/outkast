package net.primal.data.account.repository.repository.internal

/**
 * What the signer knows about permissions, shipped inside the app.
 *
 * Both lists used to be downloaded from a website. Which requests an app can have signed without
 * asking is the user's decision, so no server gets a say in it: not now, and not by publishing a
 * file later.
 */
internal object BundledPermissions {

    /**
     * Requests approved in advance for an app connected at medium trust. None: the app asks, and it
     * is the user's answer that gets remembered.
     */
    val mediumTrust: List<String> = emptyList()

    /** What each permission lets an app do, for the screens that list them. */
    val titles: Map<String, String> = mapOf(
        "get_public_key" to "See your public key",
        "nip04_encrypt" to "Encrypt messages (NIP-04)",
        "nip04_decrypt" to "Read your encrypted messages (NIP-04)",
        "nip44_encrypt" to "Encrypt messages (NIP-44)",
        "nip44_decrypt" to "Read your encrypted messages (NIP-44)",
        "decrypt_zap_event" to "Read private zaps",
        "sign_event:0" to "Change your profile",
        "sign_event:1" to "Publish notes",
        "sign_event:3" to "Change who you follow",
        "sign_event:4" to "Send direct messages (NIP-04)",
        "sign_event:5" to "Delete your posts",
        "sign_event:6" to "Repost",
        "sign_event:7" to "React to posts",
        "sign_event:13" to "Send private messages",
        "sign_event:1111" to "Publish comments",
        "sign_event:9734" to "Request zaps",
        "sign_event:10000" to "Change your mute list",
        "sign_event:10002" to "Change your relay list",
        "sign_event:22242" to "Log in to relays",
        "sign_event:24242" to "Authorize file uploads",
        "sign_event:27235" to "Log in to websites",
        "sign_event:30023" to "Publish articles",
    )
}
