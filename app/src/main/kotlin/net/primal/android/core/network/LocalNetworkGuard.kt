package net.primal.android.core.network

import java.io.IOException
import java.net.Proxy
import net.primal.core.utils.security.LocalHosts
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * Pictures and videos are fetched from whatever address a note names, so without this anyone could
 * make the app send requests to the user's router, or to anything else on their network, just by
 * being scrolled past.
 *
 * It runs on every hop, so a redirect cannot get around it, and also looks at the address a name
 * resolved to, so a public name pointing at a private address does not either.
 */
class LocalNetworkGuard(private val isChosenByTheUser: (host: String) -> Boolean) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        val route = chain.connection()?.route()
        // Through a proxy such as Tor the name is resolved at the far end, and the address here is not
        // the server's.
        val address = route?.takeIf { it.proxy.type() == Proxy.Type.DIRECT }?.socketAddress?.address
        val local = LocalHosts.isLocal(host) ||
            address?.hostAddress?.let { LocalHosts.isLocal(it.substringBefore('%')) } == true

        if (local && !isChosenByTheUser(host)) {
            throw IOException("Content from others cannot reach the local network.")
        }
        return chain.proceed(chain.request())
    }
}

/**
 * The hosts the user pointed the app at themselves, such as a media server at home. Filled in by the
 * application once the accounts are available.
 */
object UserChosenHosts {
    @Volatile
    var provider: () -> Set<String> = { emptySet() }
}

/** For clients that fetch addresses found in other people's content. */
fun OkHttpClient.Builder.keepOffTheLocalNetwork(): OkHttpClient.Builder =
    addNetworkInterceptor(LocalNetworkGuard { it in UserChosenHosts.provider() })
