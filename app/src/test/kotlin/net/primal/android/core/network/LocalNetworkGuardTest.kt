package net.primal.android.core.network

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import net.primal.core.utils.runCatching
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Test

class LocalNetworkGuardTest {

    private val loopback = InetAddress.getByName("127.0.0.1")
    private val server = ServerSocket(0, 10, loopback)
    private val requested = CopyOnWriteArrayList<String>()

    init {
        // A stand-in for something on the user's network. "/moved" redirects to the name "localhost".
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use {
                    val lines = it.getInputStream().bufferedReader()
                    val requestLine = lines.readLine() ?: return@use
                    while (!lines.readLine().isNullOrEmpty()) Unit
                    val path = requestLine.split(" ")[1]
                    requested += path
                    val answer = if (path == "/moved") {
                        "HTTP/1.1 302 Found\r\nLocation: http://localhost:${server.localPort}/secret\r\n"
                    } else {
                        "HTTP/1.1 200 OK\r\n"
                    }
                    it.getOutputStream().write("${answer}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
            }
        }
    }

    @After
    fun tearDown() = server.close()

    private fun get(url: String, chosen: Set<String> = emptySet()) =
        OkHttpClient.Builder()
            // Every name resolves to this machine, as a hostile DNS record would have it.
            .dns(
                object : Dns {
                    override fun lookup(hostname: String) = listOf(loopback)
                },
            )
            .addNetworkInterceptor(LocalNetworkGuard { it in chosen })
            .build()
            .newCall(Request.Builder().url(url).build())
            .execute()
            .use { it.code }

    @Test
    fun `an address on this device is not requested`() {
        shouldThrow<IOException> { get("http://127.0.0.1:${server.localPort}/admin") }

        requested shouldBe emptyList()
    }

    @Test
    fun `nor is a public name that resolves to one`() {
        shouldThrow<IOException> { get("http://pictures.example.com:${server.localPort}/admin") }

        requested shouldBe emptyList()
    }

    @Test
    fun `a server the user chose is reached`() {
        get("http://127.0.0.1:${server.localPort}/mine", chosen = setOf("127.0.0.1")) shouldBe 200
    }

    @Test
    fun `a redirect from it to somewhere not chosen is not followed`() {
        shouldThrow<IOException> {
            get("http://127.0.0.1:${server.localPort}/moved", chosen = setOf("127.0.0.1"))
        }

        requested shouldBe listOf("/moved")
    }

    /** Every client that fetches an address out of someone's content has to carry the guard. */
    @Test
    fun `pictures, video and downloads all use it`() {
        val clients = listOf(
            "core/images/ImageHttpClient.kt",
            "core/video/MediaOkHttpClientProvider.kt",
            "core/files/MediaDownloader.kt",
        )

        clients.filterNot { "keepOffTheLocalNetwork()" in File("src/main/kotlin/net/primal/android/$it").readText() }
            .shouldBe(emptyList())
    }
}
