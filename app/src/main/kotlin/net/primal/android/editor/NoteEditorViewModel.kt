package net.primal.android.editor

import android.net.Uri
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.aakira.napier.Napier
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import net.primal.android.articles.feed.ui.generateNaddr
import net.primal.android.articles.feed.ui.mapAsFeedArticleUi
import net.primal.android.articles.highlights.asHighlightUi
import net.primal.android.articles.highlights.generateNevent
import net.primal.android.core.errors.UiError
import net.primal.android.core.files.FileAnalyser
import net.primal.android.drawer.multiaccount.model.asUserAccountUi
import net.primal.android.editor.NoteEditorContract.PollChoice
import net.primal.android.editor.NoteEditorContract.PollEditorState
import net.primal.android.editor.NoteEditorContract.ReferencedUri
import net.primal.android.editor.NoteEditorContract.SideEffect
import net.primal.android.editor.NoteEditorContract.UiEvent
import net.primal.android.editor.NoteEditorContract.UiState
import net.primal.android.editor.domain.NoteAttachment
import net.primal.android.editor.domain.NoteEditorArgs
import net.primal.android.editor.domain.PollOption
import net.primal.android.editor.domain.PollPublishRequest
import net.primal.android.emoji.repository.CustomEmojiRepository
import net.primal.android.gifpicker.domain.GifItem
import net.primal.android.pow.ProofOfWorkCancelled
import net.primal.android.networking.relays.errors.NostrPublishException
import net.primal.android.notes.feed.model.FeedPostUi
import net.primal.android.notes.feed.model.PollType
import net.primal.android.notes.feed.model.asFeedPostUi
import net.primal.android.profile.mention.UserMentionHandler
import net.primal.android.profile.mention.appendUserTagAtSignAtCursorPosition
import net.primal.android.user.accounts.UserAccountsStore
import net.primal.android.user.accounts.active.ActiveAccountStore
import net.primal.android.user.domain.ContentDisplaySettings
import net.primal.core.networking.blossom.AndroidPrimalBlossomUploadService
import net.primal.core.networking.blossom.UploadJob
import net.primal.core.networking.blossom.UploadResult
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.fetchAndGet
import net.primal.core.utils.fold
import net.primal.core.utils.isLnInvoice
import net.primal.core.utils.map
import net.primal.core.utils.runCatching
import net.primal.domain.common.exception.NetworkException
import net.primal.domain.events.EventRelayHintsRepository
import net.primal.domain.messages.ChatRepository
import net.primal.domain.nostr.MAX_RELAY_HINTS
import net.primal.domain.nostr.Naddr
import net.primal.domain.nostr.Nevent
import net.primal.domain.nostr.Nip19TLV
import net.primal.domain.nostr.Nip19TLV.toNaddrString
import net.primal.domain.nostr.Nip19TLV.toNeventString
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.asATagValue
import net.primal.domain.nostr.buildNeventFromReplyOrRootNoteTag
import net.primal.domain.nostr.cryptography.SignatureException
import net.primal.domain.nostr.hasRootMarker
import net.primal.domain.nostr.publisher.MissingRelaysException
import net.primal.domain.nostr.utils.takeAsNaddrOrNull
import net.primal.domain.nostr.utils.takeAsNeventOrNull
import net.primal.domain.nostr.utils.withNostrPrefix
import net.primal.domain.posts.FeedPost
import net.primal.domain.posts.FeedRepository
import net.primal.domain.reads.Article
import net.primal.domain.reads.ArticleRepository
import net.primal.domain.reads.HighlightRepository

