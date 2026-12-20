package net.primal.android.editor

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.librenostr.android.R
import java.util.*
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.primal.android.articles.feed.ui.FeedArticleListItem
import net.primal.android.articles.feed.ui.FeedArticleUi
import net.primal.android.articles.highlights.HighlightUi
import net.primal.android.core.compose.MediaPickerIconButton
import net.primal.android.core.compose.PrimalAsyncImage
import net.primal.android.core.compose.PrimalDefaults
import net.primal.android.core.compose.PrimalDivider
import net.primal.android.core.compose.PrimalLoadingSpinner
import net.primal.android.core.compose.PrimalScaffold
import net.primal.android.core.compose.PrimalTopAppBar
import net.primal.android.core.compose.ReplyingToText
import net.primal.android.core.compose.SnackbarErrorHandler
import net.primal.android.core.compose.UniversalAvatarThumbnail
import net.primal.android.core.compose.attachment.model.EventUriUi
import net.primal.android.core.compose.button.PrimalLoadingButton
import net.primal.android.core.compose.foundation.isAppInDarkPrimalTheme
import net.primal.android.core.compose.foundation.keyboardVisibilityAsState
import net.primal.android.core.compose.icons.OutkastNavigationIcons
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.core.compose.icons.PrimalIcons
import net.primal.android.core.compose.icons.primaliconpack.Delete
import net.primal.android.core.compose.icons.primaliconpack.Gif
import net.primal.android.core.compose.icons.primaliconpack.Poll
import net.primal.android.core.errors.resolveUiErrorMessage
import net.primal.android.drawer.multiaccount.ui.AccountSwitcherBottomSheet
import net.primal.android.editor.NoteEditorContract.UiEvent
import net.primal.android.editor.domain.NoteAttachment
import net.primal.android.editor.ui.NoteAttachmentPreview
import net.primal.android.editor.ui.NoteOutlinedTextField
import net.primal.android.editor.ui.NoteTagUserLazyColumn
import net.primal.android.editor.ui.PublishCountdownOverlay
import net.primal.android.editor.ui.poll.PollEditorSection
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.picker.EmojiPickerInlineContent
import net.primal.android.emoji.picker.EmojiPickerViewModel
import net.primal.android.explore.search.ui.UserProfileListItem
import net.primal.android.gifpicker.GifPickerInlineContent
import net.primal.android.gifpicker.GifPickerViewModel
import net.primal.android.gifpicker.domain.GifItem
import net.primal.android.nostr.mappers.toReferencedHighlight
import net.primal.android.notes.feed.model.FeedPostUi
import net.primal.android.notes.feed.model.NoteContentUi
import net.primal.android.notes.feed.model.PollType
import net.primal.android.notes.feed.model.toNoteContentUi
import net.primal.android.notes.feed.note.ui.FeedNoteHeader
import net.primal.android.notes.feed.note.ui.NoteContent
import net.primal.android.notes.feed.note.ui.NoteLightningInvoice
import net.primal.android.notes.feed.note.ui.NoteUnknownEvent
import net.primal.android.notes.feed.note.ui.ReferencedArticleCard
import net.primal.android.notes.feed.note.ui.ReferencedHighlight
import net.primal.android.notes.feed.note.ui.ReferencedNoteCard
import net.primal.android.notes.feed.note.ui.events.NoteCallbacks
import net.primal.android.theme.AppTheme
import net.primal.core.utils.runCatching
import net.primal.domain.links.EventUriType
import net.primal.domain.nostr.asATagValue
import net.primal.domain.nostr.cryptography.utils.assureValidPubKeyHex
import net.primal.domain.nostr.utils.isValidNostrPublicKey

private const val KEYBOARD_SETTLE_DELAY = 300L

private val NOTE_PLACEHOLDER_PHRASES = listOf(
    "What are your thoughts today?",
    "What's going on in your corner of the world?",
    "What caught your attention today?",
    "What are you learning right now?",
    "What made you smile today?",
    "What are you building this week?",
    "What idea keeps coming back to you?",
    "What would you like to remember about today?",
    "What are you reading, watching, or listening to?",
    "What's one small win from today?",
    "What conversation are you still thinking about?",
    "What deserves more attention today?",
    "What are you curious about right now?",
    "What did today teach you?",
    "What's happening in your community?",
    "What are you grateful for today?",
    "What are you working through at the moment?",
    "What would you like everyone to know?",
    "What's the best thing you discovered today?",
    "Let everyone know what you think about what happened today.",
    "Did you post your daily reminder to stack Bitcoin?",
    "Somebody needs to know that spending Bitcoin matters just as much as stacking it.",
    "Are you stacking sats or still waiting for the perfect dip?",
    "Bitcoin doesn't need permission — did you share that reminder today?",
    "What's your strongest conviction about Bitcoin right now?",
    "Did your savings gain a little more orange today?",
    "Stack patiently, spend intentionally, stay sovereign.",
    "What would a Bitcoin standard change in your life?",
    "Not your keys, not your coins — have you checked your setup?",
    "Who needs to hear that Bitcoin is freedom technology today?",
)

