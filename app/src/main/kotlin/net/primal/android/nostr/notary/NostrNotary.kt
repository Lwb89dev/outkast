package net.primal.android.nostr.notary

import android.content.ContentResolver
import fr.acinq.secp256k1.Hex
import io.github.aakira.napier.Napier
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import net.primal.android.core.serialization.json.NostrNotaryJson
import net.primal.android.networking.UserAgentProvider
import net.primal.android.signer.SIGNABLE_EVENT_KIND_VALUES
import net.primal.android.signer.client.AmberSignResult
import net.primal.android.signer.client.decryptNip44WithAmber
import net.primal.android.signer.client.encryptNip44WithAmber
import net.primal.android.signer.client.signEventWithAmber
import net.primal.android.user.credentials.CredentialsStore
import net.primal.android.user.domain.Relay
import net.primal.android.user.domain.toZapTag
import net.primal.core.nips.encryption.service.NostrEncryptionService
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.getOrDefault
import net.primal.core.utils.getOrElse
import net.primal.core.utils.map
import net.primal.core.utils.runCatching
import net.primal.core.utils.serialization.decodeFromJsonStringOrNull
import net.primal.data.account.signer.remote.BunkerChannel
import net.primal.data.account.signer.remote.connectToBunker
import net.primal.data.account.signer.remote.model.RemoteSignerMethodType
import net.primal.data.account.signer.remote.model.withoutPubKey
import net.primal.data.account.signer.remote.requestAndAwait
import net.primal.domain.global.ContentAppSettings
import net.primal.domain.messages.PrivateReplyRegistry
import net.primal.domain.nostr.ContentMetadata
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.asClientTag
import net.primal.domain.nostr.asHashtagTag
import net.primal.domain.nostr.asPubkeyTag
import net.primal.domain.nostr.cryptography.NostrEventSignatureHandler
import net.primal.domain.nostr.cryptography.NostrKeyPair
import net.primal.domain.nostr.cryptography.SignResult
import net.primal.domain.nostr.cryptography.SignatureException
import net.primal.domain.nostr.cryptography.SigningKeyNotFoundException
import net.primal.domain.nostr.cryptography.SigningRejectedException
import net.primal.domain.nostr.cryptography.asSignatureOf
import net.primal.domain.nostr.cryptography.signOrThrow
import net.primal.domain.nostr.cryptography.utils.CryptoUtils
import net.primal.domain.nostr.cryptography.utils.hexToNpubHrp
import net.primal.domain.nostr.cryptography.utils.toHex
import net.primal.domain.nostr.cryptography.utils.toNpub
import net.primal.domain.nostr.zaps.ZapTarget
import net.primal.domain.nostr.zaps.toTags

private val REFERENCE_TAGS = setOf("e", "E", "q")

/** Lists such as bookmarks are left out: one that already holds such an id must stay editable. */
private val PUBLIC_INTERACTION_KINDS = setOf(
    NostrEventKind.ShortTextNote,
    NostrEventKind.ShortTextNoteRepost,
    NostrEventKind.GenericRepost,
    NostrEventKind.Reaction,
    NostrEventKind.Comment,
    NostrEventKind.PollResponse,
    NostrEventKind.ZapRequest,
    NostrEventKind.Highlight,
    NostrEventKind.Reporting,
).map { it.value }.toSet()

