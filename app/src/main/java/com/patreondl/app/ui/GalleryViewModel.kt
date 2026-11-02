package com.patreondl.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.SessionExpiredException
import com.patreondl.app.download.SelectedMedia
import com.patreondl.app.graph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class GalleryItem(val media: SelectedMedia, val saved: Boolean) {
    val id: String get() = media.postId + "/" + media.asset.key
}

data class GalleryUi(
    val items: List<GalleryItem> = emptyList(),
    val selected: Set<String> = emptySet(),
    val loading: Boolean = true,
    val reachedEnd: Boolean = false,
    val failed: Boolean = false,
) {
    val selecting: Boolean get() = selected.isNotEmpty()
}

/** Parcourt les posts du créateur au fil du défilement. Les liens signés expirent : rien n'est gardé sur disque. */
class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.graph
    private val dao = graph.database.dao()
    private var campaignId: String? = null
    private var next: String? = null

    private val _ui = MutableStateFlow(GalleryUi())
    val ui: StateFlow<GalleryUi> = _ui

    private var savedIds: Set<String> = emptySet()

    init {
        // Un média téléchargé passe en « déjà téléchargé » sans recharger la galerie.
        viewModelScope.launch {
            dao.savedFileIds().collect { ids ->
                savedIds = ids.toSet()
                _ui.update { state ->
                    state.copy(
                        items = state.items.map { it.copy(saved = it.id in savedIds) },
                        selected = state.selected - savedIds,
                    )
                }
            }
        }
    }

    fun open(campaign: String) {
        if (campaignId == campaign) return
        campaignId = campaign
        next = null
        _ui.value = GalleryUi()
        loadMore(force = true)
    }

    fun loadMore(force: Boolean = false) {
        val campaign = campaignId ?: return
        val state = _ui.value
        if (!force && (state.loading || state.reachedEnd)) return
        _ui.update { it.copy(loading = true, failed = false) }
        viewModelScope.launch {
            try {
                val page = graph.api.posts(campaign, next)
                val items = page.items.filter { it.canView }.flatMap { post ->
                    post.assets.map { asset ->
                        GalleryItem(
                            media = SelectedMedia(post.id, post.title, post.publishedAt, asset),
                            saved = post.id + "/" + asset.key in savedIds,
                        )
                    }
                }
                next = page.next
                _ui.update {
                    it.copy(items = it.items + items, loading = false, reachedEnd = page.next == null)
                }
            } catch (_: SessionExpiredException) {
                graph.session.expire()
            } catch (_: IOException) {
                _ui.update { it.copy(loading = false, failed = true) }
            } catch (_: IllegalArgumentException) {
                _ui.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    fun toggle(item: GalleryItem) {
        if (item.saved) return
        _ui.update { state ->
            state.copy(selected = if (item.id in state.selected) state.selected - item.id else state.selected + item.id)
        }
    }

    fun selectAllLoaded() = _ui.update { state ->
        state.copy(selected = state.items.filterNot { it.saved }.map { it.id }.toSet())
    }

    fun clearSelection() = _ui.update { it.copy(selected = emptySet()) }

    fun selectedMedia(): List<SelectedMedia> {
        val state = _ui.value
        return state.items.filter { it.id in state.selected }.map { it.media }
    }
}

val AssetKind.isPlayable: Boolean
    get() = this == AssetKind.VIDEO_FILE || this == AssetKind.VIDEO_HLS || this == AssetKind.AUDIO