@Composable
fun NoteEditorScreen(viewModel: NoteEditorViewModel, callbacks: NoteEditorContract.ScreenCallbacks) {
    val uiState = viewModel.state.collectAsState()
    val gifPickerViewModel: GifPickerViewModel = hiltViewModel()
    val emojiPickerViewModel: EmojiPickerViewModel = hiltViewModel()

    LaunchedEffect(viewModel, callbacks) {
        viewModel.effect.collect {
            when (it) {
                NoteEditorContract.SideEffect.PostPublished -> callbacks.onClose()
            }
        }
    }

    NoteEditorScreen(
        state = uiState.value,
        callbacks = callbacks,
        eventPublisher = { viewModel.setEvent(it) },
        gifPickerViewModel = gifPickerViewModel,
        emojiPickerViewModel = emojiPickerViewModel,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    state: NoteEditorContract.UiState,
    callbacks: NoteEditorContract.ScreenCallbacks,
    eventPublisher: (UiEvent) -> Unit,
    gifPickerViewModel: GifPickerViewModel? = null,
    emojiPickerViewModel: EmojiPickerViewModel? = null,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardVisible by keyboardVisibilityAsState()
    val scope = rememberCoroutineScope()
    var showAccountSwitcher by remember { mutableStateOf(false) }
    var showGifPicker by remember { mutableStateOf(false) }
    var showEmojiPicker by remember { mutableStateOf(false) }

    if (showAccountSwitcher && state.selectedAccount != null) {
        AccountSwitcherBottomSheet(
            accounts = state.availableAccounts,
            activeAccount = state.selectedAccount,
            onAccountClick = {
                showAccountSwitcher = false
                eventPublisher(UiEvent.SelectAccount(it))
            },
            onDismissRequest = {
                showAccountSwitcher = false
            },
        )
    }

    if (state.privateReplyRecipientPickerVisible) {
        PrivateReplyRecipientDialog(
            state = state,
            onDismiss = { eventPublisher(UiEvent.HidePrivateReplyRecipientPicker) },
            onRecipientSelected = { userId, userName ->
                eventPublisher(UiEvent.SelectPrivateReplyRecipient(userId = userId, userName = userName))
            },
            onSearch = { eventPublisher(UiEvent.SearchUsers(it)) },
        )
    }

    SnackbarErrorHandler(
        error = state.error,
        snackbarHostState = snackbarHostState,
        errorMessageResolver = { it.resolveUiErrorMessage(context) },
        onErrorDismiss = { eventPublisher(UiEvent.DismissError) },
    )

    if (state.undoCountdownSeconds != null) {
        // Takes over the screen on purpose: this is the only chance to call the note back.
        PublishCountdownOverlay(
            secondsRemaining = state.undoCountdownSeconds,
            totalSeconds = state.undoPostTimerSeconds,
            hasUploadedAttachments = state.attachments.isNotEmpty(),
            notePreview = state.toPreviewNoteContentUi(),
            onCancel = { eventPublisher(UiEvent.CancelScheduledPublish) },
            onConfirmNow = { eventPublisher(UiEvent.ConfirmScheduledPublish) },
        )
        return
    }

    PrimalScaffold(
        topBar = {
            PrimalTopAppBar(
                title = if (state.isPrivateReply) {
                    stringResource(id = R.string.note_editor_private_reply_title)
                } else {
                    ""
                },
                navigationIcon = Icons.Outlined.Close,
                onNavigationIconClick = callbacks.onClose,
                navigationIconContentDescription = stringResource(id = R.string.accessibility_close),
                showDivider = true,
                actions = {
                    PrimalLoadingButton(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .height(34.dp)
                            .wrapContentWidth(),
                        text = state.resolvePublishNoteButtonText(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 0.dp),
                        enabled = state.isPublishEnabled(),
                        onClick = { eventPublisher(UiEvent.PublishNote) },
                    )
                },
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
        content = { paddingValues ->
            NoteEditorBox(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                state = state,
                eventPublisher = eventPublisher,
                contentPadding = paddingValues,
                noteCallbacks = NoteCallbacks(),
                onShowAccountSwitcher = {
                    if (keyboardVisible) {
                        focusManager.clearFocus()
                        scope.launch {
                            delay(KEYBOARD_SETTLE_DELAY)
                            showAccountSwitcher = true
                        }
                    } else {
                        showAccountSwitcher = true
                    }
                },
                onGifClick = {
                    showGifPicker = !showGifPicker
                    showEmojiPicker = false
                },
                showGifPicker = showGifPicker,
                gifPickerViewModel = gifPickerViewModel,
                onGifDismiss = { showGifPicker = false },
                onGifSelected = {
                    eventPublisher(UiEvent.InsertGif(it))
                    showGifPicker = false
                },
                emojiPanel = EmojiPanelState(
                    visible = showEmojiPicker,
                    viewModel = emojiPickerViewModel,
                    onToggle = {
                        showEmojiPicker = !showEmojiPicker
                        showGifPicker = false
                    },
                    onDismiss = { showEmojiPicker = false },
                    onUnicodeEmojiSelected = { emoji ->
                        eventPublisher(UiEvent.UpdateContent(state.content.withTextInserted(emoji)))
                    },
                    onCustomEmojiSelected = { emoji ->
                        eventPublisher(
                            UiEvent.InsertCustomEmoji(
                                emoji = emoji,
                                content = state.content.withShortcodeInserted(emoji.shortcode),
                            ),
                        )
                    },
                    onManagePacks = {
                        showEmojiPicker = false
                        callbacks.onManageEmojiPacks()
                    },
                ),
            )
        },
    )
}

@Composable
private fun NoteEditorContract.UiState.resolvePublishNoteButtonText() =
    when {
        publishing && isPrivateReply -> stringResource(id = R.string.note_editor_private_reply_sending)
        publishing -> if (isQuoting) {
            stringResource(id = R.string.note_editor_quoting_publishing_button)
        } else if (isReply) {
            stringResource(id = R.string.note_editor_reply_publishing_button)
        } else {
            stringResource(id = R.string.note_editor_post_publishing_button)
        }

        uploadingAttachments -> stringResource(id = R.string.note_editor_uploading_attachments)

        isPrivateReply -> stringResource(id = R.string.note_editor_private_reply_send)
        else -> if (isQuoting) {
            stringResource(id = R.string.note_editor_quote_publish_button)
        } else if (isReply) {
            stringResource(id = R.string.note_editor_reply_publish_button)
        } else {
            stringResource(id = R.string.note_editor_post_publish_button)
        }
    }

private fun NoteEditorContract.UiState.isPublishEnabled(): Boolean {
    val hasBlockingState = publishing || uploadingAttachments ||
        attachments.any { it.uploadError != null }

    if (hasBlockingState) return false

    return if (pollState != null) {
        content.text.isNotBlank() &&
            pollState.choices.count { it.text.isNotBlank() } >= 2 &&
            (
                pollState.pollType != PollType.Zap ||
                    pollState.minZapAmountInSats == null ||
                    pollState.maxZapAmountInSats == null ||
                    pollState.minZapAmountInSats <= pollState.maxZapAmountInSats
                )
    } else {
        content.text.isNotBlank() || attachments.isNotEmpty() || attachedGifs.isNotEmpty()
    }
}

@Suppress("LongMethod")
@ExperimentalMaterial3Api
@Composable
private fun NoteEditorBox(
    state: NoteEditorContract.UiState,
    eventPublisher: (UiEvent) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    noteCallbacks: NoteCallbacks,
    onShowAccountSwitcher: () -> Unit,
    onGifClick: () -> Unit,
    showGifPicker: Boolean,
    gifPickerViewModel: GifPickerViewModel?,
    onGifDismiss: () -> Unit,
    onGifSelected: (GifItem) -> Unit,
    emojiPanel: EmojiPanelState,
) {
    val editorListState = rememberLazyListState()
    var noteEditorMaxHeightPx by remember { mutableIntStateOf(0) }
    var replyNoteHeightPx by remember { mutableIntStateOf(0) }
    var quotedEventHeightPx by remember { mutableIntStateOf(0) }
    val replyingToPaddingTop = 8.dp
    var replyingToNoticeHeightPx by remember { mutableIntStateOf(0) }
    var footerHeight by remember { mutableIntStateOf(0) }

    val density = LocalDensity.current
    var extraSpacing by remember { mutableStateOf(0.dp) }
    extraSpacing = if (state.isReply) {
        with(density) {
            val replyHeight = replyNoteHeightPx.toDp() + replyingToNoticeHeightPx.toDp() + replyingToPaddingTop
            val noteEditorMaxHeight = noteEditorMaxHeightPx.toDp()
            noteEditorMaxHeight - replyHeight - attachmentsHeightDp - quotedEventHeightPx.toDp()
        }
    } else {
        0.dp
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.BottomCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .background(color = AppTheme.colorScheme.surfaceVariant)
                .fillMaxSize()
                .padding(contentPadding)
                .onSizeChanged { noteEditorMaxHeightPx = it.height },
            state = editorListState,
            contentPadding = PaddingValues(bottom = with(density) { footerHeight.toDp() }),
        ) {
            if (!state.isQuoting) {
                referencedEventsAndConversationAsReplyTo(
                    modifier = Modifier.padding(all = 16.dp),
                    referencedHighlight = state.replyToHighlight,
                    referencedArticle = state.replyToArticle,
                    conversation = state.replyToConversation,
                )
            }

            item("reply") {
                NoteEditor(
                    state = state,
                    replyingToPaddingTop = replyingToPaddingTop,
                    outlineColor = AppTheme.colorScheme.outline,
                    eventPublisher = eventPublisher,
                    onReplyToNoticeHeightChanged = { replyingToNoticeHeightPx = it },
                    onReplyNoteHeightChanged = { replyNoteHeightPx = it },
                    onShowAccountSwitcher = onShowAccountSwitcher,
                )
            }

            if (state.pollState != null) {
                item(key = "pollEditor") {
                    PollEditorSection(
                        pollState = state.pollState,
                        eventPublisher = eventPublisher,
                        footerHeightPx = footerHeight,
                    )
                }
            }

            nostrUris(
                nostrUris = state.referencedNostrUris,
                noteCallbacks = noteCallbacks,
                onRetryUriClick = { eventPublisher(UiEvent.RefreshUri(it.uri)) },
                onRemoveUriClick = { eventPublisher(UiEvent.RemoveUri(it)) },
                onRemoveHighlight = { eventPublisher(UiEvent.RemoveHighlightByArticle(it)) },
            )

            attachedGifs(
                attachedGifs = state.attachedGifs,
                eventPublisher = eventPublisher,
            )

            noteEditorBottomItems(
                attachments = state.attachments,
                extraSpacing = extraSpacing,
                onDiscardAttachment = { eventPublisher(UiEvent.DiscardNoteAttachment(it)) },
                onRetryUpload = { eventPublisher(UiEvent.RetryUpload(it)) },
            )
        }

        NoteEditorFooter(
            Modifier
                .background(color = AppTheme.colorScheme.surface)
                .navigationBarsPadding()
                .onSizeChanged { footerHeight = it.height },
            state = state,
            eventPublisher = eventPublisher,
            onGifClick = onGifClick,
            onEmojiClick = emojiPanel.onToggle,
            onPollToggle = { eventPublisher(UiEvent.TogglePollMode) },
        )

        if (emojiPanel.visible && emojiPanel.viewModel != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // Same placement as the GIF panel below, for the same reasons.
                    .padding(end = 12.dp, start = 12.dp, bottom = with(density) { footerHeight.toDp() } + 8.dp)
                    .widthIn(max = 420.dp),
            ) {
                EmojiPickerInlineContent(
                    viewModel = emojiPanel.viewModel,
                    onDismiss = emojiPanel.onDismiss,
                    onUnicodeEmojiSelected = emojiPanel.onUnicodeEmojiSelected,
                    onCustomEmojiSelected = emojiPanel.onCustomEmojiSelected,
                    onManagePacks = emojiPanel.onManagePacks,
                )
            }
        }

        if (showGifPicker && gifPickerViewModel != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 12.dp,
                        // NoteEditorBox already consumes the IME inset via
                        // imePadding on its parent. Adding WindowInsets.ime
                        // here moved the popup a second time, underneath the
                        // top app bar as soon as the keyboard appeared.
                        bottom = with(density) { footerHeight.toDp() } + 8.dp,
                    )
                    .widthIn(max = 420.dp),
            ) {
                GifPickerInlineContent(
                    viewModel = gifPickerViewModel,
                    onDismiss = onGifDismiss,
                    onGifSelected = onGifSelected,
                )
            }
        }
    }
}

