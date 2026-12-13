package com.vivid.app.presentation.explore

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.vivid.app.R
import com.vivid.app.data.paging.ExplorePaging
import com.vivid.app.presentation.common.BlockedUsersViewModel
import com.vivid.app.presentation.feed.PostData
import com.vivid.app.presentation.search.SearchHistory
import com.vivid.app.presentation.search.SearchTagResult
import com.vivid.app.presentation.search.SearchUser
import com.vivid.app.presentation.search.SearchViewModel
import com.vivid.app.presentation.search.SmartSearchPanel
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividMaterialShapes
import com.vivid.app.theme.VividMotion
import com.vivid.app.theme.VividSpace
import com.vivid.app.ui.components.VividAsyncImage
import com.vivid.app.ui.components.VividErrorState
import com.vivid.app.ui.components.VividOfflineBanner
import com.vivid.app.ui.components.VividOfflineBannerHost
import com.vivid.app.ui.components.VividPullToRefreshBox
import com.vivid.app.ui.components.VividSearchBar
import com.vivid.app.ui.components.VividSkeletonGrid
import com.vivid.app.ui.components.rememberVividMorph
import com.vivid.app.ui.haptics.rememberVividHaptics
import com.vivid.app.ui.motion.VividSharedKeys
import com.vivid.app.util.Hashtags

