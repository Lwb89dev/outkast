package net.primal.core.utils.security

import io.kotest.matchers.shouldBe
import kotlin.test.Test

/** Every address here is inert: reserved names, documentation ranges and scripts that only name themselves. */
class UriPolicyTest {

    private fun assertAll(
        inputs: List<String>,
        expected: Boolean,
        rule: (String) -> Boolean,
    ) {
        inputs.map { it to rule(it) } shouldBe inputs.map { it to expected }
    }

    @Test
    fun `ordinary links can be handed to other apps`() =
        assertAll(
            listOf(
                "https://example.com/a?b=c#d",
                "HTTPS://Example.com",
                "http://example.com",
                "https://example.com/a@b",
                "mailto:someone@example.com",
                "lightning:lnbc1example",
                "bitcoin:bc1qexample?amount=0.1",
                "nostr:npub1example",
            ),
            expected = true,
            rule = UriPolicy::isSafeExternalLink,
        )

    @Test
    fun `schemes that run code or reach into the device are refused`() =
        assertAll(
            listOf(
                "javascript:alert(1)",
                "JavaScript:alert(1)",
                "javascript://player.example.com/%0Aalert(1)",
                "javascript:alert(1)//https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                "data:text/html,<script>alert(1)</script>",
                "vbscript:msgbox(1)",
                "file:///data/data/app/files/key",
                "content://com.example.provider/key",
                "intent://example.com#Intent;scheme=https;end",
                "blob:https://example.com/uuid",
                "about:blank",
                "market://details?id=com.example",
                "nostrconnect://abc",
                "nostr+walletconnect://abc",
                "nostrsigner:abc",
                "unknown-scheme:abc",
                "",
                "//example.com",
                "example.com",
                "java%73cript:alert(1)",
                " https://example.com",
            ),
            expected = false,
            rule = UriPolicy::isSafeExternalLink,
        )

    @Test
    fun `hidden characters are refused`() =
        assertAll(
            listOf(
                "java\nscript:alert(1)",
                "https://example.com/\u0000",
                "https://example.com/\r\nHost: other",
                "https://‮example.com",
                "https://exa​mple.com",
            ),
            expected = false,
            rule = UriPolicy::isSafeExternalLink,
        )

    @Test
    fun `web links whose host is ambiguous are refused`() =
        assertAll(
            listOf(
                "https://trusted.example.com@evil.example.net/",
                "https://evil.example.net\\@trusted.example.com/",
                "https://",
                "https:///path",
                "https:example.com",
                "https://exa mple.com",
            ),
            expected = false,
            rule = UriPolicy::isSafeExternalLink,
        )

    @Test
    fun `public endpoints are reachable on someone else's say-so`() =
        assertAll(
            listOf(
                "https://example.com/.well-known/lnurlp/alice",
                "https://pay.example.com:8443/cb?x=1",
                "https://203.0.113.7/cb",
                "https://[2001:db8::1]/cb",
                "http://abcdefghij.onion/cb",
            ),
            expected = true,
            rule = UriPolicy::isPublicWebEndpoint,
        )

    @Test
    fun `this device and its network are not reachable on someone else's say-so`() =
        assertAll(
            listOf(
                "https://localhost/cb",
                "https://LOCALHOST./cb",
                "https://api.localhost/cb",
                "https://printer.local/cb",
                "https://nas.lan/cb",
                "https://router/cb",
                "https://127.0.0.1/cb",
                "https://127.1/cb",
                "https://2130706433/cb",
                "https://0x7f.0.0.1/cb",
                "https://0177.0.0.1/cb",
                "https://0.0.0.0/cb",
                "https://10.1.2.3/cb",
                "https://172.16.0.1/cb",
                "https://172.31.255.255/cb",
                "https://192.168.1.1/cb",
                "https://169.254.169.254/latest/meta-data",
                "https://100.64.0.1/cb",
                "https://224.0.0.1/cb",
                "https://[::1]/cb",
                "https://[::]/cb",
                "https://[::ffff:192.168.1.1]/cb",
                "https://[fe80::1]/cb",
                "https://[fd12:3456::1]/cb",
                "http://example.com/cb",
                "https://user:pass@example.com/cb",
                "ftp://example.com/cb",
                "https://example.com/c b",
            ),
            expected = false,
            rule = UriPolicy::isPublicWebEndpoint,
        )

    @Test
    fun `public relays can be named by other people's events`() =
        assertAll(
            listOf(
                "wss://relay.example.com",
                "wss://relay.example.com:4848/path",
                " wss://relay.example.com ",
                "ws://abcdefghij.onion",
            ),
            expected = true,
            rule = UriPolicy::isPublicRelay,
        )

    @Test
    fun `other people's events cannot point the app at local or cleartext relays`() =
        assertAll(
            listOf(
                "ws://127.0.0.1:4869",
                "wss://127.0.0.1",
                "ws://localhost",
                "ws://umbrel.local:4848",
                "wss://192.168.1.50",
                "ws://relay.example.com",
                "https://relay.example.com",
                "wss://",
            ),
            expected = false,
            rule = UriPolicy::isPublicRelay,
        )
}
