package net.primal.android.emoji.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import com.librenostr.android.R
import net.primal.android.core.compose.icons.PrimalIcon as Icon
import net.primal.android.core.compose.icons.PrimalIcons
import net.primal.android.core.compose.icons.primaliconpack.Search
import net.primal.android.emoji.BuiltInEmojiPacks
import net.primal.android.emoji.model.CustomEmoji
import net.primal.android.emoji.model.EmojiPack
import net.primal.android.emoji.ui.CustomEmojiImage
import net.primal.android.theme.AppTheme

private const val EMOJI_TILE_MIN_SIZE_DP = 44
private const val UNICODE_PICKER_COLUMNS = 8
private const val UNICODE_GRID_FONT_SIZE_SP = 24
private const val TAB_ICON_SIZE_DP = 16
private const val TAB_CORNER_RADIUS_DP = 12
private const val SUB_CHIP_CORNER_PERCENT = 50
private const val SEARCH_BAR_HEIGHT_DP = 42
private const val SEARCH_ICON_SIZE_DP = 18

@Composable
internal fun EmojiSearchBar(
    query: String,
    activeTab: EmojiProviderTab,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val placeholderRes = when (activeTab) {
        EmojiProviderTab.Traditional -> R.string.emoji_picker_search_traditional
        EmojiProviderTab.Outkast -> R.string.emoji_picker_search_outkast
        EmojiProviderTab.MyPacks -> R.string.emoji_picker_search_my_packs
        EmojiProviderTab.Discover -> R.string.emoji_picker_search_discover
    }
    Row(
        modifier = modifier
            .height(SEARCH_BAR_HEIGHT_DP.dp)
            .clip(AppTheme.shapes.medium)
            .background(AppTheme.extraColorScheme.surfaceVariantAlt1)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = PrimalIcons.Search,
            contentDescription = null,
            tint = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
            modifier = Modifier.size(SEARCH_ICON_SIZE_DP.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(id = placeholderRes),
                    style = AppTheme.typography.bodyMedium,
                    color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                modifier = Modifier.fillMaxWidth(),
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = AppTheme.typography.bodyMedium.copy(color = AppTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(AppTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(id = R.string.emoji_picker_clear_search),
                    tint = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                    modifier = Modifier.size(SEARCH_ICON_SIZE_DP.dp),
                )
            }
        }
    }
}

@Composable
internal fun EmojiProviderTabsRow(
    selectedTab: EmojiProviderTab,
    userPackCount: Int,
    onTabSelected: (EmojiProviderTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(EmojiProviderTab.entries, key = { it.name }) { tab ->
            EmojiProviderTabChip(
                tab = tab,
                selected = tab == selectedTab,
                userPackCount = userPackCount,
                onClick = { onTabSelected(tab) },
            )
        }
    }
}

