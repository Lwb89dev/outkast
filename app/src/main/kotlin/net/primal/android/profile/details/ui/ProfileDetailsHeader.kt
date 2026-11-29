package net.primal.android.profile.details.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.librenostr.android.R
import java.text.NumberFormat
import kotlinx.coroutines.launch
import net.primal.android.core.activity.LocalZappingState
import net.primal.android.core.compose.AvatarOverlap
import net.primal.android.core.compose.AvatarThumbnailsRow
import net.primal.android.core.compose.IconText
import net.primal.android.core.compose.NostrUserText
import net.primal.android.core.compose.PulsingListItemPlaceholder
import net.primal.android.core.compose.preview.PrimalPreview
import net.primal.android.core.compose.profile.model.ProfileDetailsUi
import net.primal.android.core.compose.profile.model.ProfileStatsUi
import net.primal.android.notes.feed.zaps.ZapBottomSheet
import net.primal.android.core.ext.openUriSafely
import net.primal.android.core.utils.formatNip05Identifier
import net.primal.android.notes.feed.note.ui.events.NoteCallbacks
import net.primal.android.profile.details.ProfileDetailsContract
import net.primal.android.profile.details.ui.model.PremiumProfileDataUi
import net.primal.android.theme.AppTheme
import net.primal.core.utils.isLightningAddress
import net.primal.domain.nostr.utils.asEllipsizedNpub

