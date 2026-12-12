package net.primal.android.networking.relays

import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import net.primal.android.networking.relays.errors.NostrPublishException
import net.primal.android.user.domain.Relay
import net.primal.core.networking.sockets.NostrIncomingMessage
import net.primal.core.networking.sockets.NostrSocketClient
import net.primal.core.networking.sockets.NostrSocketClientFactory
import net.primal.core.testing.CoroutinesTestRule
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.runCatching
import net.primal.domain.common.exception.NetworkException
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.serialization.toNostrJsonObject
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
// One class on purpose: every case here drives the same RelayPool through the same fake
// socket factory, and splitting it would duplicate that harness in each new file.
@Suppress("LargeClass")
class RelayPoolTest {

    @get:Rule
    val coroutinesTestRule = CoroutinesTestRule()

    private fun buildNostrEvent(
        eventId: String,
        kind: Int = 1,
        pubKey: String = "01234",
    ): NostrEvent {
        return NostrEvent(
            id = eventId,
            pubKey = pubKey,
            kind = kind,
            content = "",
            createdAt = System.currentTimeMillis() / 1_000,
            sig = "sig",
        )
    }

    private fun buildRelayPool(
        nostrSocketClientFactory: NostrSocketClientFactory = mockk(relaxed = true),
        signAuthEvent: (suspend (String, String) -> NostrEvent?)? = null,
    ) = RelayPool(
        dispatchers = coroutinesTestRule.dispatcherProvider,
        nostrSocketClientFactory = nostrSocketClientFactory,
        signAuthEvent = signAuthEvent,
    )

    private fun buildSocketClientReturningOkMessageSuccessFalse(
        scope: CoroutineScope,
        eventId: String,
    ): NostrSocketClient {
        return mockk<NostrSocketClient>(relaxed = true) {
            every { incomingMessages } returns flowOf(
                NostrIncomingMessage.OkMessage(eventId = eventId, success = false),
            ).shareIn(
                scope = scope,
                started = SharingStarted.Lazily,
            )
            every { connectionGeneration } returns MutableStateFlow(0L)
        }
    }

    private fun buildSocketClientReturningOkMessageSuccessTrue(
        scope: CoroutineScope,
        eventId: String,
    ): NostrSocketClient {
        return mockk<NostrSocketClient>(relaxed = true) {
            every { incomingMessages } returns flowOf(
                NostrIncomingMessage.OkMessage(eventId = eventId, success = true),
            ).shareIn(
                scope = scope,
                started = SharingStarted.Lazily,
            )
            every { connectionGeneration } returns MutableStateFlow(0L)
        }
    }

    private fun buildSocketClientReturningNoticeMessage(scope: CoroutineScope): NostrSocketClient {
        return mockk<NostrSocketClient>(relaxed = true) {
            every { incomingMessages } returns flowOf(
                NostrIncomingMessage.NoticeMessage(message = "This is your notice!"),
            ).shareIn(
                scope = scope,
                started = SharingStarted.Lazily,
            )
            every { connectionGeneration } returns MutableStateFlow(0L)
        }
    }

    private fun buildSocketClientNotReturningAnything(scope: CoroutineScope): NostrSocketClient {
        return mockk<NostrSocketClient>(relaxed = true) {
            every { incomingMessages } returns emptyFlow<NostrIncomingMessage>().shareIn(
                scope = scope,
                started = SharingStarted.Lazily,
            )
            every { connectionGeneration } returns MutableStateFlow(0L)
        }
    }

    @Test(expected = NostrPublishException::class)
    fun publishEvent_throwsIfAllPublishesFail() =
        runTest {
            val relayPool = buildRelayPool()
            val eventId = "randomThrowId"
            val nostrEvent = buildNostrEvent(eventId = eventId)

            relayPool.socketClients = listOf(
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
            )

            relayPool.publishEvent(nostrEvent)
        }

    @Test
    fun publishEvent_responseArrivingBeforeCollectorIsNotLost() =
        runTest {
            val eagerDispatchers = object : DispatcherProvider {
                override fun io() = Dispatchers.Unconfined
                override fun main() = Dispatchers.Unconfined
            }
            val relayPool = RelayPool(
                dispatchers = eagerDispatchers,
                nostrSocketClientFactory = mockk(relaxed = true),
            )
            val eventId = "eager-response-id"
            val incoming = MutableSharedFlow<NostrIncomingMessage>(replay = 1).apply {
                tryEmit(
                    NostrIncomingMessage.OkMessage(
                        eventId = eventId,
                        success = false,
                        message = "blocked: not allowed",
                    ),
                )
            }
            relayPool.socketClients = listOf(
                mockk<NostrSocketClient>(relaxed = true) {
                    every { socketUrl } returns "wss://eager.example"
                    every { incomingMessages } returns incoming
                    every { connectionGeneration } returns MutableStateFlow(0L)
                },
            )

            val error = runCatching {
                relayPool.publishEvent(buildNostrEvent(eventId))
            }.exceptionOrNull()

            (error is NostrPublishException) shouldBe true
            error as NostrPublishException
            error.relayResults.single().relayUrl shouldBe "wss://eager.example"
            error.relayResults.single().result?.humanReadableMessage shouldBe "not allowed"
            testScheduler.currentTime shouldBe 0
        }