@Composable
private fun EmojiProviderTabChip(
    tab: EmojiProviderTab,
    selected: Boolean,
    userPackCount: Int,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(TAB_CORNER_RADIUS_DP.dp)
    val containerColor = if (selected) {
        AppTheme.colorScheme.primary.copy(alpha = 0.16f)
    } else {
        AppTheme.extraColorScheme.surfaceVariantAlt1
    }
    val contentColor = if (selected) {
        AppTheme.colorScheme.primary
    } else {
        AppTheme.extraColorScheme.onSurfaceVariantAlt2
    }
    val label = when (tab) {
        EmojiProviderTab.Traditional -> stringResource(id = R.string.emoji_picker_tab_traditional)
        EmojiProviderTab.Outkast -> stringResource(id = R.string.emoji_picker_tab_outkast)
        EmojiProviderTab.MyPacks -> if (userPackCount > 0) {
            "${stringResource(id = R.string.emoji_picker_tab_my_packs)} ($userPackCount)"
        } else {
            stringResource(id = R.string.emoji_picker_tab_my_packs)
        }
        EmojiProviderTab.Discover -> stringResource(id = R.string.emoji_picker_tab_discover)
    }
    Row(
        modifier = Modifier
            .clip(shape)
            .background(containerColor)
            .then(
                if (selected) Modifier.border(1.dp, AppTheme.colorScheme.primary, shape) else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EmojiProviderTabIcon(tab = tab, tint = contentColor)
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = AppTheme.typography.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun EmojiProviderTabIcon(tab: EmojiProviderTab, tint: Color) {
    when (tab) {
        EmojiProviderTab.Traditional -> Icon(
            imageVector = Icons.Outlined.EmojiEmotions,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(TAB_ICON_SIZE_DP.dp),
        )
        EmojiProviderTab.Outkast -> {
            val mascot = BuiltInEmojiPacks.outkastFacesPack.emojis.first()
            CustomEmojiImage(
                url = mascot.url,
                shortcode = mascot.shortcode,
                modifier = Modifier.size(TAB_ICON_SIZE_DP.dp),
            )
        }
        EmojiProviderTab.MyPacks -> Icon(
            imageVector = Icons.Outlined.StarOutline,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(TAB_ICON_SIZE_DP.dp),
        )
        EmojiProviderTab.Discover -> Icon(
            imageVector = Icons.Outlined.Public,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(TAB_ICON_SIZE_DP.dp),
        )
    }
}

@Composable
internal fun EmojiSubPackChips(
    packs: List<EmojiPack>,
    selectedAddress: String?,
    onSelectAddress: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val distinctPacks = packs.distinctBy { it.address }
    if (distinctPacks.size <= 1) return
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "subpack:all") {
            SubPackChip(
                label = stringResource(id = R.string.emoji_picker_filter_all),
                selected = selectedAddress == null,
                onClick = { onSelectAddress(null) },
            )
        }
        items(distinctPacks, key = { "subpack:${it.address}" }) { pack ->
            SubPackChip(
                label = "${pack.displayTitle()} · ${pack.emojis.size}",
                selected = selectedAddress == pack.address,
                onClick = { onSelectAddress(pack.address) },
            )
        }
    }
}

@Composable
private fun SubPackChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(percent = SUB_CHIP_CORNER_PERCENT)
    val bg = if (selected) {
        AppTheme.colorScheme.secondary.copy(alpha = 0.2f)
    } else {
        AppTheme.extraColorScheme.surfaceVariantAlt1
    }
    val fg = if (selected) AppTheme.colorScheme.secondary else AppTheme.extraColorScheme.onSurfaceVariantAlt2
    Text(
        text = label,
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = AppTheme.typography.bodySmall,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun EmojiTabContent(
    state: EmojiPickerUiState,
    onUnicodeEmojiSelected: (String) -> Unit,
    onCustomEmojiSelected: (CustomEmoji) -> Unit,
    onEvent: (EmojiPickerUiEvent) -> Unit,
    onManagePacks: (() -> Unit)?,
    modifier: Modifier = Modifier,
    traditionalFooter: (@Composable () -> Unit)? = null,
) {
    when (state.selectedTab) {
        EmojiProviderTab.Traditional -> TraditionalTabContent(
            state = state,
            onUnicodeEmojiSelected = onUnicodeEmojiSelected,
            traditionalFooter = traditionalFooter,
            modifier = modifier,
        )
        EmojiProviderTab.Outkast -> CustomPacksGridContent(
            packs = state.visibleCustomPacks,
            searchQuery = state.searchQuery,
            onCustomEmojiSelected = onCustomEmojiSelected,
            modifier = modifier,
        )
        EmojiProviderTab.MyPacks -> MyPacksTabContent(
            state = state,
            onCustomEmojiSelected = onCustomEmojiSelected,
            onBrowseDiscover = { onEvent(EmojiPickerUiEvent.SelectTab(EmojiProviderTab.Discover)) },
            onManagePacks = onManagePacks,
            modifier = modifier,
        )
        EmojiProviderTab.Discover -> DiscoverTabContent(
            state = state,
            onCustomEmojiSelected = onCustomEmojiSelected,
            onRefresh = { onEvent(EmojiPickerUiEvent.RefreshDiscover) },
            onAddPack = { onEvent(EmojiPickerUiEvent.AddDiscoveredPack(it)) },
            modifier = modifier,
        )
    }
}

@Composable
private fun TraditionalTabContent(
    state: EmojiPickerUiState,
    onUnicodeEmojiSelected: (String) -> Unit,
    traditionalFooter: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    when {
        state.searchQuery.isBlank() -> Column(modifier = modifier) {
            TraditionalEmojiBrowser(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onEmojiSelected = onUnicodeEmojiSelected,
            )
            traditionalFooter?.invoke()
        }
        state.searchingUnicode && state.unicodeSearchResults.isEmpty() -> CenteredLoader(modifier = modifier)
        state.unicodeSearchResults.isEmpty() -> EmojiEmptyState(
            message = stringResource(id = R.string.emoji_picker_no_results, state.searchQuery.trim()),
            modifier = modifier,
        )
        else -> LazyVerticalGrid(
            modifier = modifier,
            columns = GridCells.Adaptive(minSize = EMOJI_TILE_MIN_SIZE_DP.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(state.unicodeSearchResults, key = { it.emoji }) { entry ->
                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onUnicodeEmojiSelected(entry.emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = entry.emoji, fontSize = UNICODE_GRID_FONT_SIZE_SP.sp)
                }
            }
        }
    }
}

@Composable
private fun TraditionalEmojiBrowser(
    onEmojiSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val currentOnEmojiSelected by rememberUpdatedState(onEmojiSelected)
    AndroidView(
        modifier = modifier,
        factory = {
            EmojiPickerView(context).apply {
                emojiGridColumns = UNICODE_PICKER_COLUMNS
                setOnEmojiPickedListener { item -> currentOnEmojiSelected(item.emoji) }
            }
        },
    )
}

@Composable
private fun MyPacksTabContent(
    state: EmojiPickerUiState,
    onCustomEmojiSelected: (CustomEmoji) -> Unit,
    onBrowseDiscover: () -> Unit,
    onManagePacks: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (state.userPacks.isEmpty()) {
        Column(
            modifier = modifier.padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(id = R.string.emoji_picker_my_packs_empty),
                style = AppTheme.typography.bodySmall,
                color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                textAlign = TextAlign.Center,
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onBrowseDiscover) {
                    Text(text = stringResource(id = R.string.emoji_picker_explore_nostr))
                }
                if (onManagePacks != null) {
                    TextButton(onClick = onManagePacks) {
                        Text(text = stringResource(id = R.string.emoji_picker_manage_packs))
                    }
                }
            }
        }
        return
    }
    CustomPacksGridContent(
        packs = state.visibleCustomPacks,
        searchQuery = state.searchQuery,
        onCustomEmojiSelected = onCustomEmojiSelected,
        modifier = modifier,
    )
}