@Singleton
class NostrNotary @Inject constructor(
    private val dispatchers: DispatcherProvider,
    private val contentResolver: ContentResolver,
    private val credentialsStore: CredentialsStore,
    private val nostrEncryptionService: NostrEncryptionService,
    private val privateReplies: PrivateReplyRegistry,
) : NostrEventSignatureHandler {

    private val scope = CoroutineScope(dispatchers.main())
    private val _effects = Channel<NotarySideEffect>()
    val effects = _effects.receiveAsFlow()
    private fun setEffect(effect: NotarySideEffect) = scope.launch { _effects.send(effect) }

    private val signMutex = Mutex()

    private val _responses = Channel<SignResult>()
    private fun setResponse(response: SignResult) = scope.launch { _responses.send(response) }

    override suspend fun signNostrEvent(unsignedNostrEvent: NostrUnsignedEvent): SignResult {
        if (unsignedNostrEvent.kind in BLOCKED_PRIMAL_AUTH_KINDS) {
            Napier.d { "Skipping leftover LibreNostr cache/wallet kind ${unsignedNostrEvent.kind}" }
            return SignResult.Rejected(SigningRejectedException())
        }

        if (unsignedNostrEvent.namesAPrivateReplyInPublic()) {
            Napier.w { "Refused to sign a public kind ${unsignedNostrEvent.kind} event naming a private reply." }
            return SignResult.Rejected(SigningRejectedException("A private reply cannot be referred to in public."))
        }

        val isPromptBasedSigner = isExternalSigner(unsignedNostrEvent.pubKey) ||
            isRemoteSigner(unsignedNostrEvent.pubKey)
        if (isPromptBasedSigner && unsignedNostrEvent.kind !in SIGNABLE_EVENT_KIND_VALUES) {
            Napier.d { "Skipping external-signer prompt for leftover kind ${unsignedNostrEvent.kind}" }
            return SignResult.Rejected(SigningRejectedException())
        }

        val result = try {
            signNostrEvent(userId = unsignedNostrEvent.pubKey, event = unsignedNostrEvent)
        } catch (error: SignatureException) {
            return SignResult.Rejected(error)
        }

        return when {
            result == null -> askTheExternalSigner(unsignedNostrEvent)
            isPromptBasedSigner -> checkSignerAnswer(request = unsignedNostrEvent, answer = result)
            else -> SignResult.Signed(result)
        }
    }

    /**
     * A private reply exists only inside gift wraps. A public reply, quote, repost, reaction or zap
     * naming it would answer in the open, or announce that the exchange happened. This is checked
     * here, where every such event has to pass, and not only on the screens that offer the actions.
     */
    private suspend fun NostrUnsignedEvent.namesAPrivateReplyInPublic(): Boolean {
        if (kind !in PUBLIC_INTERACTION_KINDS) return false
        val referenced = tags.mapNotNull { tag ->
            val name = (tag.getOrNull(0) as? JsonPrimitive)?.content
            if (name in REFERENCE_TAGS) (tag.getOrNull(1) as? JsonPrimitive)?.content else null
        }
        return referenced.isNotEmpty() && privateReplies.containsAny(referenced)
    }

    private suspend fun askTheExternalSigner(request: NostrUnsignedEvent): SignResult =
        signMutex.withLock {
            // An answer nobody was waiting for any more — the screen that asked was left, or the
            // request was cancelled — must not become the answer to this one.
            while (_responses.tryReceive().isSuccess) {
                Napier.d { "Discarding a late answer from the external signer." }
            }
            setEffect(NotarySideEffect.RequestSignature(request))
            when (val response = _responses.receive()) {
                is SignResult.Signed -> checkSignerAnswer(request = request, answer = response.event)
                is SignResult.Rejected -> response
            }
        }

    /** What another program or a bunker sent back is only used if it is the event that was asked for. */
    private fun checkSignerAnswer(request: NostrUnsignedEvent, answer: NostrEvent): SignResult {
        val signed = answer.asSignatureOf(request)
        return if (signed != null) {
            SignResult.Signed(signed)
        } else {
            Napier.w { "Rejected a signer answer that does not match the kind ${request.kind} event requested." }
            SignResult.Rejected(SigningRejectedException("The signer did not sign the requested event."))
        }
    }

    override fun verifySignature(nostrEvent: NostrEvent): Boolean {
        throw NotImplementedError()
    }

    fun onSuccess(nostrEvent: NostrEvent) {
        setResponse(SignResult.Signed(nostrEvent))
    }

    fun onFailure() {
        setResponse(SignResult.Rejected(SigningRejectedException()))
    }

    private fun findNsecOrThrow(pubkey: String): String =
        runCatching {
            val npub = Hex.decode(pubkey).toNpub()
            credentialsStore.findOrThrow(npub = npub).nsec
        }.getOrNull() ?: throw SigningKeyNotFoundException()

    private fun isExternalSigner(userId: String): Boolean =
        runCatching {
            credentialsStore.isExternalSignerCredential(npub = userId.hexToNpubHrp())
        }.getOrDefault(false)

    private fun isRemoteSigner(userId: String): Boolean =
        runCatching {
            credentialsStore.isRemoteSignerCredential(npub = userId.hexToNpubHrp())
        }.getOrDefault(false)

    private suspend fun signNostrEvent(userId: String, event: NostrUnsignedEvent): NostrEvent? =
        when {
            isExternalSigner(userId) -> when (val result = contentResolver.signEventWithAmber(event = event)) {
                AmberSignResult.Rejected -> throw SigningRejectedException()
                is AmberSignResult.Signed -> result.nostrEvent
                AmberSignResult.Undecided -> null
            }

            isRemoteSigner(userId) -> signViaRemoteSigner(userId = userId, event = event)

            else -> event.signOrThrow(nsec = findNsecOrThrow(userId))
        }

    private suspend fun signViaRemoteSigner(userId: String, event: NostrUnsignedEvent): NostrEvent {
        val response = requestViaRemoteSigner(
            userId = userId,
            method = RemoteSignerMethodType.SignEvent,
            params = listOf(NostrNotaryJson.encodeToString(event.withoutPubKey())),
        )
        return response.parseSignedEventOrThrow()
    }

    /** NIP-44 entry point shared by NIP-17 for local keys, Amber and NIP-46 bunkers. */
    suspend fun nip44Encrypt(userId: String, participantId: String, plaintext: String): String =
        when {
            isExternalSigner(userId) -> contentResolver.encryptNip44WithAmber(
                content = plaintext,
                participantId = participantId,
                userNpub = userId.hexToNpubHrp(),
            ) ?: throw SigningRejectedException("The external signer did not encrypt the NIP-44 payload.")

            isRemoteSigner(userId) -> requestViaRemoteSigner(
                userId = userId,
                method = RemoteSignerMethodType.Nip44Encrypt,
                params = listOf(participantId, plaintext),
            ) ?: throw SigningRejectedException("The remote signer returned no NIP-44 ciphertext.")

            else -> nostrEncryptionService.nip44Encrypt(
                privateKey = findNsecOrThrow(userId),
                pubKey = participantId,
                plaintext = plaintext,
            ).getOrThrow()
        }

    /** NIP-44 entry point shared by NIP-17 for local keys, Amber and NIP-46 bunkers. */
    suspend fun nip44Decrypt(userId: String, participantId: String, ciphertext: String): String =
        when {
            isExternalSigner(userId) -> contentResolver.decryptNip44WithAmber(
                content = ciphertext,
                participantId = participantId,
                userNpub = userId.hexToNpubHrp(),
            ) ?: throw SigningRejectedException("The external signer did not decrypt the NIP-44 payload.")

            isRemoteSigner(userId) -> requestViaRemoteSigner(
                userId = userId,
                method = RemoteSignerMethodType.Nip44Decrypt,
                params = listOf(participantId, ciphertext),
            ) ?: throw SigningRejectedException("The remote signer returned no NIP-44 plaintext.")

            else -> nostrEncryptionService.nip44Decrypt(
                privateKey = findNsecOrThrow(userId),
                pubKey = participantId,
                ciphertext = ciphertext,
            ).getOrThrow()
        }

    private suspend fun requestViaRemoteSigner(
        userId: String,
        method: RemoteSignerMethodType,
        params: List<String>,
    ): String? {
        val credential = credentialsStore.findOrThrow(npub = userId.hexToNpubHrp())
        val bunkerPubkey = credential.remoteSignerPubkey
        val clientPrivateKey = credential.remoteSignerClientPrivateKey
        if (bunkerPubkey == null || clientPrivateKey.isNullOrEmpty() || credential.remoteSignerRelays.isEmpty()) {
            throw SigningKeyNotFoundException()
        }

        val clientKeyPair = NostrKeyPair(
            privateKey = clientPrivateKey,
            pubKey = CryptoUtils.publicKeyCreate(privateKey = Hex.decode(clientPrivateKey)).toHex(),
        )

        val channel = BunkerChannel(
            relays = credential.remoteSignerRelays,
            clientKeyPair = clientKeyPair,
            bunkerPubkey = bunkerPubkey,
        )
        val response = runCatching {
            connectToBunker(
                channel = channel,
                dispatchers = dispatchers,
                nostrEncryptionService = nostrEncryptionService,
            ) { client ->
                client.requestAndAwait(
                    method = method,
                    params = params,
                    timeout = REMOTE_SIGN_TIMEOUT,
                )
            }
        }.getOrElse { throw SigningRejectedException(message = null, cause = it) }

        return response
    }

    private fun String?.parseSignedEventOrThrow(): NostrEvent =
        this?.decodeFromJsonStringOrNull<NostrEvent>()
            ?: throw SigningRejectedException("The bunker did not return a signed event.")

    suspend fun signMetadataNostrEvent(
        userId: String,
        tags: List<JsonArray> = emptyList(),
        metadata: ContentMetadata,
    ): SignResult {
        return signNostrEvent(
            unsignedNostrEvent = NostrUnsignedEvent(
                pubKey = userId,
                kind = NostrEventKind.Metadata.value,
                tags = tags + listOf(UserAgentProvider.CLIENT_NAME.asClientTag()),
                content = NostrNotaryJson.encodeToString(metadata),
            ),
        )
    }

    suspend fun signAuthorizationNostrEvent(
        userId: String,
        description: String,
        tags: List<JsonArray> = emptyList(),
    ): SignResult {
        Napier.d { "LibreNostr cache AUTH disabled (userId=$userId, description=$description)" }
        return SignResult.Rejected(SigningRejectedException())
    }

    suspend fun signAppSettingsNostrEvent(userId: String, appSettings: ContentAppSettings): SignResult {
        Napier.d { "LibreNostr cache app-settings AUTH disabled (userId=$userId)" }
        return SignResult.Rejected(SigningRejectedException())
    }

    suspend fun signAppSpecificDataNostrEvent(userId: String, content: String): SignResult {
        Napier.d { "LibreNostr cache app-specific AUTH disabled (userId=$userId)" }
        return SignResult.Rejected(SigningRejectedException())
    }

    suspend fun signFollowListNostrEvent(
        userId: String,
        contacts: Set<String>,
        content: String,
        interests: List<String> = emptyList(),
    ): SignResult {
        // The hashtags a user follows live in the same kind 3 event as the people (`t` tags). Rebuilding
        // the list from the people alone, as this used to, deleted every followed hashtag the first time
        // the user followed or unfollowed anybody.
        val tags = contacts.map { it.asPubkeyTag() } +
            interests.map { it.asHashtagTag() } +
            listOf(UserAgentProvider.CLIENT_NAME.asClientTag())
        return signNostrEvent(
            unsignedNostrEvent = NostrUnsignedEvent(
                pubKey = userId,
                kind = NostrEventKind.FollowList.value,
                content = content,
                tags = tags,
            ),
        )
    }

    suspend fun signZapRequestNostrEvent(
        userId: String,
        comment: String,
        target: ZapTarget,
        relays: List<Relay>,
        optionalTags: List<JsonArray> = emptyList(),
    ): SignResult {
        return signNostrEvent(
            unsignedNostrEvent = NostrUnsignedEvent(
                pubKey = userId,
                kind = NostrEventKind.ZapRequest.value,
                content = comment,
                tags = target.toTags() + listOf(relays.toZapTag()) + optionalTags +
                    listOf(UserAgentProvider.CLIENT_NAME.asClientTag()),
            ),
        )
    }

    suspend fun signPrimalWalletOperationNostrEvent(userId: String, content: String): SignResult {
        return signNostrEvent(
            unsignedNostrEvent = NostrUnsignedEvent(
                pubKey = userId,
                content = content,
                kind = NostrEventKind.PrimalWalletOperation.value,
                tags = listOf(),
            ),
        )
    }

    suspend fun signRelayListMetadata(userId: String, relays: List<Relay>): SignResult {
        return signNostrEvent(
            unsignedNostrEvent = NostrUnsignedEvent(
                pubKey = userId,
                content = "",
                kind = NostrEventKind.RelayListMetadata.value,
                tags = relays.map {
                    buildJsonArray {
                        add("r")
                        add(it.url)
                        when {
                            it.read && it.write -> Unit
                            it.read -> add("read")
                            it.write -> add("write")
                        }
                    }
                } + listOf(UserAgentProvider.CLIENT_NAME.asClientTag()),
            ),
        )
    }

    sealed class NotarySideEffect {
        data class RequestSignature(val unsignedEvent: NostrUnsignedEvent) : NotarySideEffect()
    }

    private companion object {
        val BLOCKED_PRIMAL_AUTH_KINDS = setOf(
            NostrEventKind.ApplicationSpecificData.value,
            NostrEventKind.PrimalWalletOperation.value,
        )
        val REMOTE_SIGN_TIMEOUT = 20.seconds
    }
}
