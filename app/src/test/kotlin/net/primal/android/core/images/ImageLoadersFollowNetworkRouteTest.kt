package net.primal.android.core.images

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.request.ImageRequest
import io.kotest.matchers.ints.shouldBeGreaterThan
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import net.primal.core.networking.tor.NetworkMode
import net.primal.core.networking.tor.NetworkRoute
import net.primal.core.networking.tor.RouteConfig
import net.primal.core.networking.tor.TorEngineType
import net.primal.core.networking.tor.TorProxyContextHolder
import net.primal.core.utils.runCatching
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Coil, left to itself, builds its own HTTP client, which connects directly whatever the user chose.
 * Each image loader is asked for a picture with Tor mode on and a stand-in SOCKS proxy: a connection
 * arriving there is the proof the request did not leave by another way. The host name does not exist,
 * so nothing reaches the network either way.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ImageLoadersFollowNetworkRouteTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val proxyConnections = AtomicInteger()
    private lateinit var proxy: ServerSocket
    private lateinit var previousRoute: RouteConfig

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        TorProxyContextHolder.seed(context)
        proxy = ServerSocket(0)
        thread(isDaemon = true) {
            runCatching {
                while (true) {
                    proxy.accept().use { proxyConnections.incrementAndGet() }
                }
            }
        }
        previousRoute = NetworkRoute.controller.config
        NetworkRoute.controller.update(
            RouteConfig(mode = NetworkMode.TOR, engine = TorEngineType.ORBOT, orbotPort = proxy.localPort),
        )
    }

    @After
    fun tearDown() {
        NetworkRoute.controller.update(previousRoute)
        proxy.close()
        Dispatchers.resetMain()
    }

    private fun load(loader: coil3.ImageLoader) =
        runBlocking {
            withTimeout(TIMEOUT) {
                loader.execute(ImageRequest.Builder(context).data(PICTURE).build())
            }
        }

    @Test
    fun `avatars are fetched through Tor`() {
        load(AvatarCoilImageLoader.provideImageLoader(context))

        proxyConnections.get() shouldBeGreaterThan 0
    }

    @Test
    fun `still avatars are fetched through Tor`() {
        load(AvatarCoilImageLoader.provideNoGifsImageLoader(context))

        proxyConnections.get() shouldBeGreaterThan 0
    }

    @Test
    fun `feed images are fetched through Tor`() {
        load(PrimalImageLoaderFactory().newImageLoader(context))

        proxyConnections.get() shouldBeGreaterThan 0
    }

    /** What draws the images inside an article, and the signer's notification icons. */
    @Test
    fun `article images are fetched through Tor`() {
        runBlocking {
            withTimeout(TIMEOUT) {
                buildCoil2ImageLoader(context)
                    .execute(coil.request.ImageRequest.Builder(context).data(PICTURE).build())
            }
        }

        proxyConnections.get() shouldBeGreaterThan 0
    }

    private companion object {
        const val PICTURE = "https://pictures.example.invalid/avatar.png"
        val TIMEOUT = 20.seconds
    }
}