@Composable
private fun DiscoverTabContent(
    state: EmojiPickerUiState,
    onCustomEmojiSelected: (CustomEmoji) -> Unit,
    onRefresh: () -> Unit,
    onAddPack: (EmojiPack) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                modifier = Modifier.weight(1f),
                text = stringResource(id = R.string.emoji_picker_discover_subtitle),
                style = AppTheme.typography.bodySmall,
                color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.discovering) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(id = R.string.emoji_picker_discover_refresh),
                        tint = AppTheme.extraColorScheme.onSurfaceVariantAlt2,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        when {
            state.discovering && state.discoveredPacks.isEmpty() -> CenteredLoader(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            state.visibleCustomPacks.isEmpty() -> EmojiEmptyState(
                message = if (state.searchQuery.isNotBlank()) {
                    stringResource(id = R.string.emoji_picker_no_results, state.searchQuery.trim())
                } else {
                    stringResource(id = R.string.emoji_packs_discover_empty)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            else -> CustomPacksGridContent(
                packs = state.visibleCustomPacks,
                searchQuery = state.searchQuery,
                onCustomEmojiSelected = onCustomEmojiSelected,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                packAction = { pack ->
                    DiscoverPackAction(
                        added = pack.address in state.enabledAddresses,
                        busy = pack.address in state.busyPackAddresses,
                        onAdd = { onAddPack(pack) },
                    )
                },
            )
        }
    }
}

@Composable
private fun DiscoverPackAction(
    added: Boolean,
    busy: Boolean,
    onAdd: () -> Unit,
) {
    when {
        busy -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        added -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = AppTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = stringResource(id = R.string.emoji_picker_pack_added),
                style = AppTheme.typography.bodySmall,
                color = AppTheme.colorScheme.primary,
            )
        }
        else -> Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onAdd)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = AppTheme.colorScheme.secondary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = stringResource(id = R.string.emoji_packs_add),
                style = AppTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = AppTheme.colorScheme.secondary,
            )
        }
    }
}

@Composable
private fun CustomPacksGridContent(
    packs: List<EmojiPack>,
    searchQuery: String,
    onCustomEmojiSelected: (CustomEmoji) -> Unit,
    modifier: Modifier = Modifier,
    packAction: (@Composable (EmojiPack) -> Unit)? = null,
) {
    if (packs.isEmpty()) {
        val message = if (searchQuery.isNotBlank()) {
            stringResource(id = R.string.emoji_picker_no_results, searchQuery.trim())
        } else {
            stringResource(id = R.string.emoji_picker_empty)
        }
        EmojiEmptyState(message = message, modifier = modifier)
        return
    }
    val distinctPacks = packs.distinctBy { it.address }
    LazyVerticalGrid(
        modifier = modifier,
        columns = GridCells.Adaptive(minSize = EMOJI_TILE_MIN_SIZE_DP.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        distinctPacks.forEach { pack ->
            item(
                key = "header:${pack.address}",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                PackSectionHeader(pack = pack, action = packAction)
            }
            items(
                items = pack.emojis.distinctBy { it.shortcode },
                key = { emoji -> "${pack.address}:${emoji.shortcode}" },
            ) { emoji ->
                CustomEmojiImage(
                    url = emoji.url,
                    shortcode = emoji.shortcode,
                    modifier = Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Transparent)
                        .clickable { onCustomEmojiSelected(emoji) }
                        .padding(4.dp),
                )
            }
        }
    }
}

@Composable
private fun PackSectionHeader(
    pack: EmojiPack,
    action: (@Composable (EmojiPack) -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            modifier = Modifier.weight(1f),
            text = "${pack.displayTitle()} · ${
                pluralStringResource(R.plurals.emoji_packs_emoji_count, pack.emojis.size, pack.emojis.size)
            }",
            style = AppTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = AppTheme.extraColorScheme.onSurfaceVariantAlt2,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        action?.invoke(pack)
    }
}

@Composable
private fun CenteredLoader(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun EmojiEmptyState(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = AppTheme.typography.bodySmall,
            color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
            textAlign = TextAlign.Center,
        )
    }
}