@ExperimentalMaterial3Api
private fun LazyListScope.referencedEventsAndConversationAsReplyTo(
    modifier: Modifier = Modifier,
    referencedArticle: FeedArticleUi?,
    referencedHighlight: HighlightUi?,
    conversation: List<FeedPostUi> = emptyList(),
) {
    if (referencedHighlight != null) {
        item(
            key = referencedHighlight.highlightId,
            contentType = "MentionedHighlight",
        ) {
            ReferencedHighlight(
                modifier = modifier,
                highlight = referencedHighlight.toReferencedHighlight(),
                isDarkTheme = isAppInDarkPrimalTheme(),
                onClick = {},
            )
        }
    }

    if (referencedArticle != null) {
        item(
            key = referencedArticle.eventId,
            contentType = "MentionedArticle",
        ) {
            Column {
                FeedArticleListItem(
                    data = referencedArticle,
                    modifier = modifier,
                    enabledDropdownMenu = false,
                )
                PrimalDivider()
            }
        }
    }

    if (conversation.isNotEmpty()) {
        items(
            items = conversation,
            key = { it.postId },
        ) {
            ReplyToNote(
                replyToNote = it,
                connectionLineColor = AppTheme.colorScheme.outline,
            )
        }
    }
}

internal const val ELLIPSIZE_URI_CHAR_COUNT = 16

