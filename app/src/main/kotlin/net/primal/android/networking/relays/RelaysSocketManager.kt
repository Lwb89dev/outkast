package net.primal.android.networking.relays

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.intOrNull
import net.primal.android.networking.relays.errors.NostrPublishException
import net.primal.android.nostr.notary.NostrNotary
import net.primal.android.user.accounts.active.ActiveAccountStore
import net.primal.android.user.db.UsersDatabase
import net.primal.android.user.domain.Relay
import net.primal.android.user.domain.RelayKind
import net.primal.android.user.domain.cleanWebSocketUrl
import net.primal.android.user.domain.mapToRelayDO
import net.primal.android.user.domain.toRelay
import net.primal.core.networking.sockets.NostrSocketClientFactory
import net.primal.core.networking.sockets.RelayConnectionBackoff
import net.primal.core.networking.tor.RouteController
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.cryptography.SignResult
import net.primal.domain.nostr.relay.RelayEventSubscriber
import net.primal.domain.nostr.relay.RelayFilter
import net.primal.domain.nostr.relay.RelayQueryOutcome

@Singleton
@Suppress("TooManyFunctions")
class RelaysSocketManager @Inject constructor(
    private val dispatchers: DispatcherProvider,
    private val nostrSocketClientFactory: NostrSocketClientFactory,
    private val activeAccountStore: ActiveAccountStore,
    private val usersDatabase: UsersDatabase,
    private val nostrNotary: NostrNotary,
    private val routeController: RouteController,
) : RelayEventSubscriber {

    private val scope = CoroutineScope(dispatchers.io())
    private val relayPoolsMutex = Mutex()

    private var relaysObserverJob: Job? = null

    private fun buildRelayPool(signAuthEvent: (suspend (String, String) -> NostrEvent?)? = null) =
        RelayPool(
            dispatchers = dispatchers,
            nostrSocketClientFactory = nostrSocketClientFactory,
            signAuthEvent = signAuthEvent,
        )

    // Only the account's own relays are worth authenticating to. The fallback pool is relays the
    // user did not choose — proving who is asking there would leak more than that relationship
    // calls for.
    private val userRelaysPool: RelayPool = buildRelayPool(signAuthEvent = ::signAuthChallenge)
    private val fallbackRelaysPool: RelayPool = buildRelayPool()

    // Relays picked from the follow list's NIP-65 write relays, not by the user. They used to be
    // merged into userRelaysPool, which meant they answered NIP-42 challenges signed as the user
    // and received private-scope REQs (DMs, mute lists) meant only for the account's own relays.
    // Their own pool keeps them to what they are for: reading public notes by the people followed.
    private val outboxEnrichmentPool: RelayPool = buildRelayPool()

    // NIP-50 relays, used only by queries that carry a search term and never authenticated to. Its
    // sockets are opened by the first such query, not at startup.
    private val searchRelaysPool: RelayPool = buildRelayPool().apply {
        changeRelays(SEARCH_RELAY_URLS.map { it.toRelay() })
    }

    val userRelayPoolStatus = userRelaysPool.relayPoolStatus
    val fallbackRelayPoolStatus = fallbackRelaysPool.relayPoolStatus

    init {
        initFallbackRelaysPool()
        observeActiveUserId()
        observeNetworkRoute()
    }

    /**
     * Reconnects every relay when the network mode changes.
     *
     * The transport already closes every socket opened the old way (see `RouteController`), so no
     * relay can keep talking over the route the user just turned off. This makes the pools react
     * deliberately rather than by noticing a dropped connection: sockets are closed cleanly, the
     * status shown in the relay list is reset, and the relays come back at once by the new route
     * instead of on their next use.
     */
    private fun observeNetworkRoute() =
        scope.launch {
            routeController.state
                .map { it.epoch }
                .distinctUntilChanged()
                .drop(1)
                .collect { resetAllConnections() }
        }

    private suspend fun resetAllConnections() {
        // A relay that failed over the old route says nothing about the new one: Tor reaches
        // onion relays a direct connection never can, and a direct connection is not subject to a
        // flaky exit node. Without this, relays would sit out a backoff earned on a route that is
        // no longer in use.
        RelayConnectionBackoff.Shared.resetAll()
        relayPoolsMutex.withLock {
            userRelaysPool.resetConnections()
            fallbackRelaysPool.resetConnections()
            outboxEnrichmentPool.resetConnections()
            searchRelaysPool.resetConnections()
        }
        connectPool(userRelaysPool)
        connectPool(fallbackRelaysPool)
        connectPool(outboxEnrichmentPool)
    }

    private fun initFallbackRelaysPool() {
        fallbackRelaysPool.changeRelays(FALLBACK_RELAYS)
        connectPool(fallbackRelaysPool)
    }

    private fun connectPool(pool: RelayPool) {
        pool.relays.forEach { relay ->
            scope.launch { pool.tryConnectingToRelay(relay.url) }
        }
    }

    private fun observeActiveUserId() =
        scope.launch {
            activeAccountStore.activeUserId.collect { userId ->
                when {
                    userId.isEmpty() -> {
                        relaysObserverJob?.cancel()
                        relaysObserverJob = null
                        clearRelayPools()
                    }

                    else -> {
                        relaysObserverJob?.cancel()
                        relaysObserverJob = observeRelays(userId)
                    }
                }
            }
        }

    private fun observeRelays(userId: String): Job =
        scope.launch {
            usersDatabase.relays().observeRelays(userId = userId).collect { relays ->
                val userRelays = relays.filter { it.kind == RelayKind.UserRelay }.map { it.mapToRelayDO() }
                updateRelayPools(regularRelays = userRelays)
            }
        }

    // The account's own configured relays (from the DB, editable in Settings > Manage Relays, fed
    // to userRelaysPool) and a bounded set of the follow list's most common NIP-65 write relays
    // (added by OutboxRelayCoordinator, fed to outboxEnrichmentPool) so queries reach relays that
    // actually carry a given author's content. Kept as two separate fields so either source can
    // update independently without the other's most recent value being lost.
    private var latestConfiguredUserRelays: List<Relay> = emptyList()
    private var latestOutboxEnrichmentRelays: List<Relay> = emptyList()

    private suspend fun updateRelayPools(regularRelays: List<Relay>?) {
        relayPoolsMutex.withLock {
            latestConfiguredUserRelays = regularRelays.orEmpty()
            applyRelayPoolChangeLocked()
        }
    }

    /**
     * Adds [relays] to the query pool only — never written to `usersDatabase.relays()`, so they
     * never appear in Settings > Manage Relays as if the user had added them. Callers must mark
     * every relay `write = false`: this set exists to widen where the pool *reads* from, never to
     * add a publish target the user didn't choose.
     */
    suspend fun updateOutboxEnrichmentRelays(relays: List<Relay>) {
        relayPoolsMutex.withLock {
            latestOutboxEnrichmentRelays = relays
            applyRelayPoolChangeLocked()
        }
    }

    /** Call under [relayPoolsMutex]. */
    private fun applyRelayPoolChangeLocked() {
        if (userRelaysPool.relays != latestConfiguredUserRelays) {
            userRelaysPool.changeRelays(relays = latestConfiguredUserRelays)
            connectPool(userRelaysPool)
        }
        val configuredUrls = latestConfiguredUserRelays.map { it.url }.toSet()
        val enrichment = latestOutboxEnrichmentRelays
            .filterNot { it.url in configuredUrls }
            .map { it.copy(read = true, write = false) }
        if (outboxEnrichmentPool.relays != enrichment) {
            outboxEnrichmentPool.changeRelays(relays = enrichment)
            connectPool(outboxEnrichmentPool)
        }
    }

    private suspend fun clearRelayPools() =
        relayPoolsMutex.withLock {
            latestOutboxEnrichmentRelays = emptyList()
            userRelaysPool.closePool()
            outboxEnrichmentPool.closePool()
        }

    @Throws(NostrPublishException::class)
    suspend fun publishEvent(nostrEvent: NostrEvent) {
        if (userRelaysPool.hasRelays()) {
            userRelaysPool.publishEvent(nostrEvent = nostrEvent)
        } else {
            fallbackRelaysPool.publishEvent(nostrEvent = nostrEvent)
        }
    }

    @Throws(NostrPublishException::class)
    suspend fun publishEvent(nostrEvent: NostrEvent, relays: List<Relay>) {
        val customPool = buildRelayPool(signAuthEvent = ::signAuthChallenge)
        try {
            // No connect-everything-first loop here (nor in the two methods below): it dialled the
            // relays one after another, so a single unreachable relay held up the whole operation
            // for its full connect timeout before anything was even sent. Every relay leg of a
            // publish, query or subscription connects itself, in parallel, under its own deadline.
            customPool.changeRelays(relays = relays)
            customPool.publishEvent(nostrEvent = nostrEvent)
        } finally {
            customPool.destroy()
        }
    }

    /** Queries only the supplied relays; used for NIP-17 inboxes without a public fallback. */
    suspend fun queryEvents(filter: RelayFilter, relays: List<Relay>): RelayPoolQueryResult {
        val customPool = buildRelayPool(signAuthEvent = ::signAuthChallenge)
        return try {
            customPool.changeRelays(relays)
            customPool.query(filter.toJsonObject())
        } finally {
            customPool.destroy()
        }
    }

    /** Keeps a private REQ on exactly the supplied NIP-17 relays for the collector's lifetime. */
    fun subscribeEvents(filter: RelayFilter, relays: List<Relay>): Flow<NostrEvent> =
        flow {
            val customPool = buildRelayPool(signAuthEvent = ::signAuthChallenge)
            try {
                customPool.changeRelays(relays)
                emitAll(customPool.subscribe(filter.toJsonObject()))
            } finally {
                customPool.destroy()
            }
        }

    suspend fun queryAccountEvents(
        userId: String,
        filter: RelayFilter,
        relays: List<Relay>,
    ): RelayPoolQueryResult {
        val customPool = buildRelayPool { challenge, url -> signAccountAuthChallenge(userId, challenge, url) }
        return try {
            customPool.changeRelays(relays)
            customPool.query(filter.toJsonObject())
        } finally {
            customPool.destroy()
        }
    }

    /** Background accounts authenticate as themselves, never as the account visible in the UI. */
    fun subscribeAccountEvents(
        userId: String,
        filter: RelayFilter,
        relays: List<Relay>,
        authenticate: Boolean = true,
    ): Flow<NostrEvent> =
        flow {
            val signAuth: (suspend (String, String) -> NostrEvent?)? = if (authenticate) {
                { challenge, url -> signAccountAuthChallenge(userId, challenge, url) }
            } else {
                null
            }
            val customPool = buildRelayPool(signAuthEvent = signAuth)
            try {
                customPool.changeRelays(relays)
                emitAll(customPool.subscribe(filter.toJsonObject()))
            } finally {
                customPool.destroy()
            }
        }

    fun configuredUserRelays(userId: String): List<Relay> =
        usersDatabase.relays().findRelays(userId = userId, kind = RelayKind.UserRelay).map { it.mapToRelayDO() }

    /**
     * The user is looking at their relays and asked for them to be connected (the network settings
     * screen does this when it opens): every relay gets a fresh attempt now instead of after its
     * remaining backoff, which could otherwise be minutes for a relay that failed a while ago.
     */
    fun tryConnectingToAllUserRelays() {
        RelayConnectionBackoff.Shared.resetAll()
        userRelaysPool.relays.forEach {
            scope.launch {
                userRelaysPool.tryConnectingToRelay(it.url)
            }
        }
    }

    /** An explicit retry of one relay: forgives its backoff first, same as above. */
    suspend fun tryConnectingToUserRelay(url: String) {
        // Same canonical form the socket client keys its backoff by (see NostrSocketClient.socketUrl).
        RelayConnectionBackoff.Shared.reset(url.trim().cleanWebSocketUrl())
        userRelaysPool.tryConnectingToRelay(url)
    }

    suspend fun queryEvents(filter: JsonObject): RelayPoolQueryResult {
        // A REQ for a private kind discloses the user's pubkey and what they are reading to every
        // relay that receives it. Never broadcast those queries to relays the user did not choose,
        // including when the account has no configured relays and the result must stay empty.
        val skipFallback = filter.isPrivateScopeFilter()
        return coroutineScope {
            // Query both pools. Account relays are authoritative for private/follow data, while
            // public notes are often replicated only on fallback relays. Returning the first
            // non-empty pool made a single matching event suppress the rest of the network and
            // left the home feed empty after the Primal cache was removed.
            val userHasRelays = userRelaysPool.hasRelays()
            // Measured on-device: the account relays answer in about half a second, while the
            // public pool — the same REQ, fanned out to more sockets, behind its own 4-slot gate —
            // routinely sat queued long enough to hit its 4s cap. The cap then cancelled it and
            // threw away everything it had collected, so every sequential stage of a feed or
            // notifications load cost a flat 4s for nothing. The account pool is now the answer;
            // the public pool only supplements it for a short grace after that answer lands, and
            // keeps whatever it collected by then instead of losing it.
            val settleFallback = CompletableDeferred<Unit>()
            val giveUpOnFallback = CompletableDeferred<Unit>()
            // A hard cap on the public pool measured from right now — time spent queued for one
            // of its gate permits included. Without it, a query whose account-relay answer was
            // empty waited on the public pool with no bound at all: measured at up to 17s, which
            // stalled the session-start notification sync on a single missing quoted note.
            val fallbackCap = launch {
                delay(FALLBACK_QUERY_TIMEOUT_MS)
                settleFallback.complete(Unit)
                delay(FALLBACK_SETTLE_MARGIN_MS)
                giveUpOnFallback.complete(Unit)
            }
            val fallback = async {
                if (skipFallback) {
                    RelayPoolQueryResult()
                } else {
                    fallbackRelaysPool.query(
                        filter = filter,
                        timeoutMs = FALLBACK_QUERY_TIMEOUT_MS,
                        settleSignal = settleFallback,
                    )
                }
            }
            val searchDeferred = async { querySearchRelays(filter) }
            // Never for a private-scope REQ — even when the account has no relays of its own, a
            // relay the user never chose has no business learning who they DM or mute.
            val enrichmentDeferred = async {
                if (filter.isPrivateScopeFilter() || !outboxEnrichmentPool.hasRelays()) {
                    RelayPoolQueryResult()
                } else {
                    withTimeoutOrNull(RelayPool.SUBSCRIBE_TIMEOUT.toLong()) {
                        outboxEnrichmentPool.query(filter = filter, timeoutMs = USER_QUERY_TIMEOUT_MS)
                    } ?: RelayPoolQueryResult()
                }
            }
            val ownAccount = if (userHasRelays) {
                // The pool's own deadline returns a partial result; this outer bound only guards
                // against a query stuck waiting for a gate permit.
                withTimeoutOrNull(RelayPool.SUBSCRIBE_TIMEOUT.toLong()) {
                    userRelaysPool.query(filter = filter, timeoutMs = USER_QUERY_TIMEOUT_MS)
                } ?: RelayPoolQueryResult()
            } else {
                RelayPoolQueryResult()
            }
            val enrichment = enrichmentDeferred.await()
            val account = RelayPoolQueryResult(
                events = ownAccount.events + enrichment.events,
                eoseRelays = ownAccount.eoseRelays + enrichment.eoseRelays,
                failedRelays = ownAccount.failedRelays + enrichment.failedRelays,
                duplicateCount = ownAccount.duplicateCount + enrichment.duplicateCount,
            )

            // Only cut the public pool short early when the account relays actually produced
            // something: content they do not hold at all still gets the public pool's full cap,
            // and an account with no relays configured relies on it entirely.
            val graceTimer = if (account.events.isNotEmpty()) {
                launch {
                    delay(FALLBACK_GRACE_AFTER_USER_MS)
                    settleFallback.complete(Unit)
                    delay(FALLBACK_SETTLE_MARGIN_MS)
                    giveUpOnFallback.complete(Unit)
                }
            } else {
                null
            }
            // Settling makes a running public query hand back what it has; one still queued for a
            // gate permit by then has collected nothing, so it is dropped instead of waited for.
            val public = select {
                fallback.onAwait { it }
                giveUpOnFallback.onAwait { null }
            } ?: RelayPoolQueryResult().also { fallback.cancel() }
            // coroutineScope waits for its children: the timers must not keep this call open.
            fallbackCap.cancel()
            graceTimer?.cancel()
            val search = searchDeferred.await()
            RelayPoolQueryResult(
                events = (account.events + search.events + public.events).distinctBy { it.id },
                eoseRelays = account.eoseRelays + search.eoseRelays + public.eoseRelays,
                failedRelays = account.failedRelays + search.failedRelays + public.failedRelays,
                duplicateCount = account.duplicateCount + search.duplicateCount + public.duplicateCount,
            )
        }
    }

    /** The NIP-50 relays, for queries that carry a search term; nothing for any other. */
    private suspend fun querySearchRelays(filter: JsonObject): RelayPoolQueryResult {
        if ("search" !in filter || filter.isPrivateScopeFilter()) return RelayPoolQueryResult()
        return withTimeoutOrNull(RelayPool.SUBSCRIBE_TIMEOUT.toLong()) {
            searchRelaysPool.query(filter = filter, timeoutMs = SEARCH_QUERY_TIMEOUT_MS)
        } ?: RelayPoolQueryResult()
    }

    override suspend fun query(filter: RelayFilter): List<NostrEvent> {
        return queryEvents(filter.toJsonObject()).events
    }

    /**
     * The same query, plus whether any relay answered it.
     *
     * [queryEvents] never throws: a pool with every relay failed, backing off or timed out hands
     * back an empty result exactly like one whose relays all said "nothing more". The per-relay
     * bookkeeping already tells them apart, a relay that reached EOSE is in `eoseRelays` and one
     * that did not is in `failedRelays`, so an answer is an EOSE or an event from anyone.
     */
    override suspend fun queryWithOutcome(filter: RelayFilter): RelayQueryOutcome {
        val result = queryEvents(filter.toJsonObject())
        return RelayQueryOutcome(
            events = result.events,
            answered = result.events.isNotEmpty() || result.eoseRelays.isNotEmpty(),
            reachedEose = result.eoseRelays.isNotEmpty(),
        )
    }

    override fun subscribe(filter: RelayFilter): Flow<NostrEvent> {
        val jsonFilter = filter.toJsonObject()
        if (jsonFilter.isPrivateScopeFilter() && !userRelaysPool.hasRelays()) return emptyFlow()
        val pool = userRelaysPool.takeIf { it.hasRelays() } ?: fallbackRelaysPool
        return pool.subscribe(jsonFilter)
    }

    fun lastQueryStats() = userRelaysPool.lastQueryStats.value ?: fallbackRelaysPool.lastQueryStats.value

    fun activeSubscriptionCount(): Int =
        userRelaysPool.activeSubscriptionCount() +
            fallbackRelaysPool.activeSubscriptionCount() +
            outboxEnrichmentPool.activeSubscriptionCount()

    /**
     * Signs a relay's NIP-42 challenge as the active account.
     *
     * The event kind is already in the app's Amber permission set — declared for exactly this —
     * so for the common case this returns synchronously with no prompt: Amber answers a
     * pre-approved kind over its content provider without ever opening. A read-only account, or an
     * external signer that has not granted the permission, cannot produce a signature at all; both
     * fail here the same way a relay would if it simply never authenticates, no worse than today.
     */
    private suspend fun signAuthChallenge(challenge: String, relayUrl: String): NostrEvent? {
        return signAccountAuthChallenge(activeAccountStore.activeUserId(), challenge, relayUrl)
    }

    private suspend fun signAccountAuthChallenge(
        userId: String,
        challenge: String,
        relayUrl: String,
    ): NostrEvent? {
        if (userId.isEmpty()) return null
        val unsigned = NostrUnsignedEvent(
            pubKey = userId,
            kind = NostrEventKind.ClientAuthentication.value,
            tags = listOf(
                buildJsonArray {
                    add(JsonPrimitive("relay"))
                    add(JsonPrimitive(relayUrl))
                },
                buildJsonArray {
                    add(JsonPrimitive("challenge"))
                    add(JsonPrimitive(challenge))
                },
            ),
            content = "",
        )
        return when (val result = nostrNotary.signNostrEvent(unsigned)) {
            is SignResult.Signed -> result.event
            is SignResult.Rejected -> null
        }
    }

    private fun JsonObject.isPrivateScopeFilter(): Boolean {
        val kinds = (this["kinds"] as? JsonArray) ?: return false
        return kinds
            .mapNotNull { (it as? JsonPrimitive)?.intOrNull }
            .any { kind -> kind in PRIVATE_SCOPE_KINDS }
    }

    private companion object {
        // Keep the account pool responsive, then give healthy public relays a separate window.
        // These bounds are intentionally distinct so a slow account relay cannot cancel fallback.
        const val USER_QUERY_TIMEOUT_MS = 3_500L
        const val FALLBACK_QUERY_TIMEOUT_MS = 4_000L

        /** Full-text search is slower than a filter lookup; these relays answered in up to ~2 s. */
        const val SEARCH_QUERY_TIMEOUT_MS = 5_000L

        /**
         * How long the public pool may keep adding events after the account relays have answered.
         * The two start together, so by then it has already had as long as the account relays
         * took (about half a second, measured) plus this.
         */
        const val FALLBACK_GRACE_AFTER_USER_MS = 500L

        /** Time for a settled public query to hand back what it collected. */
        const val FALLBACK_SETTLE_MARGIN_MS = 300L

        // Kinds where the request itself is sensitive, not just the payload: direct messages and
        // mute lists reveal who the user talks to and who they block.
        val PRIVATE_SCOPE_KINDS = setOf(
            NostrEventKind.EncryptedDirectMessages.value,
            NostrEventKind.GiftWrap.value,
            NostrEventKind.MuteList.value,
            NostrEventKind.StreamMuteList.value,
        )
    }
}
