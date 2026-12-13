package com.vivid.app.presentation.explore

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.vivid.app.data.local.dao.PostDao
import com.vivid.app.domain.repository.FollowRepository
import com.vivid.app.data.local.entity.toCachedEntity
import com.vivid.app.data.paging.ExplorePaging
import com.vivid.app.data.storage.StorageProvider
import com.vivid.app.data.paging.ExplorePostsPagingSource
import com.vivid.app.domain.repository.HashtagRepository
import com.vivid.app.presentation.feed.PostData
import com.vivid.app.util.Hashtags
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Usuario sugerido para seguir (top por followersCount, sin los ya seguidos). */
@androidx.compose.runtime.Immutable
data class WhoToFollowUser(
    val uid: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String,
    val followersCount: Long = 0L
)

/** Chip de Explorar: un hashtag real con cuántos posts recientes lo usan. */
@androidx.compose.runtime.Immutable
data class ExploreTag(
    val tag: String,
    val count: Int
)

@HiltViewModel
class ExploreViewModel @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val hashtagRepository: HashtagRepository,
    private val postDao: PostDao,
    private val exploreSession: ExploreSession,
    private val storage: StorageProvider,
    private val followRepository: FollowRepository
) : ViewModel() {

    private val _suggestions = MutableStateFlow<List<WhoToFollowUser>>(emptyList())
    val suggestions: StateFlow<List<WhoToFollowUser>> = _suggestions.asStateFlow()

    // Descartadas en esta sesión: no reaparecen al recargar sugerencias.
    private val dismissedSuggestions = mutableSetOf<String>()

    fun dismissSuggestion(uid: String) {
        dismissedSuggestions += uid
        _suggestions.value = _suggestions.value.filterNot { it.uid == uid }
    }

    /** Top cuentas por seguidores excluyendo a mí mismo, ya seguidos y (los filtra la UI) bloqueados. */
    fun loadSuggestions() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (uid.isBlank()) return
        viewModelScope.launch {
            runCatching {
                val following = firestore.collection("users").document(uid)
                    .collection("following").get()
                    .await().documents.map { it.id }.toSet()
                val docs = firestore.collection("users")
                    .orderBy("followersCount", Query.Direction.DESCENDING)
                    .limit(24)
                    .get().await().documents
                docs.filter { it.id != uid && it.id !in following && it.id !in dismissedSuggestions }
                    .take(8)
                    .map { doc ->
                        WhoToFollowUser(
                            uid = doc.id,
                            username = doc.getString("username").orEmpty(),
                            displayName = doc.getString("displayName").orEmpty(),
                            avatarUrl = doc.getString("avatarUrl")
                                ?: doc.getString("userAvatar").orEmpty(),
                            followersCount = doc.getLong("followersCount") ?: 0L
                        )
                    }
            }.onSuccess { _suggestions.value = it }
        }
    }

    fun toggleFollowSuggestion(user: WhoToFollowUser) {
        viewModelScope.launch {
            runCatching { followRepository.toggleFollow(user.uid) }
            loadSuggestions()
        }
    }

    private val _selectedTag = MutableStateFlow(ExplorePaging.ALL_TAG)
    val selectedTag: StateFlow<String> = _selectedTag.asStateFlow()

    private val blockedUserIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Chips de Explorar con hashtags REALES.
     *
     * Fuente: el catálogo Room que llena [HashtagRepository.refresh]
     * (descubierto desde posts públicos recientes). Los tags por defecto
     * solo rellenan huecos, así un #tag nuevo publicado por cualquiera
     * aparece aquí por sí solo — ordenado por uso, cacheado y offline.
     */
    val tags: StateFlow<List<ExploreTag>> = hashtagRepository.observeCached()
        .map { cached ->
            val real = cached
                .sortedWith(compareByDescending<com.vivid.app.data.local.entity.HashtagEntity> { it.count }.thenBy { it.tag })
                .map { ExploreTag(it.tag, it.count) }
            val seen = real.mapTo(mutableSetOf()) { it.tag }
            val defaults = ExplorePaging.TAGS.filter { it !in seen }.map { ExploreTag(it, 0) }
            listOf(ExploreTag(ExplorePaging.ALL_TAG, 0)) + real + defaults
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // Descubrir hashtags en background. Sin red (o con error) el cache
        // anterior sigue sirviendo los chips: no es un estado de error.
        viewModelScope.launch {
            runCatching { hashtagRepository.refresh() }
        }
        // Un `#tag` tocado en el feed llega aquí aunque Explorar aún no
        // se haya abierto: el StateFlow replayea el valor pendiente.
        // Complementa `search?tag=` (restoreState a veces ignora el arg nuevo).
        exploreSession.pendingTag
            .filterNotNull()
            .onEach { tag ->
                selectTag(tag)
                exploreSession.consume()
            }
            .launchIn(viewModelScope)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val posts: Flow<PagingData<PostData>> = combine(_selectedTag, blockedUserIds) { tag, blocked ->
        tag to blocked
    }.flatMapLatest { (tag, blocked) ->
        Pager(
            config = PagingConfig(
                pageSize = ExplorePaging.POST_PAGE_SIZE,
                prefetchDistance = ExplorePaging.PREFETCH_DISTANCE,
                enablePlaceholders = false,
                initialLoadSize = ExplorePaging.POST_PAGE_SIZE
            ),
            pagingSourceFactory = {
                ExplorePostsPagingSource(
                    firestore = firestore,
                    tag = tag,
                    blockedUserIds = blocked,
                    onPostsLoaded = { page ->
                        runCatching {
                            postDao.insertPosts(page.map { it.toCachedEntity() })
                        }
                    },
                    // Re-firma en lote las previews de la página (las URLs de
                    // Firestore caducan a los 7 días): ver ExplorePaging.
                    storage = storage
                )
            }
        ).flow
    }.cachedIn(viewModelScope)

    /** Grid offline del tag activo (posts cacheados en Room). */
    private val _cachedPosts = MutableStateFlow<List<PostData>>(emptyList())
    val cachedPosts: StateFlow<List<PostData>> = _cachedPosts.asStateFlow()

    fun selectTag(tag: String) {
        val normalized = if (tag == ExplorePaging.ALL_TAG) tag else Hashtags.normalize(tag)
        if ((tag != ExplorePaging.ALL_TAG && normalized.isEmpty()) || normalized == _selectedTag.value) return
        _selectedTag.value = normalized
    }

    fun setBlockedUserIds(ids: Set<String>) {
        if (ids == blockedUserIds.value) return
        blockedUserIds.value = ids
    }

    /** Carga del cache Room el grid del tag (usado cuando Firestore falla). */
    fun loadCachedPosts(tag: String) {
        _cachedPosts.value = emptyList()
        // The mixed feed cache does not prove that posts are still public.
        if (tag == ExplorePaging.ALL_TAG) return
        viewModelScope.launch {
            val cached = runCatching { hashtagRepository.cachedPostsForTag(tag) }.getOrDefault(emptyList())
            if (_selectedTag.value == tag) _cachedPosts.value = cached
        }
    }
}
