package net.primal.android

import android.app.Application
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraXConfig
import coil3.SingletonImageLoader
import com.librenostr.android.BuildConfig
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.aakira.napier.Antilog
import io.github.aakira.napier.Napier
import javax.inject.Inject
import net.primal.android.core.images.PrimalImageLoaderFactory
import net.primal.android.core.images.buildCoil2ImageLoader
import net.primal.android.core.network.UserChosenHosts
import net.primal.android.core.tor.TorRuntimeBinder
import net.primal.android.networking.relays.OutboxRelayCoordinator
import net.primal.android.networking.relays.RelayBackoffNetworkBinder
import net.primal.android.user.accounts.UserAccountsStore
import net.primal.core.config.store.AppConfigInitializer
import net.primal.core.networking.tor.TorProxyContextHolder
import net.primal.data.account.repository.repository.factory.AccountRepositoryFactory
import net.primal.data.repository.factory.PrimalRepositoryFactory
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@HiltAndroidApp
class PrimalApp : Application(), CameraXConfig.Provider, coil.ImageLoaderFactory {

    @Inject
    lateinit var antilog: Set<@JvmSuppressWildcards Antilog>

    @Inject
    lateinit var imageLoaderFactory: PrimalImageLoaderFactory

    @Inject
    lateinit var userAccountsStore: Lazy<UserAccountsStore>

    // dagger.Lazy, not a direct @Inject field: OutboxRelayCoordinator's constructor chain reaches
    // RelayRepository -> NostrPublisher -> CachingImportRepository -> AndroidRepositoryFactory's
    // caching database, and that database throws until PrimalRepositoryFactory.init() has run
    // (below). A direct field is constructed eagerly during Hilt's injection pass inside
    // super.onCreate() — before init() gets the chance to run — and crashed the app on launch.
    // Lazy defers actual construction to the explicit .get() call after init(), while still only
    // building it once, at process start, rather than whenever something else first touches it.
    @Inject
    lateinit var outboxRelayCoordinatorLazy: Lazy<OutboxRelayCoordinator>

    @Inject
    lateinit var relayNotificationCoordinator: Lazy<net.primal.android.core.push.RelayNotificationCoordinator>

    override fun onCreate() {
        // Must run before super.onCreate(): the Ktor OkHttp engine factory has no Hilt scope to
        // receive a Context from, and Hilt's field injection for this class (crashReporter,
        // imageLoaderFactory below) happens during super.onCreate() — this needs to be ready
        // before anything in that graph could construct an HttpClient.
        TorProxyContextHolder.seed(this)
        // Starts the built-in Tor engine when the saved settings ask for it, and watches the
        // foreground/background and network changes it has to react to. Also before super.onCreate():
        // the first connection any client makes may already need the engine's port.
        TorRuntimeBinder.bind(this)
        // Forgives every relay's connection backoff when the device switches network or gets its
        // internet access back, so relays that only failed because the phone was offline are not
        // left waiting out minutes of backoff once it is online again.
        RelayBackoffNetworkBinder.bind(this)
        super.onCreate()
        AppConfigInitializer.init(context = this@PrimalApp)
        PrimalRepositoryFactory.init(context = this@PrimalApp)
        AccountRepositoryFactory.init(
            context = this@PrimalApp,
            enableDbEncryption = !BuildConfig.DEBUG,
        )

        // Media servers the user chose stay reachable even when they are on the local network.
        UserChosenHosts.provider = {
            userAccountsStore.get().userAccounts.value
                .flatMap { it.blossomServers }
                .mapNotNull { it.toHttpUrlOrNull()?.host }
                .toSet()
        }
        SingletonImageLoader.setSafe(imageLoaderFactory)
        antilog.forEach { Napier.base(it) }
        // Triggers OutboxRelayCoordinator's construction (and its init{} enrichment loop) now
        // that PrimalRepositoryFactory.init() above has already run — see the field's own comment.
        outboxRelayCoordinatorLazy.get()
        relayNotificationCoordinator.get().start()
    }

    // Supplies CameraX's configuration directly instead of letting it discover one at runtime by
    // querying the PackageManager for androidx.camera.core.impl.MetadataHolderService, a disabled
    // placeholder <service> that camera-camera2 merges into the manifest for exactly that lookup.
    // Providing it here (called lazily, only when something actually initializes CameraX, i.e. when
    // the QR scanner opens) lets AndroidManifest.xml drop that placeholder instead of shipping a
    // service that does nothing and reads as unexplained to anyone auditing the manifest.
    override fun getCameraXConfig(): CameraXConfig = Camera2Config.defaultConfig()

    // Coil 2's singleton, which Markwon uses for the images inside articles. Coil 3's is set above.
    override fun newImageLoader(): coil.ImageLoader = buildCoil2ImageLoader(this)
}
