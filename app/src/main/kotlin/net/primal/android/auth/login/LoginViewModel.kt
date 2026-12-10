package net.primal.android.auth.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.aakira.napier.Napier
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.primal.android.auth.login.LoginContract.SideEffect
import net.primal.android.auth.login.LoginContract.UiEvent
import net.primal.android.auth.login.LoginContract.UiState
import net.primal.android.auth.repository.LoginHandler
import net.primal.android.core.compose.profile.model.asProfileDetailsUi
import net.primal.android.user.domain.CredentialType
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.domain.common.exception.NetworkException
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.utils.asHexPubkeyOrNull
import net.primal.domain.nostr.utils.isValidNostrPublicKey
import net.primal.domain.profile.ProfileRepository

private const val PRIVATE_KEY_PREFIX = "nsec1"

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val dispatcherProvider: DispatcherProvider,
    private val profileRepository: ProfileRepository,
    private val loginHandler: LoginHandler,
) : ViewModel() {

    private val _state = MutableStateFlow(UiState(loading = false))
    val state = _state.asStateFlow()
    private fun setState(reducer: UiState.() -> UiState) = _state.getAndUpdate { it.reducer() }

    private val _effect: Channel<SideEffect> = Channel()
    val effect = _effect.receiveAsFlow()
    private fun setEffect(effect: SideEffect) = viewModelScope.launch { _effect.send(effect) }

    private val events: MutableSharedFlow<UiEvent> = MutableSharedFlow()
    fun setEvent(event: UiEvent) = viewModelScope.launch { events.emit(event) }

    init {
        observeEvents()
    }

    private fun observeEvents() =
        viewModelScope.launch {
            events.collect {
                when (it) {
                    is UiEvent.LoginRequestEvent ->
                        login(
                            nostrKey = it.nostrKey ?: _state.value.loginInput,
                            authorizationEvent = it.nostrEvent,
                            credentialType = it.credentialType ?: _state.value.credentialType,
                        )

                    is UiEvent.UpdateLoginInput -> changeLoginInput(
                        input = it.newInput,
                        credentialType = it.credentialType,
                    )
                    is UiEvent.LoginWithBunkerEvent -> loginWithBunker(bunkerUrl = it.bunkerUrl)
                    UiEvent.ResetLoginState -> resetLoginState()
                }
            }
        }

    @Suppress("TooGenericExceptionCaught")
    private fun login(
        nostrKey: String,
        authorizationEvent: NostrEvent?,
        credentialType: CredentialType?,
    ) = viewModelScope.launch {
        val loginType = credentialType
        // Private keys belong in a signer (Amber or a bunker), not in this screen. Accounts signed in
        // with one before that was the rule keep working.
        if (loginType == null || loginType == CredentialType.PrivateKey || nostrKey.isBlank()) {
            setState { copy(loading = false) }
            return@launch
        }

        setState { copy(loading = true, credentialType = loginType, loginInput = nostrKey) }
        try {
            loginHandler.login(
                nostrKey = nostrKey,
                credentialType = loginType,
                authorizationEvent = authorizationEvent,
            )
            setEffect(SideEffect.LoginSuccess)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Napier.w(throwable = error) { "Login failed." }
            setErrorState(error = UiState.LoginError.GenericError(error))
            if (loginType == CredentialType.ExternalSigner) {
                resetLoginState()
            }
        } finally {
            setState { copy(loading = false) }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loginWithBunker(bunkerUrl: String) =
        viewModelScope.launch {
            if (bunkerUrl.isBlank()) return@launch

            setState { copy(loading = true, credentialType = CredentialType.RemoteSigner, loginInput = bunkerUrl) }
            try {
                loginHandler.loginWithBunker(bunkerUrl = bunkerUrl)
                setEffect(SideEffect.LoginSuccess)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Napier.w(throwable = error) { "Bunker login failed." }
                setErrorState(error = UiState.LoginError.GenericError(error))
            } finally {
                setState { copy(loading = false) }
            }
        }

    private fun setErrorState(error: UiState.LoginError) {
        setState { copy(error = error) }
        viewModelScope.launch {
            delay(2.seconds)
            if (state.value.error == error) {
                setState { copy(error = null) }
            }
        }
    }

    private fun resetLoginState() {
        setState { copy(loading = false) }
        changeLoginInput(input = "")
    }

    private var loginInputJob: Job? = null

    private fun changeLoginInput(input: String, credentialType: CredentialType? = null) {
        loginInputJob?.cancel()
        if (input.startsWith(PRIVATE_KEY_PREFIX, ignoreCase = true)) {
            setState {
                copy(
                    loginInput = "",
                    privateKeyRefused = true,
                    fetchingProfileDetails = false,
                    profileDetails = null,
                    isValidKey = false,
                    credentialType = null,
                )
            }
            return
        }

        setState { copy(loginInput = input, privateKeyRefused = false) }
        loginInputJob = viewModelScope.launch {
            if (input.isValidNostrPublicKey()) {
                setState { copy(isValidKey = true, credentialType = credentialType ?: CredentialType.PublicKey) }
                fetchProfileDetails(npub = input)
            } else {
                setState {
                    copy(
                        fetchingProfileDetails = false,
                        profileDetails = null,
                        isValidKey = false,
                        credentialType = null,
                    )
                }
            }
        }
    }

    private suspend fun fetchProfileDetails(npub: String) {
        setState { copy(fetchingProfileDetails = true) }
        val profile = withContext(dispatcherProvider.io()) {
            try {
                npub.asHexPubkeyOrNull()?.let { userId ->
                    profileRepository.fetchProfile(profileId = userId)
                    profileRepository.findProfileDataOrNull(profileId = userId)
                }
            } catch (error: NetworkException) {
                Napier.w(throwable = error) { "Failed to fetch profile details for npub=$npub" }
                null
            }
        }
        setState { copy(fetchingProfileDetails = false, profileDetails = profile?.asProfileDetailsUi()) }
    }
}