@Suppress("LongParameterList")
class NoteEditorViewModel @AssistedInject constructor(
    userMentionHandlerFactory: UserMentionHandler.Factory,
    @Assisted private val args: NoteEditorArgs,
    private val fileAnalyser: FileAnalyser,
    private val activeAccountStore: ActiveAccountStore,
    private val userAccountsStore: UserAccountsStore,
    private val feedRepository: FeedRepository,
    private val notePublishHandler: NotePublishHandler,
    private val chatRepository: ChatRepository,
    private val primalUploadService: AndroidPrimalBlossomUploadService,
    private val highlightRepository: HighlightRepository,
    private val articleRepository: ArticleRepository,
    private val relayHintsRepository: EventRelayHintsRepository,
    private val dispatcherProvider: DispatcherProvider,
    private val customEmojiRepository: CustomEmojiRepository,
) : ViewModel() {

    private val userMentionHandler = userMentionHandlerFactory.create(
        scope = viewModelScope,
        userId = activeAccountStore.activeUserId(),
    )

    private var countdownJob: Job? = null
    private var publishJob: Job? = null

    private val referencedArticleNaddr = args.referencedArticleNaddr?.let(Nip19TLV::parseUriAsNaddrOrNull)
    private val referencedHighlightNevent = args.referencedHighlightNevent?.let(Nip19TLV::parseUriAsNeventOrNull)
    private val referencedNoteNevent = args.referencedNoteNevent?.let(Nip19TLV::parseUriAsNeventOrNull)

    private val _state = MutableStateFlow(
        UiState(
            isQuoting = args.isQuoting,
            isPrivateReply = args.isPrivateReply,
            privateReplyRecipientId = args.privateReplyRecipientId,
            privateReplyRecipientPickerVisible = args.showPrivateReplyRecipientPicker,
            canSendPrivateReply = args.referencedNoteNevent != null || args.privateReplyParentId != null,
            pollState = if (args.startWithPoll) PollEditorState() else null,
        ),
    )
    val state = _state.asStateFlow()
    private fun setState(reducer: UiState.() -> UiState) = _state.getAndUpdate { it.reducer() }

    private val events: MutableSharedFlow<UiEvent> = MutableSharedFlow()
    fun setEvent(event: UiEvent) = viewModelScope.launch { events.emit(event) }

    private val _effect: Channel<SideEffect> = Channel()
    val effect = _effect.receiveAsFlow()
    private fun sendEffect(effect: SideEffect) = viewModelScope.launch { _effect.send(effect) }

    private val attachmentUploads = mutableMapOf<UUID, UploadJob>()
    private var pickedCustomEmojis: Map<String, String> = emptyMap()

    init {
        handleArgs()
        subscribeToEvents()
        observeAccounts()
        observeUserTaggingState()
        observeCustomEmojis()
    }

    private fun observeCustomEmojis() =
        viewModelScope.launch {
            customEmojiRepository.library.collect { library ->
                setState { copy(availableCustomEmojis = library.availableEmojis + pickedCustomEmojis) }
            }
        }

    private fun handleArgs() {
        viewModelScope.launch {
            setStateFromArgs()

            if (args.isQuoting) {
                processQuotedEntities()
            } else {
                fetchReplyToEntities()
            }

            if (args.mediaUris.isNotEmpty()) {
                importPhotos(args.mediaUris.map { it.toUri() })
            }

            args.gif?.let { attachGif(it) }
        }
    }

    private fun processQuotedEntities() =
        viewModelScope.launch {
            val referencedUris = listOfNotNull(
                referencedNoteNevent?.let {
                    ReferencedUri.Note(
                        data = null,
                        loading = true,
                        uri = it.toNeventString(),
                        nevent = it,
                    )
                },
                referencedHighlightNevent?.let {
                    ReferencedUri.Highlight(
                        data = null,
                        loading = true,
                        uri = it.toNeventString(),
                        nevent = it,
                    )
                },
                referencedArticleNaddr?.let {
                    ReferencedUri.Article(
                        data = null,
                        loading = true,
                        uri = it.toNaddrString(),
                        naddr = it,
                    )
                },
            )

            setState { copy(referencedNostrUris = referencedNostrUris + referencedUris) }
            fetchNostrUris(uris = referencedUris)
        }

    private fun fetchReplyToEntities() {
        if (args.isPrivateReply) return
        if (referencedNoteNevent != null) {
            fetchNoteThreadFromNetwork(replyToNoteId = referencedNoteNevent.eventId)
            observeThreadConversation(replyToNoteId = referencedNoteNevent.eventId)
            observeArticleByCommentId(replyToNoteId = referencedNoteNevent.eventId)
        } else if (referencedArticleNaddr != null) {
            fetchArticleDetailsFromNetwork(replyToArticleNaddr = referencedArticleNaddr)
            observeArticleByNaddr(naddr = referencedArticleNaddr)
        }

        if (referencedHighlightNevent != null) {
            observeHighlight(highlightNevent = referencedHighlightNevent)
        }
    }

    private fun setStateFromArgs() {
        setState {
            copy(
                content = TextFieldValue(
                    text = args.content,
                    selection = TextRange(
                        start = args.contentSelectionStart,
                        end = args.contentSelectionEnd,
                    ),
                ),
                taggedUsers = args.taggedUsers,
            )
        }
    }

    private fun observeUserTaggingState() {
        viewModelScope.launch {
            userMentionHandler.state.collect { taggingState ->
                setState { copy(userTaggingState = taggingState) }
            }
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun subscribeToEvents() =
        viewModelScope.launch {
            events.collect { event ->
                when (event) {
                    is UiEvent.UpdateContent -> setState { copy(content = event.content) }
                    is UiEvent.PasteContent -> handlePasteContent(content = event.content)
                    is UiEvent.PublishNote -> schedulePublish()
                    is UiEvent.CancelScheduledPublish -> cancelScheduledPublish()
                    is UiEvent.ConfirmScheduledPublish -> confirmScheduledPublish()
                    is UiEvent.ImportLocalFiles -> importPhotos(event.uris)
                    is UiEvent.DiscardNoteAttachment -> discardAttachment(event.attachmentId)
                    is UiEvent.RetryUpload -> retryAttachmentUpload(event.attachmentId)
                    is UiEvent.SearchUsers -> userMentionHandler.search(event.query)
                    is UiEvent.ToggleSearchUsers -> userMentionHandler.toggleSearch(event.enabled)

                    is UiEvent.TagUser -> {
                        setState {
                            copy(
                                taggedUsers = this.taggedUsers.toMutableList().apply { add(event.taggedUser) },
                            )
                        }
                        userMentionHandler.markUserAsMentioned(profileId = event.taggedUser.userId)
                    }

                    UiEvent.ShowPrivateReplyRecipientPicker -> setState {
                        copy(privateReplyRecipientPickerVisible = true)
                    }

                    UiEvent.HidePrivateReplyRecipientPicker -> {
                        userMentionHandler.toggleSearch(enabled = false)
                        setState { copy(privateReplyRecipientPickerVisible = false) }
                    }

                    is UiEvent.SelectPrivateReplyRecipient -> {
                        userMentionHandler.toggleSearch(enabled = false)
                        setState {
                            copy(
                                isPrivateReply = true,
                                privateReplyRecipientId = event.userId,
                                privateReplyRecipientName = event.userName,
                                privateReplyRecipientPickerVisible = false,
                                attachments = emptyList(),
                                attachedGifs = emptyList(),
                                pollState = null,
                            )
                        }
                    }

                    UiEvent.ClearPrivateReplyRecipient -> setState {
                        copy(
                            isPrivateReply = false,
                            privateReplyRecipientId = null,
                            privateReplyRecipientName = null,
                            privateReplyRecipientPickerVisible = false,
                        )
                    }

                    UiEvent.AppendUserTagAtSign -> setState {
                        copy(content = this.content.appendUserTagAtSignAtCursorPosition())
                    }

                    UiEvent.DismissError -> setState { copy(error = null) }
                    is UiEvent.RefreshUri -> fetchNostrUris(
                        uris = state.value.referencedNostrUris.filter { it.uri == event.uri },
                    )

                    is UiEvent.RemoveUri -> setState {
                        copy(
                            referencedNostrUris = referencedNostrUris
                                .filterIndexed { index, _ -> index != event.uriIndex },
                        )
                    }

                    is UiEvent.RemoveHighlightByArticle ->
                        setState {
                            copy(
                                referencedNostrUris = referencedNostrUris.filter {
                                    it !is ReferencedUri.Highlight || it.data?.referencedEventATag != event.articleATag
                                },
                            )
                        }

                    is UiEvent.SelectAccount -> setState {
                        val selectedAccount = availableAccounts.find { it.pubkey == event.accountId }
                        copy(selectedAccount = selectedAccount ?: this.selectedAccount)
                    }

                    is UiEvent.InsertGif -> attachGif(event.gif)
                    is UiEvent.InsertCustomEmoji -> {
                        val added = event.emoji.shortcode to event.emoji.url
                        pickedCustomEmojis = pickedCustomEmojis + added
                        setState {
                            copy(
                                content = event.content,
                                availableCustomEmojis = availableCustomEmojis + added,
                            )
                        }
                    }
                    is UiEvent.RemoveGif -> setState {
                        copy(attachedGifs = attachedGifs.filter { it.id != event.gifId })
                    }

                    UiEvent.TogglePollMode -> handleTogglePollMode()
                    is UiEvent.UpdatePollChoice -> handleUpdatePollChoice(event)
                    UiEvent.AddPollChoice -> handleAddPollChoice()
                    is UiEvent.RemovePollChoice -> handleRemovePollChoice(event)
                    is UiEvent.UpdatePollLength -> handleUpdatePollLength(event)
                    is UiEvent.UpdatePollType -> handleUpdatePollType(event)
                    is UiEvent.UpdateMinZapAmount -> handleUpdateMinZapAmount(event)
                    is UiEvent.UpdateMaxZapAmount -> handleUpdateMaxZapAmount(event)
                }
            }
        }

    private fun observeAccounts() {
        viewModelScope.launch {
            userAccountsStore.userAccounts.collect { accounts ->
                val userAccounts = accounts.map { it.asUserAccountUi() }
                setState {
                    val currentActiveAccount = selectedAccount ?: userAccounts.find {
                        it.pubkey == activeAccountStore.activeUserId()
                    }
                    copy(
                        availableAccounts = userAccounts,
                        selectedAccount = currentActiveAccount,
                    )
                }
            }
        }
    }

    private fun handleTogglePollMode() =
        setState {
            if (pollState != null) copy(pollState = null) else copy(pollState = PollEditorState())
        }

    private fun handleUpdatePollChoice(event: UiEvent.UpdatePollChoice) =
        setState {
            val pollState = pollState ?: return@setState this
            copy(
                pollState = pollState.copy(
                    choices = pollState.choices.map { choice ->
                        if (choice.id == event.choiceId) {
                            choice.copy(text = event.text.take(MAX_POLL_CHOICE_LENGTH))
                        } else {
                            choice
                        }
                    },
                ),
            )
        }

    private fun handleAddPollChoice() =
        setState {
            val pollState = pollState ?: return@setState this
            if (pollState.choices.size >= MAX_POLL_CHOICES) return@setState this
            copy(pollState = pollState.copy(choices = pollState.choices + PollChoice()))
        }

    private fun handleRemovePollChoice(event: UiEvent.RemovePollChoice) =
        setState {
            val pollState = pollState ?: return@setState this
            if (pollState.choices.size <= MIN_POLL_CHOICES) return@setState this
            copy(
                pollState = pollState.copy(
                    choices = pollState.choices.filter { it.id != event.choiceId },
                ),
            )
        }

    private fun handleUpdatePollLength(event: UiEvent.UpdatePollLength) =
        setState {
            val pollState = pollState ?: return@setState this
            val totalMinutes = event.days * HOURS_PER_DAY * MINUTES_PER_HOUR +
                event.hours * MINUTES_PER_HOUR + event.minutes
            val maxTotalMinutes = MAX_POLL_LENGTH_DAYS * HOURS_PER_DAY * MINUTES_PER_HOUR
            val coercedMinutes = totalMinutes.coerceIn(MIN_POLL_LENGTH_MINUTES, maxTotalMinutes)
            if (coercedMinutes != totalMinutes) return@setState this
            copy(
                pollState = pollState.copy(
                    pollLengthDays = event.days,
                    pollLengthHours = event.hours,
                    pollLengthMinutes = event.minutes,
                ),
            )
        }

    private fun handleUpdatePollType(event: UiEvent.UpdatePollType) =
        setState {
            val pollState = pollState ?: return@setState this
            copy(pollState = pollState.copy(pollType = event.pollType))
        }

    private fun handleUpdateMinZapAmount(event: UiEvent.UpdateMinZapAmount) =
        setState {
            val pollState = pollState ?: return@setState this
            copy(pollState = pollState.copy(minZapAmountInSats = event.amountInSats))
        }

    private fun handleUpdateMaxZapAmount(event: UiEvent.UpdateMaxZapAmount) =
        setState {
            val pollState = pollState ?: return@setState this
            copy(pollState = pollState.copy(maxZapAmountInSats = event.amountInSats))
        }

    private fun attachGif(gif: GifItem) {
        setState { copy(attachedGifs = attachedGifs + NoteEditorContract.AttachedGif(gif = gif)) }
    }

    /**
     * The picked GIFs as already-uploaded attachments, so the publish path treats them exactly like
     * uploaded media: their URLs are appended to the content, and each gets a NIP-92 `imeta` tag
     * describing it — the type, the dimensions other clients use to reserve space before the GIF
     * loads, the size, and the provider's title as alt text.
     */
    private fun attachedGifsAsAttachments(): List<NoteAttachment> =
        _state.value.attachedGifs.map { attached ->
            val gif = attached.gif
            NoteAttachment(
                localUri = gif.url.toUri(),
                remoteUrl = gif.url,
                mimeType = gif.mimeType,
                uploadedSizeInBytes = gif.sizeBytes?.takeIf { it <= Int.MAX_VALUE }?.toInt(),
                dimensionInPixels = if (gif.width > 0 && gif.height > 0) "${gif.width}x${gif.height}" else null,
                altText = gif.contentDescription.takeIf { it.isNotBlank() },
            )
        }

    private fun handlePasteContent(content: TextFieldValue) =
        viewModelScope.launch {
            val tokens = content.text.extractEmbeddableNostrTokens(
                isEmbeddable = { mapUriToReferencedUri(it) != null },
            )
            val lnInvoices = content.text.split(" ").filter { it.isLnInvoice() }

            var contentText = content.text
            val referencedUris = buildList {
                tokens.forEach { token ->
                    val ref = mapUriToReferencedUri(token.canonicalUri) ?: return@forEach
                    add(ref)
                    contentText = contentText.replaceFirst(token.sourceMatch, "")
                }
                lnInvoices.forEach { invoice ->
                    mapUriToReferencedUri(invoice)?.let {
                        add(it)
                        contentText = contentText.replace(invoice, "")
                    }
                }
            }

            if (referencedUris.isNotEmpty()) {
                fetchNostrUris(referencedUris)
            }
            setState {
                copy(
                    referencedNostrUris = referencedUris + referencedNostrUris,
                    content = content.copy(text = contentText),
                )
            }
        }

    private fun fetchNostrUris(uris: List<ReferencedUri<*>>) =
        viewModelScope.launch {
            uris.onEach {
                when (it) {
                    is ReferencedUri.Article ->
                        fetchAndUpdateArticleUriDetails(it.uri, it.naddr)

                    is ReferencedUri.Note ->
                        fetchAndUpdateNoteUriDetails(it.uri, it.nevent)

                    is ReferencedUri.Highlight ->
                        getAndUpdateHighlightUriDetails(it.uri, it.nevent)

                    is ReferencedUri.LightningInvoice -> Unit
                }
            }
        }

    private fun observeHighlight(highlightNevent: Nevent) =
        viewModelScope.launch {
            highlightRepository.observeHighlightById(highlightId = highlightNevent.eventId)
                .collect {
                    setState { copy(replyToHighlight = it.asHighlightUi()) }
                }
        }

    private fun observeThreadConversation(replyToNoteId: String) {
        viewModelScope.launch {
            feedRepository.observeConversation(userId = activeAccountStore.activeUserId(), noteId = replyToNoteId)
                .filter { it.isNotEmpty() }
                .map { posts -> posts.map { it.asFeedPostUi() } }
                .flowOn(dispatcherProvider.io())
                .collect { conversation ->
                    val replyToNoteIndex = conversation.indexOfFirst { it.postId == replyToNoteId }
                    val thread = conversation.subList(0, replyToNoteIndex + 1)
                    setState { copy(replyToConversation = thread) }
                }
        }
    }

    private fun observeArticleByCommentId(replyToNoteId: String) =
        viewModelScope.launch {
            articleRepository.observeArticleByCommentId(commentNoteId = replyToNoteId)
                .filterNotNull()
                .collect { article ->
                    setState { copy(replyToArticle = article.mapAsFeedArticleUi()) }
                }
        }

    private fun observeArticleByNaddr(naddr: Naddr) =
        viewModelScope.launch {
            articleRepository.observeArticle(articleId = naddr.identifier, articleAuthorId = naddr.userId)
                .filterNotNull()
                .collect { article ->
                    setState { copy(replyToArticle = article.mapAsFeedArticleUi()) }
                }
        }

    private fun fetchNoteThreadFromNetwork(replyToNoteId: String) =
        viewModelScope.launch {
            try {
                feedRepository.fetchConversation(userId = activeAccountStore.activeUserId(), noteId = replyToNoteId)
            } catch (error: NetworkException) {
                Napier.w(throwable = error) { "Failed to fetch note thread for noteId=$replyToNoteId" }
            }
        }

    private fun fetchAndUpdateNoteUriDetails(uri: String, nevent: Nevent) =
        viewModelScope.launch {
            setState {
                copy(
                    referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Note>(
                        uri = uri,
                    ) { copy(loading = true) },
                )
            }
            fetchAndGet<FeedPost, NetworkException>(
                fetch = {
                    feedRepository.fetchConversation(
                        userId = activeAccountStore.activeUserId(),
                        noteId = nevent.eventId,
                        limit = 1,
                    )
                },
                get = { feedRepository.findAllPostsByIds(postIds = listOf(nevent.eventId)).firstOrNull() },
                onFinally = {
                    setState {
                        copy(
                            referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Note>(
                                uri = uri,
                            ) { copy(loading = false) },
                        )
                    }
                },
            ) { post ->
                setState {
                    copy(
                        referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Note>(uri = uri) {
                            copy(data = post.asFeedPostUi())
                        },
                    )
                }
            }
        }

    private fun getAndUpdateHighlightUriDetails(uri: String, nevent: Nevent) =
        viewModelScope.launch {
            setState {
                copy(
                    referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Highlight>(
                        uri = uri,
                    ) { copy(loading = true) },
                )
            }

            val highlight = highlightRepository.getHighlightById(highlightId = nevent.eventId)

            setState {
                copy(
                    referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Highlight>(uri = uri) {
                        copy(data = highlight?.asHighlightUi(), loading = false)
                    },
                )
            }
        }

    private fun fetchAndUpdateArticleUriDetails(uri: String, naddr: Naddr) =
        viewModelScope.launch {
            setState {
                copy(
                    referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Article>(
                        uri = uri,
                    ) { copy(loading = true) },
                )
            }

            fetchAndGet<Article, NetworkException>(
                fetch = {
                    articleRepository.fetchArticleAndComments(
                        userId = activeAccountStore.activeUserId(),
                        articleId = naddr.identifier,
                        articleAuthorId = naddr.userId,
                    )
                },
                get = { articleRepository.getArticleByATag(aTag = naddr.asATagValue()) },
                onFinally = {
                    setState {
                        copy(
                            referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Article>(uri = uri) {
                                copy(loading = false)
                            },
                        )
                    }
                },
            ) { article ->
                setState {
                    copy(
                        referencedNostrUris = referencedNostrUris.updateByUri<ReferencedUri.Article>(uri = uri) {
                            copy(data = article.mapAsFeedArticleUi())
                        },
                    )
                }
            }
        }

    private fun fetchArticleDetailsFromNetwork(replyToArticleNaddr: Naddr) =
        viewModelScope.launch {
            try {
                articleRepository.fetchArticleAndComments(
                    userId = activeAccountStore.activeUserId(),
                    articleId = replyToArticleNaddr.identifier,
                    articleAuthorId = replyToArticleNaddr.userId,
                )
            } catch (error: NetworkException) {
                Napier.w(throwable = error) { "Failed to fetch article details for naddr=$replyToArticleNaddr" }
            }
        }

    /**
     * Holds the note back for a few seconds so it can still be called off.
     *
     * Publishing to Nostr is effectively final — relays keep what they accept, a NIP-09 deletion
     * is only a request, and anyone who already fetched the note keeps their copy. A few seconds
     * of hesitation is the only recall this protocol offers.
     *
     * Attachments are a deliberate exception and the UI says so: images are uploaded to Blossom
     * when they are picked, not when the note is sent, so calling the note off leaves the upload
     * where it is. The timer holds back the note, not the file.
     */
    private fun schedulePublish() =
        viewModelScope.launch {
            // A second tap on "post" while a countdown or a publish is already running must not
            // queue another copy of the note.
            if (countdownJob?.isActive == true || publishJob?.isActive == true) return@launch
            val settings = activeAccountStore.activeUserAccount().contentDisplaySettings
            val isReply = referencedNoteNevent != null
            val timerApplies = settings.undoPostTimerEnabled &&
                (!isReply || settings.undoPostTimerForReplies)
            // Coerced on read: a value stored before the range existed must not stall the note.
            val seconds = settings.undoPostTimerSeconds.coerceIn(
                ContentDisplaySettings.MIN_UNDO_POST_SECONDS,
                ContentDisplaySettings.MAX_UNDO_POST_SECONDS,
            )

            if (!timerApplies || seconds <= 0) {
                publishPost()
                return@launch
            }

            countdownJob?.cancel()
            countdownJob = viewModelScope.launch {
                try {
                    for (remaining in seconds downTo 1) {
                        setState { copy(undoCountdownSeconds = remaining, undoPostTimerSeconds = seconds) }
                        delay(1.seconds)
                    }
                    setState { copy(undoCountdownSeconds = null) }
                    publishPost().join()
                } finally {
                    // Also runs on cancellation, so a called-off note never leaves the overlay up.
                    setState { copy(undoCountdownSeconds = null) }
                }
            }
        }

    private fun cancelScheduledPublish() {
        countdownJob?.cancel()
        countdownJob = null
        setState { copy(undoCountdownSeconds = null) }
    }

    /** Skips the rest of the wait and publishes right away — the user already reviewed the note. */
    private fun confirmScheduledPublish() {
        countdownJob?.cancel()
        countdownJob = null
        setState { copy(undoCountdownSeconds = null) }
        publishPost()
    }

    /**
     * Returns the publish already in flight instead of starting a second one. "Post now" on the
     * undo overlay can land in the same instant the countdown runs out and starts publishing on
     * its own; cancelling the countdown does not stop that separately launched publish, so
     * without this guard the same note went out twice.
     */
    private fun publishPost(): Job {
        publishJob?.takeIf { it.isActive }?.let { return it }
        return launchPublish().also { publishJob = it }
    }

    private fun launchPublish() =
        viewModelScope.launch {
            setState { copy(publishing = true) }
            try {
                val userId = state.value.selectedAccount?.pubkey ?: activeAccountStore.activeUserId()
                val content = resolveNoteContent()

                if (state.value.isPrivateReply) {
                    publishPrivateReply(userId = userId, content = content)
                    resetState()
                    sendEffect(SideEffect.PostPublished)
                    return@launch
                }

                val replyToPost = referencedNoteNevent?.eventId?.let {
                    feedRepository.findPostsById(it)
                }
                val replyToNoteNevent = replyToPost?.asFeedPostUi()?.asNevent() ?: referencedNoteNevent
                val rootNoteNevent = replyToPost?.tags
                    ?.find { it.hasRootMarker() }
                    ?.buildNeventFromReplyOrRootNoteTag()
                    ?: replyToNoteNevent

                publishNoteOrPoll(
                    userId = userId,
                    content = content,
                    pollState = state.value.pollState,
                    rootNoteNevent = rootNoteNevent,
                    replyToNoteNevent = replyToNoteNevent,
                )

                if (referencedNoteNevent != null) {
                    scheduleFetchReplies()
                }

                resetState()

                sendEffect(SideEffect.PostPublished)
            } catch (error: SignatureException) {
                // Calling off the proof of work is not a failure: the draft stays and nothing is said.
                if (error.cause !is ProofOfWorkCancelled) {
                    Napier.w(throwable = error) { "Failed to publish post due to signature error." }
                    setErrorState(error = UiError.PublishError(cause = error.cause))
                }
            } catch (error: NostrPublishException) {
                Napier.w(throwable = error) { "Failed to publish post due to nostr publish error." }
                setErrorState(error = UiError.PublishError(cause = error.cause))
            } catch (error: MissingRelaysException) {
                Napier.w(throwable = error) { "Failed to publish post due to missing relays." }
                setErrorState(error = UiError.MissingRelaysConfiguration(cause = error.cause))
            } catch (error: IllegalStateException) {
                Napier.w(throwable = error) { "Failed to send private reply." }
                setErrorState(error = UiError.PublishError(cause = error))
            } catch (error: CancellationException) {
                throw error
            } catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
                // Deliberately a catch-all. Publishing reaches a signer (local key, Amber, a
                // NIP-46 bunker) and, for a private reply, the whole NIP-44/NIP-59 pipeline —
                // each of which can fail in ways none of the typed cases above cover. An escaping
                // exception here used to take the composer down with the user's unsent text in it.
                Napier.w(throwable = error) { "Unexpected error while publishing post." }
                setErrorState(error = UiError.PublishError(cause = error))
            } finally {
                setState { copy(publishing = false) }
            }
        }

    /**
     * Sends the composed text as a gift-wrapped private reply instead of publishing it.
     *
     * Resolving the root is a fallback chain because each source knows a different amount: the
     * parent note's own NIP-10 tags are authoritative when it is cached, the loaded conversation
     * knows it whenever the thread screen has one, the navigation argument carries what the screen
     * that opened the composer believed, and a reply straight to a root note has no separate root
     * at all — it is its own.
     */
    private suspend fun publishPrivateReply(userId: String, content: String) {
        val parentId = referencedNoteNevent?.eventId
            ?: requireNotNull(args.privateReplyParentId)
        val parentPost = feedRepository.findPostsById(parentId)?.asFeedPostUi()
        val rootId = parentPost?.threadRootId
            ?: state.value.replyToConversation.firstOrNull()?.threadRootId
            ?: state.value.replyToConversation.firstOrNull()?.postId
            ?: args.privateReplyRootId
            ?: parentId
        // A private reply carries no tags for attachments, so its GIFs travel as plain URLs in the
        // text, the way they always did.
        val gifUrls = state.value.attachedGifs.map { it.gif.url }
        val text = gifUrls.fold(content) { text, gifUrl -> if (text.isBlank()) gifUrl else "$text\n$gifUrl" }
        chatRepository.sendPrivateReply(
            userId = userId,
            receiverId = requireNotNull(state.value.privateReplyRecipientId),
            text = text,
            rootId = rootId,
            parentId = parentId,
        )
    }

    private suspend fun resolveNoteContent(): String {
        val noteContent = userMentionHandler.replaceUserMentionsWithUserIds(
            content = _state.value.content.text,
            users = _state.value.taggedUsers,
        )

        return noteContent.concatenateUris()
    }

    private fun PollEditorState.toPollPublishRequest(): PollPublishRequest {
        val isZapPoll = pollType == PollType.Zap
        val filteredChoices = choices
            .filter { it.text.isNotBlank() }
            .mapIndexed { index, choice ->
                PollOption(
                    id = if (isZapPoll) index.toString() else choice.id.toString(),
                    label = choice.text,
                )
            }
        val endsAt = System.currentTimeMillis() / MILLIS_IN_SECOND +
            pollLengthDays * SECONDS_IN_DAY +
            pollLengthHours * SECONDS_IN_HOUR +
            pollLengthMinutes * SECONDS_IN_MINUTE

        return PollPublishRequest(
            isZapPoll = isZapPoll,
            choices = filteredChoices,
            endsAt = endsAt,
            minZapAmountInSats = minZapAmountInSats,
            maxZapAmountInSats = maxZapAmountInSats,
        )
    }

    private suspend fun publishNoteOrPoll(
        userId: String,
        content: String,
        pollState: PollEditorState?,
        rootNoteNevent: Nevent?,
        replyToNoteNevent: Nevent?,
    ) {
        if (pollState != null) {
            notePublishHandler.publishPoll(
                userId = userId,
                content = content,
                attachments = _state.value.attachments + attachedGifsAsAttachments(),
                customEmojis = _state.value.availableCustomEmojis,
                pollRequest = pollState.toPollPublishRequest(),
                rootNoteNevent = rootNoteNevent,
                rootArticleNaddr = referencedArticleNaddr
                    ?: _state.value.replyToArticle?.generateNaddr(),
                rootHighlightNevent = referencedHighlightNevent
                    ?: _state.value.replyToHighlight?.generateNevent(),
                replyToNoteNevent = replyToNoteNevent,
            )
        } else if (args.isQuoting) {
            notePublishHandler.publishShortTextNote(
                userId = userId,
                content = content,
                attachments = _state.value.attachments + attachedGifsAsAttachments(),
                customEmojis = _state.value.availableCustomEmojis,
            )
        } else {
            notePublishHandler.publishShortTextNote(
                userId = userId,
                content = content,
                attachments = _state.value.attachments + attachedGifsAsAttachments(),
                customEmojis = _state.value.availableCustomEmojis,
                rootNoteNevent = rootNoteNevent,
                replyToNoteNevent = replyToNoteNevent,
                rootArticleNaddr = referencedArticleNaddr
                    ?: _state.value.replyToArticle?.generateNaddr(),
                rootHighlightNevent = referencedHighlightNevent
                    ?: _state.value.replyToHighlight?.generateNevent(),
            )
        }
    }

    private fun fetchNoteReplies() {
        if (referencedNoteNevent != null) {
            fetchNoteThreadFromNetwork(referencedNoteNevent.eventId)
        }
    }

    private fun scheduleFetchReplies() =
        viewModelScope.launch {
            delay(750.milliseconds)
            fetchNoteReplies()
        }

    private fun resetState() {
        setState {
            copy(
                content = TextFieldValue(),
                attachments = emptyList(),
                attachedGifs = emptyList(),
                pollState = null,
            )
        }
    }

    private fun importPhotos(uris: List<Uri>) {
        val newAttachments = uris.map { NoteAttachment(localUri = it) }
        setState { copy(attachments = attachments + newAttachments) }

        viewModelScope.launch {
            newAttachments
                .map {
                    val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
                        uploadAttachment(attachment = it)
                    }
                    val uploadJob = UploadJob(job = job)
                    attachmentUploads[it.id] = uploadJob
                    uploadJob
                }.forEach {
                    it.job.start()
                    it.job.join()
                }
            checkUploadQueueAndDisableFlagIfCompleted()
        }
    }

    private suspend fun uploadAttachment(attachment: NoteAttachment) {
        var updatedAttachment = attachment
        try {
            setState { copy(uploadingAttachments = true) }
            updatedAttachment = updatedAttachment.copy(uploadError = null)
            updateNoteAttachmentState(attachment = updatedAttachment)

            val userId = state.value.selectedAccount?.pubkey ?: activeAccountStore.activeUserId()
            val uploadResult = primalUploadService.upload(
                uri = attachment.localUri,
                userId = userId,
                onProgress = { uploadedBytes, totalBytes ->
                    updatedAttachment = updatedAttachment.copy(
                        originalUploadedInBytes = uploadedBytes,
                        originalSizeInBytes = totalBytes,
                    )
                    updateNoteAttachmentState(attachment = updatedAttachment)
                },
            )

            when (uploadResult) {
                is UploadResult.Success -> {
                    updatedAttachment = updatedAttachment.copy(
                        remoteUrl = uploadResult.remoteUrl,
                        originalHash = uploadResult.originalHash,
                        originalSizeInBytes = uploadResult.originalFileSize.toInt(),
                        mimeType = uploadResult.nip94?.m,
                        dimensionInPixels = uploadResult.nip94?.dim,
                    )
                    updateNoteAttachmentState(attachment = updatedAttachment)

                    val mediaInfo = fileAnalyser.extractMediaInfo(attachment.localUri)
                    if (mediaInfo.hasAnyData) {
                        updatedAttachment = updatedAttachment.copy(
                            mimeType = mediaInfo.mimeType ?: updatedAttachment.mimeType,
                            dimensionInPixels = mediaInfo.dimensionInPixels ?: updatedAttachment.dimensionInPixels,
                            durationInSeconds = mediaInfo.durationInSeconds,
                            bitrateInBitsPerSec = mediaInfo.bitrateInBitsPerSec,
                        )
                        updateNoteAttachmentState(updatedAttachment)
                    }
                }

                is UploadResult.Failed -> {
                    Napier.w(throwable = uploadResult.error) { "Failed to upload attachment." }
                    updateNoteAttachmentState(attachment = updatedAttachment.copy(uploadError = uploadResult.error))
                    setErrorState(error = UiError.FailedToUploadAttachment(cause = uploadResult.error))
                }
            }
        } catch (error: SignatureException) {
            Napier.w(throwable = error) { "Failed to upload attachment due to signature error." }
            updateNoteAttachmentState(attachment = updatedAttachment.copy(uploadError = error))
        }
    }

    private fun updateNoteAttachmentState(attachment: NoteAttachment) {
        setState {
            val attachments = this.attachments.toMutableList()
            val index = attachments.indexOfFirst { attachment.id == it.id }
            if (index != -1) attachments.set(index = index, element = attachment)
            this.copy(attachments = attachments)
        }
    }

    private fun discardAttachment(attachmentId: UUID) =
        viewModelScope.launch {
            attachmentUploads[attachmentId]?.cancel()
            setState {
                val attachments = this.attachments.toMutableList()
                attachments.removeIf { it.id == attachmentId }
                this.copy(
                    attachments = attachments,
                    uploadingAttachments = if (attachments.isEmpty()) false else this.uploadingAttachments,
                )
            }
        }

    private fun UploadJob?.cancel() = this?.job?.cancel()

    private fun retryAttachmentUpload(attachmentId: UUID) =
        viewModelScope.launch {
            val noteAttachment = _state.value.attachments.firstOrNull { it.id == attachmentId }
            if (noteAttachment != null) {
                val job = viewModelScope.launch {
                    uploadAttachment(attachment = noteAttachment)
                }
                attachmentUploads[attachmentId] = UploadJob(job = job)
                job.join()
                checkUploadQueueAndDisableFlagIfCompleted()
            }
        }

    private fun checkUploadQueueAndDisableFlagIfCompleted() {
        val attachments = _state.value.attachments
        val attachmentsInUpload = attachments.count {
            it.uploadError == null && it.remoteUrl == null
        }
        setState { copy(uploadingAttachments = attachmentsInUpload > 0) }
    }

    private fun setErrorState(error: UiError) {
        setState { copy(error = error) }
        viewModelScope.launch {
            delay(2.seconds)
            if (state.value.error == error) {
                setState { copy(error = null) }
            }
        }
    }

    private inline fun <reified T : ReferencedUri<*>> List<ReferencedUri<*>>.updateByUri(
        uri: String,
        reducer: T.() -> T,
    ): List<ReferencedUri<*>> =
        map {
            if (it.uri == uri && it is T) {
                it.reducer()
            } else {
                it
            }
        }

    private fun mapUriToReferencedUri(uri: String): ReferencedUri<*>? {
        if (uri.isLnInvoice()) {
            return ReferencedUri.LightningInvoice(
                data = uri,
                uri = uri,
                loading = false,
            )
        }

        return uri.takeAsNaddrOrNull()
            .takeIf { it?.kind == NostrEventKind.LongFormContent.value }
            ?.let { naddr ->
                ReferencedUri.Article(
                    data = null,
                    loading = true,
                    uri = uri,
                    naddr = naddr,
                )
            } ?: uri.takeAsNeventOrNull()?.toEmbeddableReferencedUriOrNull(uri)
    }

    private suspend fun FeedPostUi.asNevent(): Nevent {
        val relayHints = runCatching { relayHintsRepository.findRelaysByIds(listOf(this.postId)) }.getOrNull()

        return Nevent(
            kind = NostrEventKind.ShortTextNote.value,
            userId = this.authorId,
            eventId = this.postId,
            relays = relayHints?.firstOrNull { it.eventId == this.postId }?.relays?.take(MAX_RELAY_HINTS)
                ?: emptyList(),
        )
    }

    private fun String.concatenateUris(): String {
        return this + state.value.referencedNostrUris.map { it.uri }
            .joinToString(separator = " \n\n", prefix = " \n\n") { it.withNostrPrefix() }
    }

    companion object {
        const val MAX_POLL_CHOICES = 5
        const val MIN_POLL_CHOICES = 2
        const val MAX_POLL_CHOICE_LENGTH = 35
        private const val MILLIS_IN_SECOND = 1000L
        private const val SECONDS_IN_MINUTE = 60L
        private const val SECONDS_IN_HOUR = 3600L
        private const val SECONDS_IN_DAY = 86400L
        private const val MINUTES_PER_HOUR = 60
        private const val HOURS_PER_DAY = 24
        private const val MIN_POLL_LENGTH_MINUTES = 1
        private const val MAX_POLL_LENGTH_DAYS = 30
    }
}