@Composable
fun ProfileHeaderDetails(
    state: ProfileDetailsContract.UiState,
    eventPublisher: (ProfileDetailsContract.UiEvent) -> Unit,
    callbacks: ProfileDetailsContract.ScreenCallbacks,
    noteCallbacks: NoteCallbacks,
    snackbarHostState: SnackbarHostState,
) {
    val uiScope = rememberCoroutineScope()
    val context = LocalContext.current
    val zappingState = LocalZappingState.current
    var showZapOptions by remember { mutableStateOf(false) }

    val zapProfileId = state.profileId
    val zapLnUrl = state.profileDetails?.lnUrlDecoded
    // The amount is chosen and confirmed first, as on a note: with a connected wallet there is no
    // other app left to ask "are you sure".
    if (showZapOptions && zapProfileId != null && zapLnUrl != null) {
        ZapBottomSheet(
            onDismissRequest = { showZapOptions = false },
            receiverName = state.profileDetails.authorDisplayName,
            zappingState = zappingState,
            onZap = { amount, description ->
                eventPublisher(
                    ProfileDetailsContract.UiEvent.ZapProfile(
                        profileId = zapProfileId,
                        profileLnUrlDecoded = zapLnUrl,
                        zapAmount = amount.toULong(),
                        zapDescription = description,
                    ),
                )
            },
        )
    }

    fun onUnableToZapProfile() {
        uiScope.launch {
            snackbarHostState.showSnackbar(
                message = context.getString(
                    R.string.wallet_send_payment_error_nostr_user_without_lightning_address,
                    state.profileDetails?.authorDisplayName
                        ?: context.getString(R.string.wallet_send_payment_this_user_chunk),
                ),
                duration = SnackbarDuration.Short,
            )
        }
    }

    ProfileHeaderDetails(
        state = state,
        eventPublisher = eventPublisher,
        onEditProfileClick = callbacks.onEditProfileClick,
        onMessageClick = { state.profileId?.let { callbacks.onMessageClick(state.profileId) } },
        onZapProfileClick = {
            val profileId = state.profileId
            val profileLud16 = state.profileDetails?.lightningAddress
            val profileLnUrlDecoded = state.profileDetails?.lnUrlDecoded
            if (profileId != null && profileLnUrlDecoded != null && profileLud16?.isLightningAddress() == true) {
                showZapOptions = true
            } else {
                onUnableToZapProfile()
            }
        },
        onFollow = {
            state.profileId?.let {
                eventPublisher(ProfileDetailsContract.UiEvent.FollowAction(profileId = it))
            }
        },
        onUnfollow = {
            state.profileId?.let {
                eventPublisher(ProfileDetailsContract.UiEvent.UnfollowAction(profileId = it))
            }
        },
        onDrawerQrCodeClick = { state.profileId?.let { callbacks.onDrawerQrCodeClick(it) } },
        onProfileClick = { noteCallbacks.onProfileClick?.invoke(it) },
        onHashtagClick = { noteCallbacks.onHashtagClick?.invoke(it) },
        onSwitchAccountClick = callbacks.onSwitchAccountClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongMethod")
@Composable
private fun ProfileHeaderDetails(
    state: ProfileDetailsContract.UiState,
    eventPublisher: (ProfileDetailsContract.UiEvent) -> Unit,
    onEditProfileClick: () -> Unit,
    onDrawerQrCodeClick: () -> Unit,
    onZapProfileClick: () -> Unit,
    onMessageClick: () -> Unit,
    onFollow: () -> Unit,
    onUnfollow: () -> Unit,
    onProfileClick: (String) -> Unit,
    onHashtagClick: (String) -> Unit,
    onSwitchAccountClick: () -> Unit = {},
) {
    val localUriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(color = AppTheme.colorScheme.surfaceVariant),
    ) {
        ProfileActions(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .height(56.dp)
                .padding(horizontal = 14.dp)
                .padding(top = 14.dp)
                .background(AppTheme.colorScheme.surfaceVariant),
            isFollowed = state.isProfileFollowed,
            isActiveUser = state.isActiveUser == true,
            onEditProfileClick = onEditProfileClick,
            onMessageClick = onMessageClick,
            onZapProfileClick = onZapProfileClick,
            onDrawerQrCodeClick = onDrawerQrCodeClick,
            onFollow = onFollow,
            onUnfollow = onUnfollow,
            dropdownMenu = { expanded, onDismiss ->
                state.profileId?.let { profileId ->
                    ProfileDropdownMenu(
                        profileId = profileId,
                        profileName = state.resolveProfileName(),
                        isActiveUser = state.isActiveUser == true,
                        isProfileMuted = state.isProfileMuted,
                        isProfileFeedInActiveUserFeeds = state.isProfileFeedInActiveUserFeeds,
                        expanded = expanded,
                        onDismissRequest = onDismiss,
                        onZapClick = onZapProfileClick,
                        onMessageClick = onMessageClick,
                        eventPublisher = eventPublisher,
                        offset = DpOffset(x = 0.dp, y = 8.dp),
                    )
                }
            },
        )

        state.profileId?.let { profileId ->
            UserDisplayName(
                profileId = profileId,
                displayName = state.profileDetails?.authorDisplayName ?: profileId.asEllipsizedNpub(),
                internetIdentifier = state.profileDetails?.internetIdentifier,
                onSwitchAccountClick = if (state.isActiveUser == true) onSwitchAccountClick else null,
            )
        }

        if (state.profileDetails?.internetIdentifier?.isNotEmpty() == true) {
            UserInternetIdentifier(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                internetIdentifier = state.profileDetails.internetIdentifier,
            )
        }

        if (state.profileDetails?.about?.isNotEmpty() == true) {
            ProfileAboutSection(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                about = state.profileDetails.about,
                aboutUris = state.profileDetails.aboutUris,
                aboutHashtags = state.profileDetails.aboutHashtags,
                referencedUsers = state.referencedProfilesData,
                onProfileClick = onProfileClick,
                onHashtagClick = onHashtagClick,
                onUrlClick = { localUriHandler.openUriSafely(it) },
            )
        }

        if (state.profileDetails?.website?.isNotEmpty() == true) {
            UserWebsiteText(
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .padding(bottom = 2.dp),
                website = state.profileDetails.website,
                onClick = { localUriHandler.openUriSafely(state.profileDetails.website) },
            )
        }

        state.profileStats?.followersCount?.let { count ->
            val locale = LocalConfiguration.current.locales[0]
            val formattedCount = remember(count, locale) { NumberFormat.getIntegerInstance(locale).format(count) }
            val label = stringResource(R.string.profile_followers_stat)
            Text(
                text = "$formattedCount $label",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                style = AppTheme.typography.bodyMedium,
            )
        }

        AnimatedVisibility(
            visible = state.isResolvingFollowedBy || state.userFollowedByProfiles.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            if (state.userFollowedByProfiles.isNotEmpty()) {
                UserFollowedByIndicator(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    profiles = state.userFollowedByProfiles,
                    onProfileClick = onProfileClick,
                )
            } else {
                UserFollowedByIndicatorPlaceholder(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun UserFollowedByIndicator(
    modifier: Modifier,
    profiles: List<ProfileDetailsUi>,
    onProfileClick: (String) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        AvatarThumbnailsRow(
            avatarBorderColor = AppTheme.colorScheme.background,
            avatarCdnImages = profiles.map { it.avatarCdnImage },
            onClick = {
                onProfileClick(profiles[it].pubkey)
            },
            avatarOverlap = AvatarOverlap.Start,
            avatarBorderSize = 1.dp,
            avatarSize = 36.dp,
            maxAvatarsToShow = FOLLOWED_BY_AVATAR_COUNT,
            displayAvatarOverflowIndicator = false,
        )
        // The profiles listed here are the ones this profile FOLLOWS and the signed-in user follows
        // as well: ProfileRepositoryImpl.fetchUserProfileFollowedBy intersects the two kind-3
        // follow lists. The label used to read "Followed by", which says the opposite (these
        // people following the profile), so it is "Following" now. The repository function and
        // the state field keep the old name because they mirror Primal's USER_PROFILE_FOLLOWED_BY
        // cache-server verb; only what the user reads had to change.
        val text =
            stringResource(id = R.string.profile_following_label) + " " + profiles.joinToString { it.userDisplayName }
        Text(
            text = text,
            maxLines = 2,
            color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
            overflow = TextOverflow.Ellipsis,
            style = AppTheme.typography.bodySmall.copy(lineHeight = 16.sp),
        )
    }
}

@Composable
private fun UserFollowedByIndicatorPlaceholder(modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        val avatarSize = 36.dp
        val avatarSpacing = avatarSize * (1f - FOLLOWED_BY_AVATAR_OVERLAP)
        Box(
            modifier = Modifier.size(
                width = avatarSpacing * (FOLLOWED_BY_AVATAR_COUNT - 1) + avatarSize,
                height = avatarSize,
            ),
        ) {
            for (index in FOLLOWED_BY_AVATAR_COUNT - 1 downTo 0) {
                Box(
                    modifier = Modifier
                        .padding(start = avatarSpacing * index)
                        .size(avatarSize)
                        .border(
                            width = 1.dp,
                            color = AppTheme.colorScheme.background,
                            shape = CircleShape,
                        ),
                ) {
                    PulsingListItemPlaceholder(
                        height = avatarSize,
                        width = avatarSize,
                        shape = CircleShape,
                    )
                }
            }
        }
        PulsingListItemPlaceholder(
            modifier = Modifier.weight(1f),
            height = 32.dp,
            shape = AppTheme.shapes.small,
        )
    }
}

private const val FOLLOWED_BY_AVATAR_COUNT = 5
private const val FOLLOWED_BY_AVATAR_OVERLAP = 0.25f

@Composable
private fun UserDisplayName(
    modifier: Modifier = Modifier,
    profileId: String,
    displayName: String,
    internetIdentifier: String?,
    onSwitchAccountClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .then(
                if (onSwitchAccountClick != null) {
                    Modifier.clickable(onClick = onSwitchAccountClick)
                } else {
                    Modifier
                },
            )
            .padding(top = 12.dp, bottom = 3.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NostrUserText(
            modifier = Modifier
                .weight(1f, fill = false)
                .padding(start = 14.dp, end = 6.dp),
            displayName = displayName,
            internetIdentifier = internetIdentifier,
            internetIdentifierBadgeSize = 21.dp,
            autoResizeToFit = true,
            internetIdentifierBadgeAlign = PlaceholderVerticalAlign.Center,
            style = AppTheme.typography.titleLarge.copy(
                fontSize = 22.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
            ),
            profileId = profileId,
        )
        if (onSwitchAccountClick != null) {
            Icon(
                modifier = Modifier.size(22.dp),
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(id = R.string.account_switcher_sheet_title),
                tint = AppTheme.extraColorScheme.onSurfaceVariantAlt2,
            )
        }
    }
}


@Composable
private fun UserWebsiteText(
    modifier: Modifier = Modifier,
    website: String,
    onClick: () -> Unit,
) {
    IconText(
        modifier = modifier.clickable { onClick() },
        text = website,
        style = AppTheme.typography.bodyMedium,
        color = AppTheme.colorScheme.secondary,
    )
}

@Composable
private fun UserInternetIdentifier(modifier: Modifier = Modifier, internetIdentifier: String) {
    Text(
        modifier = modifier,
        text = internetIdentifier.formatNip05Identifier(),
        style = AppTheme.typography.bodyMedium.copy(
            lineHeight = 16.sp,
        ),
        color = AppTheme.extraColorScheme.onSurfaceVariantAlt4,
    )
}

@Preview
@Composable
private fun PreviewProfileHeaderDetails() {
    PrimalPreview(primalTheme = net.primal.android.theme.domain.PrimalTheme.OutkastLight) {
        Surface {
            ProfileHeaderDetails(
                state = ProfileDetailsContract.UiState(
                    profileId = "88cc134b1a65f54ef48acc1df3665063d3ea45f04eab8af4646e561c5ae99079",
                    isActiveUser = false,
                    isProfileFollowingMe = true,
                    profileDetails = ProfileDetailsUi(
                        pubkey = "88cc134b1a65f54ef48acc1df3665063d3ea45f04eab8af4646e561c5ae99079",
                        userDisplayName = "qauser",
                        authorDisplayName = "qauser",
                        internetIdentifier = "qa@nostrich.org",
                        about = "qauser",
                        premiumDetails = PremiumProfileDataUi(
                            primalName = "qa",
                            cohort1 = "Legend",
                            cohort2 = "2024",
                            tier = "primal-legend",
                        ),
                    ),
                    profileStats = ProfileStatsUi(
                        followingCount = 11,
                        followersCount = 12,
                        notesCount = 13,
                        repliesCount = 14,
                    ),
                ),
                eventPublisher = {},
                onEditProfileClick = {},
                onZapProfileClick = {},
                onMessageClick = {},
                onDrawerQrCodeClick = {},
                onFollow = {},
                onUnfollow = {},
                onProfileClick = {},
                onHashtagClick = {},
            )
        }
    }
}
