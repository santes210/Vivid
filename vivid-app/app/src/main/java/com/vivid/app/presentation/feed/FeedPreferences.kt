package com.vivid.app.presentation.feed

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

internal data class FeedPreferences(
    val hiddenPosts: Set<String> = emptySet(),
    val mutedAuthors: Set<String> = emptySet(),
    val mutedWords: Set<String> = emptySet()
) {
    fun allows(post: PostData): Boolean {
        if (post.id in hiddenPosts || post.userId in mutedAuthors) return false
        if (mutedWords.isEmpty()) return true
        val caption = post.caption.lowercase()
        val tags = post.hashtags.joinToString(" ").lowercase()
        return mutedWords.none { word -> word in caption || word in tags }
    }
}

/** Local, account-scoped discovery choices. Never changes following or messaging permissions. */
internal class FeedPreferencesStore(context: Context, uid: String) {
    private val prefs = context.applicationContext.getSharedPreferences("discovery_$uid", Context.MODE_PRIVATE)
    fun read() = FeedPreferences(
        prefs.getStringSet("hiddenPosts", emptySet()).orEmpty().toSet(),
        prefs.getStringSet("mutedAuthors", emptySet()).orEmpty().toSet(),
        prefs.getStringSet("mutedWords", emptySet()).orEmpty().toSet()
    )
    fun hide(id: String) = put("hiddenPosts", read().hiddenPosts + id)
    fun mute(id: String) = put("mutedAuthors", read().mutedAuthors + id)
    fun unhide(id: String) = put("hiddenPosts", read().hiddenPosts - id)
    fun unmute(authorId: String) = put("mutedAuthors", read().mutedAuthors - authorId)
    fun addMutedWord(raw: String) {
        val word = raw.trim().lowercase().take(50)
        if (word.isNotBlank()) put("mutedWords", read().mutedWords + word)
    }
    fun removeMutedWord(word: String) = put("mutedWords", read().mutedWords - word)
    fun reset() { prefs.edit().remove("hiddenPosts").remove("mutedAuthors").remove("mutedWords").apply() }
    private fun put(key: String, values: Set<String>) { prefs.edit().putStringSet(key, values).apply() }
    fun listen(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(listener)
    fun stop(listener: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(listener)
}

@Composable
internal fun rememberFeedPreferences(uid: String): Pair<FeedPreferences, FeedPreferencesStore> {
    val context = LocalContext.current
    val store = remember(uid) { FeedPreferencesStore(context, uid) }
    var state by remember(store) { mutableStateOf(store.read()) }
    DisposableEffect(store) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> state = store.read() }
        store.listen(listener)
        state = store.read()
        onDispose { store.stop(listener) }
    }
    return state to store
}