@OptIn(ExperimentalMaterial3Api::class)
fun LazyListScope.nostrUris(
    onRetryUriClick: (NoteEditorContract.ReferencedUri<*>) -> Unit,
    onRemoveUriClick: (Int) -> Unit,
    onRemoveHighlight: (String) -> Unit,
    nostrUris: List<NoteEditorContract.ReferencedUri<*>>,
    noteCallbacks: NoteCallbacks,
) {
    items(
        count = nostrUris.size,
        contentType = { "ReferencedUri" },
    ) { uriIndex ->
        val uri = nostrUris[uriIndex]
        Box(
            modifier = Modifier
                .padding(start = 68.dp, end = 16.dp, bottom = 8.dp),
        ) {
            if (uri.loading) {
                Box(modifier = Modifier.height(100.dp)) {
                    PrimalLoadingSpinner(size = 48.dp)
                }
            } else if (uri.data != null) {
                when (uri) {
                    is NoteEditorContract.ReferencedUri.Article -> {
                        uri.data?.let { article ->
                            ReferencedArticleCard(
                                data = article,
                                hasBorder = true,
                            )
                        }
                    }

                    is NoteEditorContract.ReferencedUri.Note -> {
                        uri.data?.let { note ->
                            ReferencedNoteCard(
                                data = note,
                                noteCallbacks = noteCallbacks,
                                couldAutoPlay = true,
                                hasBorder = true,
                            )
                        }
                    }

                    is NoteEditorContract.ReferencedUri.LightningInvoice -> {
                        NoteLightningInvoice(invoice = uri.data)
                    }

                    is NoteEditorContract.ReferencedUri.Highlight -> {
                        uri.data?.let {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                ReferencedHighlight(
                                    highlight = uri.data.toReferencedHighlight(),
                                    isDarkTheme = isAppInDarkPrimalTheme(),
                                    onClick = {},
                                )
                            }
                        }
                    }
                }
            } else {
                NoteUnknownEvent(
                    altDescription = stringResource(
                        id = R.string.note_editor_unable_to_locate_event,
                        "${uri.uri.take(ELLIPSIZE_URI_CHAR_COUNT)}...${uri.uri.takeLast(ELLIPSIZE_URI_CHAR_COUNT)}",
                    ),
                    onClick = { onRetryUriClick(uri) },
                )
            }

            if (uri !is NoteEditorContract.ReferencedUri.Highlight) {
                DismissUriFloatingButton(
                    onRemoveUriClick = onRemoveUriClick,
                    uriIndex = uriIndex,
                    uri = uri,
                    onRemoveHighlight = onRemoveHighlight,
                )
            }
        }
    }
}