private const val TABLET_MIN_WIDTH_DP = 600

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreScreen(
    onPostClick: (String) -> Unit = {},
    onProfileClick: (String) -> Unit = {},
    /** Abrir chat con la persona encontrada (botón Mensaje de la fila). */
    onMessageUser: (SearchUser) -> Unit = {},
    /** Tag preseleccionado al llegar desde un hashtag tocado en un post. */
    initialTag: String = "",
    exploreViewModel: ExploreViewModel = hiltViewModel(),
    searchViewModel: SearchViewModel = hiltViewModel(),
    blockedUsersViewModel: BlockedUsersViewModel = hiltViewModel()
) {
    val blockedUsersState by blockedUsersViewModel.state.collectAsState()
    val selectedTag by exploreViewModel.selectedTag.collectAsState()
    val exploreTags by exploreViewModel.tags.collectAsState()
    val cachedTagPosts by exploreViewModel.cachedPosts.collectAsState()
    val searchQuery by searchViewModel.query.collectAsState()
    val history by searchViewModel.history.collectAsState()
    val searchState by searchViewModel.uiState.collectAsState()

    LaunchedEffect(initialTag) {
        if (initialTag.isNotBlank()) exploreViewModel.selectTag(initialTag)
    }

    LaunchedEffect(selectedTag) {
        exploreViewModel.loadCachedPosts(selectedTag)
    }

    LaunchedEffect(blockedUsersState.userIds, blockedUsersState.isLoaded) {
        if (blockedUsersState.isLoaded) {
            exploreViewModel.setBlockedUserIds(blockedUsersState.userIds)
            searchViewModel.setBlockedUserIds(blockedUsersState.userIds)
        }
    }

    val haptics = rememberVividHaptics()
    val posts = exploreViewModel.posts.collectAsLazyPagingItems()
    val tagQuery = Hashtags.parseQuery(searchQuery)
    val isTablet = LocalConfiguration.current.screenWidthDp >= TABLET_MIN_WIDTH_DP
    var searchExpanded by rememberSaveable { mutableStateOf(false) }

    fun collapseSearch() {
        searchExpanded = false
    }

    fun applyQuery(raw: String) {
        val tag = Hashtags.parseQuery(raw)
        if (tag != null) {
            haptics.tick()
            searchViewModel.setQuery("")
            if (tag != ExplorePaging.ALL_TAG) searchViewModel.recordSearch(Hashtags.display(tag))
            exploreViewModel.selectTag(tag)
            collapseSearch()
            return
        }
        searchViewModel.setQuery(raw)
        searchViewModel.recordSearch(raw)
        searchExpanded = true
    }

    fun applyTag(tag: String) {
        haptics.tick()
        searchViewModel.setQuery("")
        if (tag != ExplorePaging.ALL_TAG) searchViewModel.recordSearch(Hashtags.display(tag))
        exploreViewModel.selectTag(tag)
        collapseSearch()
    }

    Scaffold { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            VividOfflineBannerHost()

            VividSearchBar(
                query = searchQuery,
                onQueryChange = searchViewModel::setQuery,
                onSearch = { raw ->
                    val tag = Hashtags.parseQuery(raw) ?: tagQuery
                    if (tag != null) {
                        applyTag(tag)
                    } else {
                        if (SearchHistory.canRecord(raw)) {
                            searchViewModel.recordSearch(raw)
                        }
                        searchExpanded = true
                    }
                },
                expanded = searchExpanded,
                onExpandedChange = { next ->
                    searchExpanded = next
                    if (!next) searchViewModel.setQuery("")
                },
                docked = isTablet,
                placeholder = stringResource(R.string.search_people_or_tags)
            ) {
                SmartSearchPanel(
                    state = searchState,
                    history = history,
                    trending = exploreTags.filter { it.tag != ExplorePaging.ALL_TAG }.map { SearchTagResult(it.tag, it.count) },
                    onTabChange = searchViewModel::setTab,
                    onRecentClick = { raw ->
                        haptics.tick()
                        applyQuery(raw)
                    },
                    onRecentRemove = searchViewModel::removeHistory,
                    onClearHistory = searchViewModel::clearHistory,
                    onTagClick = ::applyTag,
                    onUserClick = { user ->
                        haptics.tick()
                        searchViewModel.recordSearch(searchQuery)
                        onProfileClick(user.uid)
                    },
                    onUserMessage = { user ->
                        haptics.tick()
                        onMessageUser(user)
                    },
                    onPostClick = { postId ->
                        haptics.tick()
                        searchViewModel.recordSearch(searchQuery)
                        onPostClick(postId)
                    },
                    onRetry = searchViewModel::retry
                )
            }

            val suggestions by exploreViewModel.suggestions.collectAsState()
            LaunchedEffect(Unit) {
                exploreViewModel.loadSuggestions()
            }

            if (!searchExpanded || isTablet) {
                ExploreBrowseContent(
                    selectedTag = selectedTag,
                    tags = exploreTags,
                    cachedPosts = cachedTagPosts,
                    posts = posts,
                    suggestions = suggestions,
                    onSuggestionFollow = { exploreViewModel.toggleFollowSuggestion(it) },
                    onSuggestionDismiss = { exploreViewModel.dismissSuggestion(it) },
                    onSuggestionProfile = onProfileClick,
                    onSelectTag = { tag ->
                        if (tag != selectedTag) haptics.tick()
                        exploreViewModel.selectTag(tag)
                    },
                    onPostClick = { postId ->
                        haptics.tick()
                        onPostClick(postId)
                    }
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.ExploreBrowseContent(
    selectedTag: String,
    tags: List<ExploreTag>,
    cachedPosts: List<PostData>,
    posts: LazyPagingItems<PostData>,
    suggestions: List<WhoToFollowUser> = emptyList(),
    onSuggestionFollow: (WhoToFollowUser) -> Unit = {},
    onSuggestionDismiss: (String) -> Unit = {},
    onSuggestionProfile: (String) -> Unit = {},
    onSelectTag: (String) -> Unit,
    onPostClick: (String) -> Unit
) {
    val chipTags = remember(tags, selectedTag) {
        if (tags.any { it.tag == selectedTag }) tags
        else listOf(ExploreTag(selectedTag, 0)) + tags
    }
    val chipListState = rememberLazyListState()
    LaunchedEffect(selectedTag, chipTags) {
        val index = chipTags.indexOfFirst { it.tag == selectedTag }
        if (index >= 0) {
            runCatching { chipListState.animateScrollToItem(index) }
        }
    }

    LazyRow(
        state = chipListState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = VividSpace.s, vertical = VividSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)
    ) {
        items(chipTags, key = { it.tag }) { tagItem ->
            ExploreTagChip(
                tag = tagItem.tag,
                selected = selectedTag == tagItem.tag,
                count = tagItem.count,
                onClick = { onSelectTag(tagItem.tag) }
            )
        }
    }

    ExploreTopicHeader(tag = selectedTag)

    // ── A quién seguir (top por seguidores, sin seguidos aún) ──
    if (suggestions.isNotEmpty()) {
        Text(
            stringResource(R.string.explore_who_to_follow),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = VividSpace.s, vertical = VividSpace.xs)
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(VividSpace.s),
            contentPadding = PaddingValues(horizontal = VividSpace.s)
        ) {
            items(suggestions, key = { it.uid }) { user ->
                Surface(
                    shape = VividExpressiveShapes.MediumCard,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .width(150.dp)
                        .clickable { onSuggestionProfile(user.uid) }
                ) {
                    Column(
                        modifier = Modifier.padding(VividSpace.s),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(
                                onClick = { onSuggestionDismiss(user.uid) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Descartar sugerencia",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        com.vivid.app.ui.components.UserAvatar(
                            imageUrl = user.avatarUrl,
                            name = user.displayName.ifBlank { user.username },
                            size = 56.dp
                        )
                        Spacer(Modifier.height(VividSpace.xs))
                        Text(
                            user.displayName.ifBlank { user.username },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "@${user.username}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(R.string.explore_followers_count, user.followersCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(VividSpace.xs))
                        FilledTonalButton(onClick = { onSuggestionFollow(user) }) {
                            Text("Seguir")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(VividSpace.s))
    }

    val refreshing = posts.loadState.refresh is LoadState.Loading && posts.itemCount > 0
    VividPullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { posts.refresh() },
        modifier = Modifier.weight(1f).fillMaxWidth()
    ) {
        when {
            posts.loadState.refresh is LoadState.Loading && posts.itemCount == 0 -> {
                Box(modifier = Modifier.fillMaxSize().padding(VividSpace.xxs)) {
                    VividSkeletonGrid(columns = 3, count = 18)
                }
            }
            posts.loadState.refresh is LoadState.Error && posts.itemCount == 0 -> {
                if (cachedPosts.isNotEmpty()) {
                    VividOfflineBanner(message = stringResource(R.string.explore_offline_cached))
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(VividSpace.xxs),
                        horizontalArrangement = Arrangement.spacedBy(VividSpace.xxs),
                        verticalItemSpacing = VividSpace.xxs
                    ) {
                        itemsIndexed(cachedPosts, key = { _, post -> post.id }) { index, post ->
                            ExplorePostCard(
                                post = post,
                                aspect = exploreCellAspectRatio(index),
                                onClick = { onPostClick(post.id) }
                            )
                        }
                    }
                } else {
                    val err = posts.loadState.refresh as LoadState.Error
                    VividErrorState(
                        message = err.error.localizedMessage ?: stringResource(R.string.explore_error),
                        onRetry = { posts.retry() }
                    )
                }
            }
            posts.itemCount == 0 -> {
                ExploreEmptyTagState(
                    selectedTag = selectedTag,
                    onSelectTag = onSelectTag
                )
            }
            else -> {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(VividSpace.xxs),
                    horizontalArrangement = Arrangement.spacedBy(VividSpace.xxs),
                    verticalItemSpacing = VividSpace.xxs
                ) {
                    items(
                        count = posts.itemCount,
                        key = posts.itemKey { it.id }
                    ) { index ->
                        val post = posts[index] ?: return@items
                        ExplorePostCard(
                            post = post,
                            aspect = exploreCellAspectRatio(index),
                            onClick = { onPostClick(post.id) }
                        )
                    }
                    if (posts.loadState.append is LoadState.Loading) {
                        items(3) {
                            Box(
                                modifier = Modifier.aspectRatio(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                LoadingIndicator(
                                    Modifier.size(28.dp),
                                    polygons = VividMaterialShapes.LoadingSequence
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExploreTagChip(
    tag: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int = 0
) {
    val corner by animateDpAsState(
        targetValue = if (selected) 12.dp else 20.dp,
        animationSpec = VividMotion.fastSpatial(),
        label = "exploreTagCorner"
    )
    val morphProgress by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = VividMotion.fastSpatial(),
        label = "exploreTagMorph"
    )
    val iconShape = rememberVividMorph(
        start = VividMaterialShapes.MorphResting,
        end = VividMaterialShapes.topicPolygon(tag),
        progress = morphProgress
    )
    val pair = ExploreTopics.containerPair(tag)
    val tagLabel = if (tag == ExplorePaging.ALL_TAG) stringResource(R.string.explore_all) else Hashtags.display(tag)
    val chipCd = stringResource(R.string.cd_explore_tag, tagLabel)
    val label = if (count > 0) "$tagLabel · $count" else tagLabel
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = chipCd },
        label = { Text(label) },
        shape = RoundedCornerShape(corner),
        leadingIcon = {
            Surface(
                shape = iconShape,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    pair.container
                },
                contentColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    pair.onContainer
                },
                modifier = Modifier.size(22.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        ExploreTopics.icon(tag),
                        contentDescription = null,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = pair.container,
            selectedLabelColor = pair.onContainer,
            selectedLeadingIconColor = pair.onContainer
        )
    )
}

@Composable
internal fun ExploreTopicHeader(tag: String, modifier: Modifier = Modifier) {
    val pair = ExploreTopics.containerPair(tag)
    val shape = rememberVividMorph(
        start = VividMaterialShapes.MorphResting,
        end = VividMaterialShapes.topicPolygon(tag),
        progress = 1f
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VividSpace.s, vertical = VividSpace.xs),
        shape = VividExpressiveShapes.MediumCard,
        color = pair.container,
        contentColor = pair.onContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = VividSpace.m, vertical = VividSpace.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = shape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        ExploreTopics.icon(tag),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.size(VividSpace.s))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (tag == ExplorePaging.ALL_TAG) stringResource(R.string.explore_all) else Hashtags.display(tag),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.explore_topic_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = pair.onContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExploreEmptyTagState(
    selectedTag: String,
    onSelectTag: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(VividSpace.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = VividMaterialShapes.EmptyStateContainer,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(112.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.GridView,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(48.dp)
                )
            }
        }
        Spacer(Modifier.height(VividSpace.m))
        Text(
            if (selectedTag == ExplorePaging.ALL_TAG) stringResource(R.string.explore_all_empty)
                else stringResource(R.string.explore_empty, selectedTag),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(VividSpace.xs))
        Text(
            stringResource(R.string.explore_empty_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(VividSpace.m))
        val others = (listOf(ExplorePaging.ALL_TAG) + ExplorePaging.TAGS).filter { it != selectedTag }.take(6)
        if (others.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
                verticalArrangement = Arrangement.spacedBy(VividSpace.xs)
            ) {
                others.forEach { tag ->
                    SuggestionChip(
                        onClick = { onSelectTag(tag) },
                        label = { Text(if (tag == ExplorePaging.ALL_TAG) stringResource(R.string.explore_all) else Hashtags.display(tag)) },
                        icon = {
                            Icon(
                                ExploreTopics.icon(tag),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        shape = VividExpressiveShapes.ChipUnselected
                    )
                }
            }
        }
    }
}

/**
 * Celda del mosaico de Explorar, compartida por el grid en vivo y el
 * fallback offline (mismo aspecto, misma transición compartida).
 */
@Composable
internal fun ExplorePostCard(
    post: PostData,
    aspect: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showShare by remember(post.id) { mutableStateOf(false) }
    var showVideo by remember(post.id) { mutableStateOf(false) }
    if (showShare) com.vivid.app.presentation.feed.PostShareSheet(post, onDismiss = { showShare = false })
    if (showVideo) com.vivid.app.presentation.messages.ChatReelViewer(
        post.id, onClose = { showVideo = false }, collection = "posts"
    )
    val postCd = stringResource(R.string.cd_post_by, post.username)
    val imageModel = post.imageUrl.ifBlank { post.thumbnailUrl }
    // Clave estable de caché: la URL firmada rota cada 7 días, el
    // storageKey no. Con esto Coil sirve el bitmap ya descargado aunque
    // la URL haya cambiado o caducado (sin depender de la red).
    val previewCacheKey = post.thumbnailStorageKey.ifBlank { post.storageKey }
        .ifBlank { "post-preview/${post.id}" }
    var imageFailed by remember(post.id, imageModel) { mutableStateOf(false) }
    var retryNonce by remember(post.id) { mutableStateOf(0) }
    Card(
        modifier = modifier
            .aspectRatio(aspect)
            .semantics { contentDescription = postCd }
            .clickable { if (post.isVideo) showVideo = true else onClick() },
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (imageModel.isNotBlank() && !imageFailed) {
                VividAsyncImage(
                    model = imageModel,
                    contentDescription = postCd,
                    modifier = Modifier.fillMaxSize(),
                    sharedKey = VividSharedKeys.postImage(post.id),
                    onError = { imageFailed = true },
                    // Tras un fallo, nonce nuevo => ImageRequest nueva (Coil
                    // reintenta contra la red en vez de servir el error).
                    cacheKey = if (retryNonce > 0) "$previewCacheKey/retry$retryNonce" else previewCacheKey
                )
            } else if (imageModel.isNotBlank()) {
                com.vivid.app.ui.components.VividMediaError(
                    modifier = Modifier.fillMaxSize(),
                    onRetry = { imageFailed = false; retryNonce++ }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (post.isTextPost) Modifier.background(com.vivid.app.presentation.feed.TextPostStyles.brush(post.textStyle)) else Modifier),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        Hashtags.display(post.caption.take(12).trim()).ifBlank {
                            post.caption.take(10)
                        },
                        style = if (post.isTextPost) {
                            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        } else {
                            MaterialTheme.typography.bodySmall
                        },
                        color = if (post.isTextPost) androidx.compose.ui.graphics.Color.White
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(VividSpace.xs)
                    )
                }
            }
            FilledTonalIconButton(
                onClick = { showShare = true },
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(48.dp)
            ) { Icon(Icons.Default.Share, stringResource(R.string.content_share_title)) }
            if (post.isVideo) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(VividSpace.xs)
                        .size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.cd_explore_video),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Alias de preview: tile cuadrado del mosaico. */
@Composable
internal fun ExplorePostTile(
    post: PostData,
    featured: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) = ExplorePostCard(
    post = post,
    aspect = if (featured) 0.75f else 1f,
    onClick = onClick,
    modifier = modifier.fillMaxWidth()
)

/**
 * Ritmo del mosaico de Explore:
 *   - índices ≡ 2 y 7 (módulo 10): retrato 3:4 → 0.75
 *   - índice ≡ 5 (módulo 10): paisaje 4:3 → 1.33
 *   - resto: cuadrado 1:1
 */
private fun exploreCellAspectRatio(index: Int): Float = when (index % 10) {
    2, 7 -> 0.75f
    5 -> 1.33f
    else -> 1f
}