    @Test
    fun publishEvent_preservesNip20RejectionDetailsFromEveryRelay() =
        runTest {
            val relayPool = buildRelayPool()
            val eventId = "detailed-rejection-id"
            val rejections = listOf(
                Triple("wss://blocked.example", "blocked", "pubkey not registered"),
                Triple("wss://invalid.example", "invalid", "event creation date is too far off"),
            )
            relayPool.socketClients = rejections.map { (url, prefix, description) ->
                mockk<NostrSocketClient>(relaxed = true) {
                    every { socketUrl } returns url
                    every { incomingMessages } returns flowOf(
                        NostrIncomingMessage.OkMessage(
                            eventId = eventId,
                            success = false,
                            message = "$prefix: $description",
                        ),
                    ).shareIn(scope = this@runTest, started = SharingStarted.Lazily)
                    every { connectionGeneration } returns MutableStateFlow(0L)
                }
            }

            val error = runCatching {
                relayPool.publishEvent(buildNostrEvent(eventId = eventId))
            }.exceptionOrNull()

            (error is NostrPublishException) shouldBe true
            error as NostrPublishException
            val resultsByRelay = error.relayResults.associateBy { it.relayUrl }
            resultsByRelay.keys shouldBe rejections.map { it.first }.toSet()
            rejections.forEach { (url, prefix, description) ->
                val result = resultsByRelay.getValue(url).result
                result?.prefix?.wireValue shouldBe prefix
                result?.humanReadableMessage shouldBe description
                error.message?.contains("$url: $prefix: $description") shouldBe true
            }
        }

    @Test
    fun publishEvent_doesNotThrowIfAtLeastOnePublishIsSuccessful() =
        runTest {
            val relayPool = buildRelayPool()
            val eventId = "randomSuccessId"
            val nostrEvent = buildNostrEvent(eventId = eventId)

            relayPool.socketClients = listOf(
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessTrue(scope = this, eventId = eventId),
            )

            relayPool.publishEvent(nostrEvent)
        }

    @Test
    fun publishEvent_doesNotThrowIfWeHaveSuccessPublishAndSomeRelaysReturnNoticeMessage() =
        runTest {
            val relayPool = buildRelayPool()
            val eventId = "randomSuccessId2"
            val nostrEvent = buildNostrEvent(eventId = eventId)

            relayPool.socketClients = listOf(
                buildSocketClientReturningNoticeMessage(scope = this),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessTrue(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
            )

            relayPool.publishEvent(nostrEvent)
        }

    @Test
    fun publishEvent_throwsImmediatelyIfAllPublishesFail() =
        runTest {
            val relayPool = buildRelayPool()
            val eventId = "randomThrowId"
            val nostrEvent = buildNostrEvent(eventId = eventId)

            relayPool.socketClients = listOf(
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
            )

            val startTime = testScheduler.currentTime
            try {
                relayPool.publishEvent(nostrEvent)
            } catch (_: NostrPublishException) {
            }
            val endTime = testScheduler.currentTime

            endTime - startTime shouldBe 0
        }

    @Test
    fun publishEvent_timeoutsAfterSomeTimeIfWeAreStillWaitingAndNoSuccessfulMessages() =
        runTest {
            val relayPool = buildRelayPool()
            val eventId = "randomTimeoutId"
            val nostrEvent = buildNostrEvent(eventId = eventId)

            relayPool.socketClients = listOf(
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientReturningOkMessageSuccessFalse(scope = this, eventId = eventId),
                buildSocketClientNotReturningAnything(scope = this),
            )

            val startTime = testScheduler.currentTime
            try {
                relayPool.publishEvent(nostrEvent)
            } catch (_: NostrPublishException) {
            }
            val endTime = testScheduler.currentTime

            endTime - startTime shouldBe RelayPool.PUBLISH_TIMEOUT
        }

    @Test
    fun publishEvent_reSendsEventOnSocketRebuildAndSucceeds() =
        runTest {
            val relayPool = buildRelayPool()
            val eventId = "rebuildReplayId"
            val nostrEvent = buildNostrEvent(eventId = eventId)

            val incoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 64)
            val generation = MutableStateFlow(1L)
            val socketClient = mockk<NostrSocketClient>(relaxed = true) {
                every { incomingMessages } returns incoming
                every { connectionGeneration } returns generation
            }
            relayPool.socketClients = listOf(socketClient)

            val publishJob = launch { relayPool.publishEvent(nostrEvent) }

            // runCurrent (not advanceUntilIdle) so virtual time never reaches the publish timeout.
            // First generation: the EVENT is sent once, the collector is attached, relay stays silent.
            runCurrent()
            coVerify(exactly = 1) { socketClient.sendEVENT(any()) }
            publishJob.isActive shouldBe true

            // A staleness rebuild bumps the generation; the EVENT must be re-sent on the fresh socket.
            generation.value = 2L
            runCurrent()
            coVerify(exactly = 2) { socketClient.sendEVENT(any()) }

            // The OK arrives on the rebuilt socket and the publish completes without throwing.
            incoming.emit(NostrIncomingMessage.OkMessage(eventId = eventId, success = true))
            runCurrent()
            publishJob.isCompleted shouldBe true
        }