@Composable
private fun BoxScope.DismissUriFloatingButton(
    onRemoveUriClick: (Int) -> Unit,
    uriIndex: Int,
    uri: NoteEditorContract.ReferencedUri<*>,
    onRemoveHighlight: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .padding(top = 8.dp, end = 8.dp)
            .align(Alignment.TopEnd)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(4.dp),
    ) {
        IconButton(
            modifier = Modifier.size(24.dp),
            onClick = {
                onRemoveUriClick(uriIndex)

                if (uri is NoteEditorContract.ReferencedUri.Article) {
                    onRemoveHighlight(uri.naddr.asATagValue())
                }
            },
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = null,
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun NoteEditor(
    state: NoteEditorContract.UiState,
    replyingToPaddingTop: Dp,
    outlineColor: Color,
    onReplyNoteHeightChanged: (Int) -> Unit,
    onReplyToNoticeHeightChanged: (Int) -> Unit,
    eventPublisher: (UiEvent) -> Unit,
    onShowAccountSwitcher: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusRequester) {
        awaitFrame()
        focusRequester.requestFocus()
    }

    Column {
        if (state.isReply && state.replyToNote != null && !state.isQuoting) {
            ReplyingToText(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = replyingToPaddingTop, start = avatarsColumnWidthDp, end = 16.dp)
                    .onSizeChanged { onReplyToNoticeHeightChanged(it.height) },
                replyToUsername = state.replyToNote.authorHandle,
            )
        }

        NoteEditorInputArea(
            state = state,
            focusRequester = focusRequester,
            outlineColor = outlineColor,
            onReplyNoteHeightChanged = onReplyNoteHeightChanged,
            eventPublisher = eventPublisher,
            onShowAccountSwitcher = onShowAccountSwitcher,
        )
    }
}

