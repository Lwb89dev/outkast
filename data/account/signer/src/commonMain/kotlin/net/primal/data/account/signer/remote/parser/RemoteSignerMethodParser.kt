package net.primal.data.account.signer.remote.parser

import io.github.aakira.napier.Napier
import net.primal.core.nips.encryption.service.NostrEncryptionService
import net.primal.core.utils.Result
import net.primal.core.utils.fold
import net.primal.core.utils.runCatching
import net.primal.core.utils.serialization.decodeFromJsonStringOrNull
import net.primal.data.account.signer.remote.model.NostrUnsignedEventNoPubkey
import net.primal.data.account.signer.remote.model.RemoteSignerMethod
import net.primal.data.account.signer.remote.model.RemoteSignerMethodDecryptException
import net.primal.data.account.signer.remote.model.RemoteSignerMethodParseException
import net.primal.data.account.signer.remote.model.RemoteSignerMethodRequest
import net.primal.data.account.signer.remote.model.RemoteSignerMethodType
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.cryptography.NostrKeyPair

class RemoteSignerMethodParser(
    private val nostrEncryptionService: NostrEncryptionService,
) {

    fun parseNostrEvent(event: NostrEvent, signerKeyPair: NostrKeyPair): Result<RemoteSignerMethod> {
        val decryptedContent = event.decryptContent(signerKeyPair = signerKeyPair).getOrNull()
            ?: return Result.failure(RemoteSignerMethodDecryptException(nostrEvent = event))

        // A failure is returned, never thrown: anyone can send a message to the signer, and one that
        // cannot be read must not stop it listening to the rest.
        return event.parseDecryptedContent(decryptedContent = decryptedContent).fold(
            onSuccess = { Result.success(it) },
            onFailure = {
                Napier.w(throwable = it) { "Method content parsing failed." }
                Result.failure(
                    RemoteSignerMethodParseException(
                        nostrEvent = event,
                        requestId = decryptedContent.decodeFromJsonStringOrNull<RemoteSignerMethodRequest>()?.id,
                        cause = it,
                    ),
                )
            },
        )
    }

    private fun NostrEvent.decryptContent(signerKeyPair: NostrKeyPair): Result<String> =
        nostrEncryptionService.nip44Decrypt(
            ciphertext = this.content,
            privateKey = signerKeyPair.privateKey,
            pubKey = this.pubKey,
        )

    @Suppress("LongMethod")
    private fun NostrEvent.parseDecryptedContent(decryptedContent: String): Result<RemoteSignerMethod> {
        // The content is private: errors say what went wrong without quoting it.
        val request = decryptedContent.decodeFromJsonStringOrNull<RemoteSignerMethodRequest>()
            ?: return Result.failure(IllegalArgumentException("Failed to parse given content."))

        return runCatching {
            when (request.method) {
                RemoteSignerMethodType.Connect ->
                    RemoteSignerMethod.Connect(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                        remoteSignerPubkey = request.params[0],
                        secret = request.params.getOrNull(1),
                        requestedPermissions = request.params.getOrNull(2)?.split(",") ?: emptyList(),
                    )

                RemoteSignerMethodType.Ping ->
                    RemoteSignerMethod.Ping(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                    )

                RemoteSignerMethodType.SignEvent ->
                    RemoteSignerMethod.SignEvent(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                        unsignedEvent = request.params[0].decodeFromJsonStringOrNull<NostrUnsignedEventNoPubkey>()
                            ?: throw IllegalArgumentException(
                                "Couldn't parse `NostrUnsignedEvent` from received SignEvent request.",
                            ),
                    )

                RemoteSignerMethodType.GetPublicKey ->
                    RemoteSignerMethod.GetPublicKey(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                    )

                RemoteSignerMethodType.Nip04Encrypt ->
                    RemoteSignerMethod.Nip04Encrypt(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                        thirdPartyPubKey = request.params[0],
                        plaintext = request.params[1],
                    )

                RemoteSignerMethodType.Nip04Decrypt ->
                    RemoteSignerMethod.Nip04Decrypt(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                        thirdPartyPubKey = request.params[0],
                        ciphertext = request.params[1],
                    )

                RemoteSignerMethodType.Nip44Encrypt ->
                    RemoteSignerMethod.Nip44Encrypt(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                        thirdPartyPubKey = request.params[0],
                        plaintext = request.params[1],
                    )

                RemoteSignerMethodType.Nip44Decrypt ->
                    RemoteSignerMethod.Nip44Decrypt(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                        thirdPartyPubKey = request.params[0],
                        ciphertext = request.params[1],
                    )

                RemoteSignerMethodType.SwitchRelays ->
                    RemoteSignerMethod.SwitchRelays(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                    )

                RemoteSignerMethodType.Logout ->
                    RemoteSignerMethod.Logout(
                        id = request.id,
                        clientPubKey = this.pubKey,
                        requestedAt = this.createdAt,
                    )
            }
        }
    }
}