    @Test
    fun publishEvent_sendsOnlyToWriteRelays() =
        runTest {
            val eventId = "write-only"
            val writeIncoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 8)
            val readSocket = mockk<NostrSocketClient>(relaxed = true) {
                every { socketUrl } returns "wss://read.example"
                every { incomingMessages } returns MutableSharedFlow()
                every { connectionGeneration } returns MutableStateFlow(0L)
            }
            val writeSocket = mockk<NostrSocketClient>(relaxed = true) {
                every { socketUrl } returns "wss://write.example"
                every { incomingMessages } returns writeIncoming
                every { connectionGeneration } returns MutableStateFlow(0L)
            }
            val relayPool = buildRelayPool()
            relayPool.relays = listOf(
                Relay(url = "wss://read.example", read = true, write = false),
                Relay(url = "wss://write.example", read = false, write = true),
            )
            relayPool.socketClients = listOf(readSocket, writeSocket)

            val job = launch { relayPool.publishEvent(buildNostrEvent(eventId)) }
            runCurrent()
            writeIncoming.emit(NostrIncomingMessage.OkMessage(eventId = eventId, success = true))
            runCurrent()
            job.join()

            coVerify { writeSocket.sendEVENT(any()) }
            coVerify(exactly = 0) { readSocket.sendEVENT(any()) }
        }

    @Test
    fun publishEvent_matchesWriteRelayAfterSocketUrlNormalization() =
        runTest {
            val eventId = "normalized-write-relay"
            val incoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 8)
            val socket = mockk<NostrSocketClient>(relaxed = true) {
                // NostrSocketClientImpl canonicalises the URL it receives by dropping this slash.
                every { socketUrl } returns "wss://relay.example"
                every { incomingMessages } returns incoming
                every { connectionGeneration } returns MutableStateFlow(0L)
            }
            val relayPool = buildRelayPool()
            relayPool.relays = listOf(
                Relay(url = "  wss://relay.example/  ", read = true, write = true),
            )
            relayPool.socketClients = listOf(socket)

            val job = launch { relayPool.publishEvent(buildNostrEvent(eventId)) }
            runCurrent()
            incoming.emit(NostrIncomingMessage.OkMessage(eventId = eventId, success = true))
            runCurrent()
            job.join()

            coVerify { socket.sendEVENT(any()) }
        }

    @Test
    fun query_sendsOnlyToReadRelays() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-read" }
            val event = buildNostrEvent("from-read")
            val readIncoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val writeIncoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val readSocket = buildQuerySocket("wss://read.example", readIncoming)
            val writeSocket = buildQuerySocket("wss://write.example", writeIncoming)
            relayPool.relays = listOf(
                Relay(url = "wss://read.example", read = true, write = false),
                Relay(url = "wss://write.example", read = false, write = true),
            )
            relayPool.socketClients = listOf(readSocket, writeSocket)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1))) }
            runCurrent()
            readIncoming.emit(NostrIncomingMessage.EventMessage(subscriptionId = "sub-read", nostrEvent = event))
            readIncoming.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-read"))
            runCurrent()

            val result = deferred.await()
            result.events.map { it.id } shouldBe listOf("from-read")
            coVerify { readSocket.sendREQ("sub-read", any()) }
            coVerify(exactly = 0) { writeSocket.sendREQ(any(), any()) }
        }

    @Test
    fun query_doesNotLoseImmediateRelayResponse() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-immediate" }
            val event = buildNostrEvent("immediate")
            val incoming = MutableSharedFlow<NostrIncomingMessage>()
            val socket = buildQuerySocket("wss://fast.example", incoming)
            coEvery { socket.sendREQ("sub-immediate", any()) } coAnswers {
                launch {
                    incoming.emit(
                        NostrIncomingMessage.EventMessage(
                            subscriptionId = "sub-immediate",
                            nostrEvent = event,
                        ),
                    )
                    incoming.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-immediate"))
                }
            }
            relayPool.socketClients = listOf(socket)

            val result = relayPool.query(buildRelayFilter(kinds = listOf(1)))

            result.events.map { it.id } shouldBe listOf("immediate")
            result.eoseRelays shouldBe setOf("wss://fast.example")
        }

    /**
     * A relay is not trusted to have applied the filter it was sent. A valid signature only says who
     * wrote an event, so without this check any one relay could answer "Alice's follow list" with
     * Mallory's, and the app would adopt it as Alice's.
     */
    @Test
    fun query_dropsEventsTheFilterDidNotAskFor() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-hostile" }
            val incoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            relayPool.socketClients = listOf(buildQuerySocket("wss://hostile.example", incoming))
            val asked = buildNostrEvent("asked", kind = 3, pubKey = "alice")
            val otherAuthor = buildNostrEvent("other-author", kind = 3, pubKey = "mallory")
            val otherKind = buildNostrEvent("other-kind", kind = 10_002, pubKey = "alice")

            val deferred = async {
                relayPool.query(buildRelayFilter(kinds = listOf(3), authors = listOf("alice")))
            }
            runCurrent()
            listOf(otherAuthor, otherKind, asked).forEach {
                incoming.emit(NostrIncomingMessage.EventMessage(subscriptionId = "sub-hostile", nostrEvent = it))
            }
            incoming.emit(
                NostrIncomingMessage.EventsMessage(
                    subscriptionId = "sub-hostile",
                    nostrEvents = listOf(otherAuthor.copy(id = "batched-other-author")),
                ),
            )
            incoming.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-hostile"))
            runCurrent()

            deferred.await().events.map { it.id } shouldBe listOf("asked")
        }

    @Test
    fun subscribe_recoversWhenTheFirstConnectionAttemptWasOffline() =
        runTest {
            val pool = buildRelayPool()
            pool.subscriptionIdFactory = { "recover" }
            val incoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val socket = buildQuerySocket("wss://recovered", incoming)
            var attempts = 0
            coEvery { socket.ensureSocketConnectionOrThrow() } answers {
                attempts++
                check(attempts != 1) { "offline" }
            }
            pool.socketClients = listOf(socket)
            val received = mutableListOf<NostrEvent>()
            val collecting = backgroundScope.launch {
                pool.subscribe(buildRelayFilter(kinds = listOf(1))).collect { received += it }
            }
            runCurrent()
            testScheduler.advanceTimeBy(10_001)
            runCurrent()
            incoming.emit(NostrIncomingMessage.EventMessage("recover-0", buildNostrEvent("recovered")))
            runCurrent()
            received.map { it.id } shouldBe listOf("recovered")
            collecting.cancel()
        }

    @Test
    fun subscribe_dropsEventsTheFilterDidNotAskFor() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-live" }
            val incoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val socket = buildQuerySocket("wss://hostile.example", incoming)
            relayPool.socketClients = listOf(socket)
            val received = mutableListOf<String>()

            val job = launch {
                relayPool.subscribe(buildRelayFilter(kinds = listOf(1_059), pubkeyTags = listOf("alice")))
                    .collect { received += it.id }
            }
            runCurrent()
            val forMallory = buildNostrEvent("for-mallory", kind = 1_059).copy(tags = listOf(pTag("mallory")))
            val forAlice = buildNostrEvent("for-alice", kind = 1_059).copy(tags = listOf(pTag("alice")))
            listOf(forMallory, forAlice).forEach {
                incoming.emit(NostrIncomingMessage.EventMessage(subscriptionId = "sub-live-0", nostrEvent = it))
            }
            runCurrent()
            job.cancel()

            received shouldBe listOf("for-alice")
        }

    private fun pTag(pubKey: String) =
        buildJsonArray {
            add(JsonPrimitive("p"))
            add(JsonPrimitive(pubKey))
        }

    private fun buildQuerySocket(url: String, incoming: MutableSharedFlow<NostrIncomingMessage>): NostrSocketClient {
        return mockk(relaxed = true) {
            every { socketUrl } returns url
            every { incomingMessages } returns incoming
            every { connectionGeneration } returns MutableStateFlow(0L)
        }
    }

    @Test
    fun query_deduplicatesEventsByIdAndSendsClose() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-1" }
            val event = buildNostrEvent("same-id", kind = 3)
            val incomingA = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val incomingB = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val clientA = buildQuerySocket("wss://a", incomingA)
            val clientB = buildQuerySocket("wss://b", incomingB)
            relayPool.socketClients = listOf(clientA, clientB)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(3))) }
            runCurrent()
            incomingA.emit(NostrIncomingMessage.EventMessage(subscriptionId = "sub-1", nostrEvent = event))
            incomingB.emit(NostrIncomingMessage.EventMessage(subscriptionId = "sub-1", nostrEvent = event))
            incomingA.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-1"))
            incomingB.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-1"))
            runCurrent()

            val result = deferred.await()
            result.events.map { it.id } shouldBe listOf("same-id")
            result.duplicateCount shouldBe 1
            result.eoseRelays shouldBe setOf("wss://a", "wss://b")
            relayPool.activeSubscriptionCount() shouldBe 0
            // The pool-wide CLOSE safety net runs on the pool scope, after the query returns.
            runCurrent()
            coVerify { clientA.sendCLOSE("sub-1") }
            coVerify { clientB.sendCLOSE("sub-1") }
        }

    /**
     * Regression: a finished query used to send its safety-net CLOSE to every relay *inside* its
     * query slot, and a CLOSE to a dead relay first tried to reconnect to it. With only
     * [RelayPool.MAX_CONCURRENT_QUERIES] slots for the whole app, one unreachable relay was enough
     * to stall every feed, notification and DM query behind it.
     */
    @Test
    fun query_aRelayWhoseCloseNeverReturns_doesNotHoldTheQuerySlot() =
        runTest {
            val relayPool = buildRelayPool()
            var nextId = 0
            relayPool.subscriptionIdFactory = { "sub-${nextId++}" }
            val incomingAlive = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 64)
            val alive = buildQuerySocket("wss://alive", incomingAlive)
            val dead = buildQuerySocket("wss://dead", MutableSharedFlow())
            coEvery { dead.ensureSocketConnectionOrThrow() } throws NetworkException("down")
            coEvery { dead.sendCLOSE(any()) } coAnswers { awaitCancellation() }
            relayPool.socketClients = listOf(alive, dead)

            repeat(RelayPool.MAX_CONCURRENT_QUERIES + 2) { index ->
                val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1))) }
                runCurrent()
                incomingAlive.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-$index"))
                runCurrent()
                testScheduler.advanceTimeBy(RelayPool.FIRST_EOSE_GRACE_MS)
                runCurrent()

                deferred.isCompleted shouldBe true
                deferred.await().failedRelays.keys shouldBe setOf("wss://dead")
            }
        }

    @Test
    fun query_oneRelayFailureDoesNotDropEventsFromOthers() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-fail" }
            val event = buildNostrEvent("kept", kind = 3)
            val incomingA = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val incomingB = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val clientA = buildQuerySocket("wss://a", incomingA)
            val clientB = buildQuerySocket("wss://b", incomingB)
            coEvery { clientB.sendREQ(any(), any()) } throws RuntimeException("boom")
            relayPool.socketClients = listOf(clientA, clientB)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(3))) }
            runCurrent()
            incomingA.emit(NostrIncomingMessage.EventMessage(subscriptionId = "sub-fail", nostrEvent = event))
            incomingA.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-fail"))
            runCurrent()

            val result = deferred.await()
            result.events.map { it.id } shouldBe listOf("kept")
            result.failedRelays.keys shouldBe setOf("wss://b")
            // The pool-wide CLOSE safety net runs on the pool scope, after the query returns.
            runCurrent()
            coVerify { clientA.sendCLOSE("sub-fail") }
            coVerify { clientB.sendCLOSE("sub-fail") }
        }

    @Test
    fun query_returnsAfterFirstEoseWithoutWaitingForSlowRelay() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-timeout" }
            val event = buildNostrEvent("alive")
            val incomingAlive = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val incomingDead = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val alive = buildQuerySocket("wss://alive", incomingAlive)
            val dead = buildQuerySocket("wss://dead", incomingDead)
            relayPool.socketClients = listOf(alive, dead)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1))) }
            runCurrent()
            incomingAlive.emit(NostrIncomingMessage.EventMessage(subscriptionId = "sub-timeout", nostrEvent = event))
            incomingAlive.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-timeout"))
            runCurrent()
            testScheduler.advanceTimeBy(RelayPool.FIRST_EOSE_GRACE_MS)
            runCurrent()

            val result = deferred.await()
            result.events.map { it.id } shouldBe listOf("alive")
            result.eoseRelays shouldBe setOf("wss://alive")
            // The pool-wide CLOSE safety net runs on the pool scope, after the query returns.
            runCurrent()
            coVerify { alive.sendCLOSE("sub-timeout") }
            coVerify { dead.sendCLOSE("sub-timeout") }
        }

    @Test
    fun query_returnsWithoutTheEoseGraceOnceTheRequestedCountIsReached() =
        runTest {
            // A page holding everything the caller asked for is a complete answer. Before this,
            // every query paid the EOSE grace and, on an empty first EOSE, waited for the
            // slowest relay — even when the first relay had already delivered a full page.
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-full" }
            val incomingFast = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val incomingSlow = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val fast = buildQuerySocket("wss://fast", incomingFast)
            val slow = buildQuerySocket("wss://slow", incomingSlow)
            relayPool.socketClients = listOf(fast, slow)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1), limit = 2)) }
            runCurrent()
            incomingFast.emit(
                NostrIncomingMessage.EventMessage(subscriptionId = "sub-full", nostrEvent = buildNostrEvent("a")),
            )
            incomingFast.emit(
                NostrIncomingMessage.EventMessage(subscriptionId = "sub-full", nostrEvent = buildNostrEvent("b")),
            )
            runCurrent()

            // No EOSE from anyone and the slow relay never replies. The query must still come
            // back immediately: virtual time proves it did not sit on the grace or the timeout.
            val startedAt = testScheduler.currentTime
            val result = deferred.await()
            val elapsed = testScheduler.currentTime - startedAt

            result.events.map { it.id } shouldBe listOf("a", "b")
            (elapsed < RelayPool.FIRST_EOSE_GRACE_MS) shouldBe true
        }

    @Test
    fun query_stillWaitsForOtherRelaysWhenThePageIsNotFull() =
        runTest {
            // The early exit must not fire on a partial page, or one fast relay with a single
            // event would hide everything the rest of the network has.
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-partial" }
            val incomingFast = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val incomingLate = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val fast = buildQuerySocket("wss://fast", incomingFast)
            val late = buildQuerySocket("wss://late", incomingLate)
            relayPool.socketClients = listOf(fast, late)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1), limit = 10)) }
            runCurrent()
            incomingFast.emit(
                NostrIncomingMessage.EventMessage(subscriptionId = "sub-partial", nostrEvent = buildNostrEvent("a")),
            )
            incomingFast.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-partial"))
            runCurrent()

            // The second relay answers during the grace window and must still be collected.
            incomingLate.emit(
                NostrIncomingMessage.EventMessage(subscriptionId = "sub-partial", nostrEvent = buildNostrEvent("b")),
            )
            incomingLate.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-partial"))
            runCurrent()
            testScheduler.advanceTimeBy(RelayPool.FIRST_EOSE_GRACE_MS)
            runCurrent()

            val result = deferred.await()
            result.events.map { it.id }.sorted() shouldBe listOf("a", "b")
        }

    @Test
    fun query_waitsForAQuorumRatherThanTheFirstEose() =
        runTest {
            // The first EOSE used to settle the query, so with a larger pool whatever the slower
            // relays still had was systematically discarded — the loss grew with relay count.
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-quorum" }
            val incoming = (1..5).map { MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16) }
            val sockets = incoming.mapIndexed { index, flow -> buildQuerySocket("wss://relay$index", flow) }
            relayPool.socketClients = sockets

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1), limit = 50)) }
            runCurrent()

            // One fast relay answers and finishes.
            incoming[0].emit(
                NostrIncomingMessage.EventMessage(
                    subscriptionId = "sub-quorum",
                    nostrEvent = buildNostrEvent("fast"),
                ),
            )
            incoming[0].emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-quorum"))
            runCurrent()

            // Past the grace window, so completing on the first EOSE would already have settled
            // the query and thrown these away.
            testScheduler.advanceTimeBy(RelayPool.FIRST_EOSE_GRACE_MS * 2)
            runCurrent()

            // Two more answer late; with a five relay pool the quorum is three.
            incoming[1].emit(
                NostrIncomingMessage.EventMessage(
                    subscriptionId = "sub-quorum",
                    nostrEvent = buildNostrEvent("second"),
                ),
            )
            incoming[1].emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-quorum"))
            incoming[2].emit(
                NostrIncomingMessage.EventMessage(
                    subscriptionId = "sub-quorum",
                    nostrEvent = buildNostrEvent("third"),
                ),
            )
            incoming[2].emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-quorum"))
            runCurrent()
            testScheduler.advanceTimeBy(RelayPool.FIRST_EOSE_GRACE_MS)
            runCurrent()

            val result = deferred.await()
            result.events.map { it.id }.sorted() shouldBe listOf("fast", "second", "third")
        }

    @Test
    fun query_settleSignalReturnsWhatWasCollectedInsteadOfWaitingForTheQuorum() =
        runTest {
            // A supplementary pool used to be cancelled from outside when the caller stopped
            // waiting for it, and everything it had already collected was thrown away with it.
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-settle" }
            val incoming = (1..5).map { MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16) }
            relayPool.socketClients = incoming.mapIndexed { index, flow -> buildQuerySocket("wss://relay$index", flow) }
            val settle = CompletableDeferred<Unit>()

            val deferred = async {
                relayPool.query(buildRelayFilter(kinds = listOf(1), limit = 50), settleSignal = settle)
            }
            runCurrent()

            // One relay answers; the quorum of three is nowhere near.
            incoming[0].emit(
                NostrIncomingMessage.EventMessage(subscriptionId = "sub-settle", nostrEvent = buildNostrEvent("early")),
            )
            incoming[0].emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-settle"))
            runCurrent()
            deferred.isCompleted shouldBe false

            settle.complete(Unit)
            runCurrent()

            deferred.isCompleted shouldBe true
            deferred.await().events.map { it.id } shouldBe listOf("early")
        }

    @Test
    fun query_neverRunsPastItsOwnDeadline() =
        runTest {
            // The first-EOSE, quorum and empty-result waits each used to get a fresh timeout of
            // their own, so a late first EOSE could make one query run for twice its nominal
            // timeout or more.
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-deadline" }
            val incoming = (1..5).map { MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16) }
            relayPool.socketClients = incoming.mapIndexed { index, flow -> buildQuerySocket("wss://relay$index", flow) }
            val timeoutMs = 2_000L

            val deferred = async {
                relayPool.query(buildRelayFilter(kinds = listOf(1), limit = 50), timeoutMs = timeoutMs)
            }
            runCurrent()

            // First EOSE arrives just before the deadline; the quorum never comes.
            testScheduler.advanceTimeBy(timeoutMs - 100)
            incoming[0].emit(
                NostrIncomingMessage.EventMessage(
                    subscriptionId = "sub-deadline",
                    nostrEvent = buildNostrEvent("late"),
                ),
            )
            incoming[0].emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-deadline"))
            runCurrent()

            testScheduler.advanceTimeBy(200)
            runCurrent()

            deferred.isCompleted shouldBe true
            deferred.await().events.map { it.id } shouldBe listOf("late")
        }

    @Test
    fun query_emptyTagQueryDoesNotWaitForTheSlowestRelayOnceAQuorumAnswered() =
        runTest {
            // "This note has no reposts" is a normal answer. Waiting for every relay on an empty
            // tag query held a query slot for a timing-out relay's full timeout.
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-empty-tag" }
            val incoming = (1..5).map { MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16) }
            relayPool.socketClients = incoming.mapIndexed { index, flow -> buildQuerySocket("wss://relay$index", flow) }

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(6), limit = 50)) }
            runCurrent()

            // A quorum of three answers with nothing; the other two never answer.
            (0..2).forEach { incoming[it].emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-empty-tag")) }
            runCurrent()
            testScheduler.advanceTimeBy(RelayPool.FIRST_EOSE_GRACE_MS + 50)
            runCurrent()

            deferred.isCompleted shouldBe true
            deferred.await().events shouldBe emptyList()
        }

    @Test
    fun query_countsFailedRelaysTowardsTheQuorum() =
        runTest {
            // Otherwise a single dead relay would make every query wait out the whole timeout.
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-dead" }
            val alive = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val aliveSocket = buildQuerySocket("wss://alive", alive)
            val deadSocket = mockk<NostrSocketClient>(relaxed = true) {
                every { socketUrl } returns "wss://dead"
                every { incomingMessages } returns MutableSharedFlow()
                every { connectionGeneration } returns MutableStateFlow(0L)
                coEvery { ensureSocketConnectionOrThrow() } throws IllegalStateException("down")
            }
            relayPool.socketClients = listOf(aliveSocket, deadSocket)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1), limit = 50)) }
            runCurrent()
            alive.emit(
                NostrIncomingMessage.EventMessage(
                    subscriptionId = "sub-dead",
                    nostrEvent = buildNostrEvent("ok"),
                ),
            )
            alive.emit(NostrIncomingMessage.EoseMessage(subscriptionId = "sub-dead"))
            runCurrent()
            testScheduler.advanceTimeBy(RelayPool.FIRST_EOSE_GRACE_MS)
            runCurrent()

            val result = deferred.await()
            result.events.map { it.id } shouldBe listOf("ok")
            result.failedRelays.keys shouldBe setOf("wss://dead")
        }

    @Test
    fun query_timesOutWhenNoRelayReplies() =
        runTest {
            val relayPool = buildRelayPool()
            relayPool.subscriptionIdFactory = { "sub-empty" }
            val incoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val dead = buildQuerySocket("wss://dead", incoming)
            relayPool.socketClients = listOf(dead)

            val deferred = async { relayPool.query(buildRelayFilter(kinds = listOf(1))) }
            runCurrent()
            testScheduler.advanceTimeBy(RelayPool.SUBSCRIBE_TIMEOUT.toLong())
            runCurrent()

            val result = deferred.await()
            result.events shouldBe emptyList()
            result.failedRelays["wss://dead"] shouldBe "timeout"
        }

    @Test
    fun isValidRelayUrl_acceptsWssHostsAndRejectsCleartextAndJunk() {
        "wss://relay.damus.io".isValidRelayUrl() shouldBe true
        "wss://relay.damus.io/".isValidRelayUrl() shouldBe true
        "ws://relay.damus.io".isValidRelayUrl() shouldBe false
        "https://relay.damus.io".isValidRelayUrl() shouldBe false
        "wss://localhost".isValidRelayUrl() shouldBe false
        "not-a-url".isValidRelayUrl() shouldBe false
    }

    @Test
    fun isValidRelayUrl_acceptsCleartextOnlyForOnionServices() {
        "ws://abcdefghijklmnop.onion".isValidRelayUrl() shouldBe true
        "ws://abcdefghijklmnop.onion:8080/".isValidRelayUrl() shouldBe true
        "WS://ABCDEFGHIJKLMNOP.ONION".isValidRelayUrl() shouldBe true
        "wss://abcdefghijklmnop.onion".isValidRelayUrl() shouldBe true
        // A clearnet host that merely contains the word is not an onion service.
        "ws://abcdefghijklmnop.onion.example.com".isValidRelayUrl() shouldBe false
        "ws://onion".isValidRelayUrl() shouldBe false
        "ws://relay.damus.io".isValidRelayUrl() shouldBe false
    }

    @Test
    fun isValidRelayUrl_acceptsCleartextForLoopbackAndMdnsNamesOnly() {
        "ws://localhost".isValidRelayUrl() shouldBe true
        "ws://localhost:4848".isValidRelayUrl() shouldBe true
        "ws://127.0.0.1:4848".isValidRelayUrl() shouldBe true
        "ws://[::1]:4848".isValidRelayUrl() shouldBe true
        "ws://my-relay.local".isValidRelayUrl() shouldBe true
        "WS://MY-RELAY.LOCAL:4848/".isValidRelayUrl() shouldBe true
        // A bare private IP has no name network_security_config.xml can allow cleartext for, so it
        // would validate here and then never actually connect; rejecting it here is the honest answer.
        "ws://192.168.1.50:4848".isValidRelayUrl() shouldBe false
        "ws://10.0.0.5".isValidRelayUrl() shouldBe false
        // A clearnet host that merely ends in something similar is not a local name.
        "ws://notlocal.example.com".isValidRelayUrl() shouldBe false
        "ws://local".isValidRelayUrl() shouldBe false
    }

    @Test
    fun changeRelays_capsPoolAndDropsInvalidUrls() =
        runTest {
            val factory = mockk<NostrSocketClientFactory>(relaxed = true)
            every {
                factory.create(
                    wssUrl = any(),
                    onSocketConnectionOpened = any(),
                    onSocketConnectionClosed = any(),
                )
            } answers {
                val url = firstArg<String>()
                mockk<NostrSocketClient>(relaxed = true) {
                    every { socketUrl } returns url
                }
            }
            val relayPool = buildRelayPool(nostrSocketClientFactory = factory)
            val relays = (1..RelayPool.MAX_RELAYS + 10).map { index ->
                Relay(url = "wss://relay$index.example.com", read = true, write = true)
            } + listOf(
                Relay(url = "ws://cleartext.example.com", read = true, write = true),
                Relay(url = "https://not-a-relay.example", read = true, write = true),
            )

            relayPool.changeRelays(relays)

            relayPool.relays.size shouldBe RelayPool.MAX_RELAYS
            relayPool.socketClients.size shouldBe RelayPool.MAX_RELAYS
            relayPool.relays.all { it.url.isValidRelayUrl() } shouldBe true
        }

    @Test
    fun changeRelays_storesCanonicalRelayUrls() =
        runTest {
            val factory = mockk<NostrSocketClientFactory>(relaxed = true)
            every {
                factory.create(
                    wssUrl = any(),
                    onSocketConnectionOpened = any(),
                    onSocketConnectionClosed = any(),
                )
            } answers {
                val url = firstArg<String>()
                mockk<NostrSocketClient>(relaxed = true) {
                    every { socketUrl } returns url
                }
            }
            val relayPool = buildRelayPool(nostrSocketClientFactory = factory)

            relayPool.changeRelays(
                listOf(Relay(url = "  wss://relay.example/  ", read = true, write = true)),
            )

            relayPool.relays.single().url shouldBe "wss://relay.example"
            relayPool.socketClients.single().socketUrl shouldBe "wss://relay.example"
        }

    /**
     * A relay's AUTH challenge is a message on the connection, not tied to any one subscription,
     * so this drives it the same way `changeRelays` wires a client up in production: through the
     * factory, not by poking `socketClients` directly.
     */
    private fun mockAuthChallengingClient(
        scope: CoroutineScope,
        url: String,
        challenge: String,
    ): NostrSocketClientFactory {
        val factory = mockk<NostrSocketClientFactory>(relaxed = true)
        every {
            factory.create(wssUrl = any(), onSocketConnectionOpened = any(), onSocketConnectionClosed = any())
        } answers {
            mockk<NostrSocketClient>(relaxed = true) {
                every { socketUrl } returns url
                // replay = 1 so the single test event is not lost to a race between this eager
                // upstream and RelayPool's own collector starting to subscribe.
                every { incomingMessages } returns flowOf(
                    NostrIncomingMessage.AuthMessage(challenge = challenge),
                ).shareIn(scope = scope, started = SharingStarted.Eagerly, replay = 1)
                every { connectionGeneration } returns MutableStateFlow(0L)
            }
        }
        return factory
    }

    private fun buildSignedAuthEvent(challenge: String, relayUrl: String) =
        NostrEvent(
            id = "auth-event",
            pubKey = "user-pubkey",
            kind = 22_242,
            content = "",
            createdAt = 1_700_000_000L,
            sig = "sig",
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
        )

    @Test
    fun changeRelays_answersAnAuthChallengeWhenAPoolHasASigner() =
        runTest {
            val url = "wss://auth-required.example.com"
            val challenge = "the-challenge"
            var signedFor: Pair<String, String>? = null
            val factory = mockAuthChallengingClient(scope = backgroundScope, url = url, challenge = challenge)
            val relayPool = buildRelayPool(
                nostrSocketClientFactory = factory,
                signAuthEvent = { seenChallenge, seenUrl ->
                    signedFor = seenChallenge to seenUrl
                    buildSignedAuthEvent(challenge = seenChallenge, relayUrl = seenUrl)
                },
            )

            relayPool.changeRelays(listOf(Relay(url = url, read = true, write = true)))
            runCurrent()

            signedFor shouldBe (challenge to url)
            coVerify {
                relayPool.socketClients.single().sendAUTH(
                    buildSignedAuthEvent(challenge = challenge, relayUrl = url).toNostrJsonObject(),
                )
            }
        }

    @Test
    fun changeRelays_neverAnswersAChallengeWhenThePoolHasNoSigner() =
        runTest {
            // The fallback and NWC pools are built with no signer at all — proving identity to
            // relays the user did not choose, or under a wallet connection's identity, is not this
            // feature's job. A pool with no signer must not even try.
            val url = "wss://auth-required.example.com"
            val factory = mockAuthChallengingClient(scope = backgroundScope, url = url, challenge = "the-challenge")
            val relayPool = buildRelayPool(nostrSocketClientFactory = factory)

            relayPool.changeRelays(listOf(Relay(url = url, read = true, write = true)))
            runCurrent()

            coVerify(exactly = 0) { relayPool.socketClients.single().sendAUTH(any()) }
        }

    @Test
    fun changeRelays_doesNotAnswerWhenTheSignerDeclines() =
        runTest {
            // A read-only account, or an external signer that never grants the permission, cannot
            // produce a signature. That must fail quietly — the same as a relay that never
            // authenticates today — not throw and not send a malformed AUTH.
            val url = "wss://auth-required.example.com"
            val factory = mockAuthChallengingClient(scope = backgroundScope, url = url, challenge = "the-challenge")
            val relayPool = buildRelayPool(
                nostrSocketClientFactory = factory,
                signAuthEvent = { _, _ -> null },
            )

            relayPool.changeRelays(listOf(Relay(url = url, read = true, write = true)))
            runCurrent()

            coVerify(exactly = 0) { relayPool.socketClients.single().sendAUTH(any()) }
        }

    @Test
    fun query_emptyPoolReturnsEmptyResult() =
        runTest {
            val relayPool = buildRelayPool()
            val result = relayPool.query(buildRelayFilter(kinds = listOf(0)))
            result.events shouldBe emptyList()
            result.eoseRelays shouldBe emptySet()
        }
}