@Composable
private fun NoteEditorInputArea(
    state: NoteEditorContract.UiState,
    focusRequester: FocusRequester,
    outlineColor: Color,
    onReplyNoteHeightChanged: (Int) -> Unit,
    eventPublisher: (UiEvent) -> Unit,
    onShowAccountSwitcher: () -> Unit,
) {
    val notePlaceholder = remember { NOTE_PLACEHOLDER_PHRASES.random() }
    Row {
        UniversalAvatarThumbnail(
            modifier = Modifier
                .drawWithCache {
                    onDrawBehind {
                        if (state.isReply && !state.isQuoting) {
                            drawLine(
                                color = outlineColor,
                                start = Offset(
                                    x = connectionLineOffsetXDp.toPx(),
                                    y = (-32).dp.toPx(),
                                ),
                                end = Offset(
                                    x = connectionLineOffsetXDp.toPx(),
                                    y = size.height / 2,
                                ),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Square,
                            )
                        }
                    }
                }
                .padding(start = 16.dp, top = 8.dp),
            avatarSize = avatarSizeDp,
            avatarCdnImage = state.selectedAccount?.avatarCdnImage,
            avatarBlossoms = state.selectedAccount?.avatarBlossoms ?: emptyList(),
            onClick = if (state.attachments.isEmpty()) {
                { onShowAccountSwitcher() }
            } else {
                null
            },
        )

        NoteOutlinedTextField(
            modifier = Modifier
                .offset(x = (-8).dp)
                .fillMaxWidth()
                .wrapContentHeight()
                .focusRequester(focusRequester)
                .onSizeChanged { onReplyNoteHeightChanged(it.height) },
            value = state.content,
            onValueChange = {
                val charsDelta = it.text.length - state.content.text.length
                if (charsDelta > 1) {
                    eventPublisher(UiEvent.PasteContent(content = it))
                } else {
                    eventPublisher(UiEvent.UpdateContent(content = it))
                }
            },
            taggedUsers = state.taggedUsers,
            enabled = !state.publishing,
            placeholder = {
                Text(
                    text = if (state.pollState != null) {
                        stringResource(id = R.string.poll_editor_question_placeholder)
                    } else {
                        notePlaceholder
                    },
                    color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                    style = AppTheme.typography.bodyMedium,
                )
            },
            textStyle = AppTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
            colors = PrimalDefaults.transparentOutlinedTextFieldColors(),
            onUserTaggingModeChanged = { eventPublisher(UiEvent.ToggleSearchUsers(enabled = it)) },
            onUserTagSearch = { eventPublisher(UiEvent.SearchUsers(query = it)) },
        )
    }
}

@Composable
private fun NoteEditorFooter(
    modifier: Modifier,
    state: NoteEditorContract.UiState,
    eventPublisher: (UiEvent) -> Unit,
    onGifClick: () -> Unit,
    onEmojiClick: () -> Unit,
    onPollToggle: () -> Unit,
) {
    val isPollMode = state.pollState != null
    Column(modifier = modifier) {
        HorizontalDivider(color = AppTheme.extraColorScheme.surfaceVariantAlt1)

        if (state.userTaggingState.isUserTaggingActive && !state.privateReplyRecipientPickerVisible) {
            NoteTagUserLazyColumn(
                modifier = Modifier.heightIn(min = 0.dp, max = 288.dp),
                content = state.content,
                taggedUsers = state.taggedUsers,
                users = if (state.userTaggingState.userTaggingQuery.isNullOrEmpty()) {
                    state.userTaggingState.recommendedUsers
                } else {
                    state.userTaggingState.searchResults
                },
                userTaggingQuery = state.userTaggingState.userTaggingQuery ?: "",
                onUserClick = { newContent, newTaggedUsers ->
                    eventPublisher(UiEvent.UpdateContent(content = newContent))
                    eventPublisher(UiEvent.TagUser(taggedUser = newTaggedUsers.last()))
                    eventPublisher(UiEvent.ToggleSearchUsers(enabled = false))
                },
            )
        } else if (!state.isPrivateReply || state.canSendPrivateReply) {
            NoteActionRow(
                onPhotosImported = { photoUris ->
                    eventPublisher(
                        UiEvent.ImportLocalFiles(uris = photoUris),
                    )
                },
                onGifClick = onGifClick,
                onEmojiClick = onEmojiClick,
                isPollMode = isPollMode,
                onPollToggle = onPollToggle,
                showPrivateReplyAction = state.canSendPrivateReply,
                isPrivateReply = state.isPrivateReply,
                onPrivateReplyClick = {
                    eventPublisher(
                        if (state.isPrivateReply) {
                            UiEvent.ClearPrivateReplyRecipient
                        } else {
                            UiEvent.ShowPrivateReplyRecipientPicker
                        },
                    )
                },
            )
        }
    }
}

private fun LazyListScope.attachedGifs(
    attachedGifs: List<NoteEditorContract.AttachedGif>,
    eventPublisher: (UiEvent) -> Unit,
) {
    items(
        items = attachedGifs,
        key = { it.id },
        contentType = { "AttachedGif" },
    ) { attachedGif ->
        AttachedGifPreview(
            attachedGif = attachedGif,
            onRemove = { eventPublisher(UiEvent.RemoveGif(attachedGif.id)) },
        )
    }
}

private fun LazyListScope.noteEditorBottomItems(
    attachments: List<NoteAttachment>,
    extraSpacing: Dp,
    onDiscardAttachment: (UUID) -> Unit,
    onRetryUpload: (UUID) -> Unit,
) {
    item(key = "attachments") {
        NoteAttachmentsLazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .height(attachmentsHeightDp),
            attachments = attachments,
            onDiscard = onDiscardAttachment,
            onRetryUpload = onRetryUpload,
        )
    }

    item(key = "extraSpacing") {
        Spacer(modifier = Modifier.height(extraSpacing))
    }
}

