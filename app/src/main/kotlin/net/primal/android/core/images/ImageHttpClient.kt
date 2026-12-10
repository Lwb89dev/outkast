package net.primal.android.core.images

import android.content.Context
import net.primal.android.core.network.keepOffTheLocalNetwork
import net.primal.core.networking.tor.applyNetworkRoute
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * The HTTP client every image loader fetches with.
 *
 * A Coil loader that is not given one builds its own, and that one connects directly whatever network
 * mode the user chose — so every loader the app creates has to be handed this.
 */
internal val imageHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .addInterceptor(::identifyToWikimedia)
        .keepOffTheLocalNetwork()
        .applyNetworkRoute()
        .build()
}

/**
 * For what still runs on Coil 2: Markwon's image plugin, which draws the `<img>` of an article, and
 * the icons of the signer's notifications.
 */
fun buildCoil2ImageLoader(context: Context): coil.ImageLoader =
    coil.ImageLoader.Builder(context)
        .okHttpClient { imageHttpClient }
        .build()

/**
 * Wikimedia Commons rejects Coil's default Android user agent with HTTP 403. The referer also makes
 * thumbnail requests indistinguishable from a normal Commons page load.
 */
private fun identifyToWikimedia(chain: Interceptor.Chain): Response {
    val request = chain.request()
    val host = request.url.host
    if (host != "upload.wikimedia.org" && !host.endsWith(".wikimedia.org")) return chain.proceed(request)

    return chain.proceed(
        request.newBuilder()
            .header("User-Agent", "OUTKAST/1.0")
            .header("Referer", "https://commons.wikimedia.org/")
            .build(),
    )
}