@Composable
private fun AttachedGifPreview(attachedGif: NoteEditorContract.AttachedGif, onRemove: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(start = avatarsColumnWidthDp, end = contentEndPadding, bottom = 8.dp)
            .fillMaxWidth()
            .heightIn(max = 200.dp),
    ) {
        PrimalAsyncImage(
            model = attachedGif.gif.url,
            contentDescription = attachedGif.gif.contentDescription.ifBlank { null },
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppTheme.shapes.medium),
        )

        Box(
            modifier = Modifier
                .padding(top = 8.dp, end = 8.dp)
                .align(Alignment.TopEnd)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(4.dp),
        ) {
            IconButton(
                modifier = Modifier.size(24.dp),
                onClick = onRemove,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = null,
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun NoteAttachmentsLazyRow(
    modifier: Modifier,
    attachments: List<NoteAttachment>,
    onDiscard: (UUID) -> Unit,
    onRetryUpload: (UUID) -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier,
    ) {
        LazyRow(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = avatarsColumnWidthDp,
                end = contentEndPadding,
            ),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = attachments,
                key = { it.id },
            ) { attachment ->
                NoteAttachmentPreview(
                    attachment = attachment,
                    maxWidth = this@BoxWithConstraints.maxWidth - (avatarsColumnWidthDp + contentEndPadding),
                    onDiscard = onDiscard,
                    onRetryUpload = onRetryUpload,
                )
            }
        }
    }
}

/**
 * What the countdown overlay shows back to the user: the note text as typed, plus whatever media
 * is already attached, rendered the same way a published note would be. Mentions still read as
 * plain `@name` here since they are only rewritten into `nostr:` references at publish time — the
 * wording is what matters for proofreading, not the final encoding.
 */
internal fun NoteEditorContract.UiState.toPreviewNoteContentUi(): NoteContentUi {
    val attachmentUris = attachments
        .filter { it.isMediaAttachment }
        .mapIndexed { index, attachment ->
            EventUriUi(
                eventId = attachment.id.toString(),
                url = attachment.remoteUrl ?: attachment.localUri.toString(),
                type = if (attachment.isVideoAttachment) EventUriType.Video else EventUriType.Image,
                mimeType = attachment.mimeType,
                position = index,
            )
        }
    val gifUris = attachedGifs.mapIndexed { index, attached ->
        EventUriUi(
            eventId = attached.id.toString(),
            url = attached.gif.url,
            type = EventUriType.Image,
            mimeType = attached.gif.mimeType,
            position = attachmentUris.size + index,
        )
    }
    return NoteContentUi(
        noteId = "publish-preview",
        content = content.text,
        uris = attachmentUris + gifUris,
        customEmojis = availableCustomEmojis,
    )
}

@Composable
private fun ReplyToNote(replyToNote: FeedPostUi, connectionLineColor: Color) {
    Column(
        modifier = Modifier.drawWithCache {
            onDrawBehind {
                drawLine(
                    color = connectionLineColor,
                    start = Offset(
                        x = connectionLineOffsetXDp.toPx(),
                        y = connectionLineOffsetXDp.toPx(),
                    ),
                    end = Offset(
                        x = connectionLineOffsetXDp.toPx(),
                        y = size.height + 16.dp.toPx(),
                    ),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Square,
                )
            }
        },
    ) {
        FeedNoteHeader(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp,
                    top = 12.dp,
                    bottom = 8.dp,
                    end = 24.dp,
                ),
            authorDisplayName = replyToNote.authorName,
            postTimestamp = replyToNote.timestamp,
            authorAvatarCdnImage = replyToNote.authorAvatarCdnImage,
            authorInternetIdentifier = replyToNote.authorInternetIdentifier,
            authorId = replyToNote.authorId,
            onAuthorAvatarClick = {},
        )

        NoteContent(
            modifier = Modifier.padding(
                start = avatarsColumnWidthDp,
                end = 16.dp,
            ),
            data = replyToNote.toNoteContentUi(),
            expanded = true,
            onClick = {},
            onUrlClick = {},
            noteCallbacks = NoteCallbacks(),
        )
    }
}

@Composable
private fun PrivateReplyRecipientDialog(
    state: NoteEditorContract.UiState,
    onDismiss: () -> Unit,
    onRecipientSelected: (userId: String, userName: String) -> Unit,
    onSearch: (String) -> Unit,
) {
    var recipientInput by remember { mutableStateOf("") }
    val rawRecipient = recipientInput.trim().removePrefix("nostr:")
    val directRecipientId = rawRecipient
        .takeIf { it.isValidNostrPublicKey() }
        ?.let { runCatching { it.assureValidPubKeyHex() }.getOrNull() }
    val users = if (state.userTaggingState.userTaggingQuery.isNullOrBlank()) {
        state.userTaggingState.recommendedUsers
    } else {
        state.userTaggingState.searchResults
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(id = R.string.private_reply_recipient_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(id = R.string.private_reply_recipient_description),
                    color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                    style = AppTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    value = recipientInput,
                    onValueChange = {
                        recipientInput = it
                        onSearch(it)
                    },
                    singleLine = true,
                    label = { Text(text = stringResource(id = R.string.private_reply_recipient_hint)) },
                )
                if (users.isNotEmpty() && directRecipientId == null) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp),
                    ) {
                        items(items = users, key = { it.profileId }) { user ->
                            UserProfileListItem(
                                data = user,
                                onClick = { onRecipientSelected(user.profileId, user.displayName) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = directRecipientId != null,
                onClick = {
                    directRecipientId?.let {
                        onRecipientSelected(it, rawRecipient)
                    }
                },
            ) {
                Text(text = stringResource(id = R.string.private_reply_recipient_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(id = R.string.private_reply_recipient_cancel))
            }
        },
    )
}

@Composable
private fun NoteActionRow(
    onPhotosImported: (List<Uri>) -> Unit,
    onGifClick: () -> Unit,
    onEmojiClick: () -> Unit,
    isPollMode: Boolean,
    onPollToggle: () -> Unit,
    showPrivateReplyAction: Boolean,
    isPrivateReply: Boolean,
    onPrivateReplyClick: () -> Unit,
) {
    Row(
        modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
    ) {
        if (!isPrivateReply) {
            MediaPickerIconButton(
                imageVector = OutkastNavigationIcons.Gallery,
                contentDescription = stringResource(id = R.string.accessibility_import_photo_from_gallery),
                tint = AppTheme.extraColorScheme.onSurfaceVariantAlt2,
                onMediaSelected = onPhotosImported,
            )

            IconButton(onClick = onGifClick) {
                Icon(
                    imageVector = PrimalIcons.Gif,
                    contentDescription = stringResource(id = R.string.accessibility_gif_picker),
                    tint = AppTheme.extraColorScheme.onSurfaceVariantAlt2,
                )
            }

            IconButton(onClick = onEmojiClick) {
                Icon(
                    imageVector = Icons.Outlined.EmojiEmotions,
                    contentDescription = stringResource(id = R.string.accessibility_emoji_picker),
                    tint = AppTheme.extraColorScheme.onSurfaceVariantAlt2,
                )
            }

            IconButton(onClick = onPollToggle) {
                Icon(
                    imageVector = PrimalIcons.Poll,
                    contentDescription = stringResource(id = R.string.accessibility_poll_toggle),
                    tint = AppTheme.extraColorScheme.onSurfaceVariantAlt2,
                )
            }
        }

        if (showPrivateReplyAction) {
            IconButton(onClick = onPrivateReplyClick) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = stringResource(id = R.string.accessibility_private_reply),
                    tint = if (isPrivateReply) {
                        AppTheme.colorScheme.primary
                    } else {
                        AppTheme.extraColorScheme.onSurfaceVariantAlt2
                    },
                )
            }
        }

        if (isPollMode) {
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = onPollToggle) {
                Icon(
                    imageVector = PrimalIcons.Delete,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = RemovePollColor,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(id = R.string.poll_editor_remove_poll),
                    color = RemovePollColor,
                    style = AppTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val RemovePollColor = Color(0xFFFA3C3C)

private val avatarSizeDp = 42.dp
private val connectionLineOffsetXDp = 40.dp
private val attachmentsHeightDp = 160.dp
private val avatarsColumnWidthDp = avatarSizeDp + 24.dp
private val contentEndPadding = 16.dp

/**
 * What the composer's emoji panel needs from the screen around it, bundled so the deeply nested
 * editor composables take one parameter for it instead of six.
 */
private data class EmojiPanelState(
    val visible: Boolean,
    val viewModel: EmojiPickerViewModel?,
    val onToggle: () -> Unit,
    val onDismiss: () -> Unit,
    val onUnicodeEmojiSelected: (String) -> Unit,
    val onCustomEmojiSelected: (CustomEmoji) -> Unit,
    val onManagePacks: () -> Unit,
)

private fun TextFieldValue.withTextInserted(inserted: String): TextFieldValue {
    val start = selection.min
    val end = selection.max
    val before = text.substring(0, start)
    val after = text.substring(end)
    return copy(
        text = before + inserted + after,
        selection = TextRange(start + inserted.length),
    )
}

/**
 * Writes `:shortcode:` where the cursor is (replacing any selection), with a space on either side
 * when the neighbouring text would otherwise run into it — a shortcode glued to a word is still
 * drawn, but reads badly as text in clients that do not support NIP-30.
 */
private fun TextFieldValue.withShortcodeInserted(shortcode: String): TextFieldValue {
    val start = selection.min
    val end = selection.max
    val before = text.substring(0, start)
    val after = text.substring(end)
    val leading = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
    val trailing = if (after.firstOrNull()?.isWhitespace() == true) "" else " "
    val inserted = "$leading:$shortcode:$trailing"
    return copy(
        text = before + inserted + after,
        selection = TextRange(start + inserted.length),
    )
}
