package com.patreondl.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import com.patreondl.app.api.SessionExpiredException
import com.patreondl.app.auth.SessionState
import com.patreondl.app.data.CreatorEntity
import com.patreondl.app.data.QueueEntity
import com.patreondl.app.data.QueueStatus
import com.patreondl.app.data.Settings
import com.patreondl.app.download.SelectedMedia
import com.patreondl.app.graph
import com.patreondl.app.update.Release
import com.patreondl.app.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

data class CreatorsUi(
    val all: List<CreatorEntity> = emptyList(),
    val toDownload: List<CreatorEntity> = emptyList(),
    val upToDate: List<CreatorEntity> = emptyList(),
    val queue: List<QueueEntity> = emptyList(),
) {
    val active: List<QueueEntity> get() = queue.filter { it.status != QueueStatus.DONE && it.status != QueueStatus.FAILED }
    val finished: List<QueueEntity> get() = queue.filter { it.status == QueueStatus.DONE || it.status == QueueStatus.FAILED }
    val isEmpty: Boolean get() = toDownload.isEmpty() && upToDate.isEmpty() && active.isEmpty()
}

enum class RefreshState { IDLE, LOADING, OFFLINE, ERROR }

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val graph = application.graph
    private val queue = graph.queue

    val session: StateFlow<SessionState> = graph.session.state
    val folder: StateFlow<String?> = graph.session.folder
    val baseUrl: String = graph.baseUrl
    val settings: StateFlow<Settings> = graph.settings.state
    val update: StateFlow<UpdateState> = graph.updater.state

    private val _cacheBytes = MutableStateFlow<Long?>(null)
    val cacheBytes: StateFlow<Long?> = _cacheBytes

    private val _refresh = MutableStateFlow(RefreshState.IDLE)
    val refreshState: StateFlow<RefreshState> = _refresh

    /** Action en attente du choix d'un dossier. */
    private var pending: (suspend () -> Unit)? = null

    val ui: StateFlow<CreatorsUi> = combine(graph.creators.creators, queue.entries) { creators, entries ->
        val busy = entries.filter { it.status == QueueStatus.QUEUED || it.status == QueueStatus.RUNNING || it.status == QueueStatus.PAUSED }
            .map { it.campaignId }.toSet()
        val failed = entries.filter { it.status == QueueStatus.FAILED }.map { it.campaignId }.toSet()
        val idle = creators.filter { it.campaignId !in busy }
        val (todo, done) = idle.partition { it.lastCompleteAt == null || it.newPosts > 0 || it.campaignId in failed }
        CreatorsUi(creators, todo, done, entries)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CreatorsUi())

    fun refresh() {
        if (session.value != SessionState.LoggedIn || _refresh.value == RefreshState.LOADING) return
        viewModelScope.launch {
            _refresh.value = RefreshState.LOADING
            _refresh.value = try {
                graph.creators.refresh()
                RefreshState.IDLE
            } catch (_: SessionExpiredException) {
                graph.session.expire()
                RefreshState.IDLE
            } catch (_: IOException) {
                RefreshState.OFFLINE
            } catch (_: Exception) {
                RefreshState.ERROR
            }
        }
    }

    /** Valide le cookie auprès de Patreon avant de le conserver. */
    suspend fun tryLogin(cookie: String): Boolean {
        graph.session.useTemporarily(cookie)
        val valid = try {
            graph.api.isLoggedIn()
        } catch (_: Exception) {
            false
        }
        if (valid) {
            graph.session.save(cookie)
            refresh()
        } else {
            graph.session.useTemporarily(null)
        }
        return valid
    }

    /** Vrai si le dossier manque : l'interface ouvre alors le sélecteur, et la file démarre au retour. */
    fun download(creators: List<CreatorEntity>): Boolean = runOrAskFolder { queue.enqueue(creators) }

    fun downloadSelection(creator: CreatorEntity, media: List<SelectedMedia>): Boolean =
        runOrAskFolder { queue.enqueueSelection(creator, media) }

    private fun runOrAskFolder(action: suspend () -> Unit): Boolean {
        if (folder.value == null) {
            pending = action
            return true
        }
        viewModelScope.launch { action() }
        return false
    }

    fun onFolderChosen(uri: Uri) {
        val context = getApplication<Application>()
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        viewModelScope.launch {
            val previous = folder.value
            graph.session.saveFolder(uri.toString())
            if (previous != null && previous != uri.toString()) {
                graph.database.dao().forgetDownloads()
                graph.creators.runCatching { refresh() }
            }
            graph.database.dao().resumeAll()
            pending?.invoke() ?: queue.start()
            pending = null
        }
    }

    fun remove(entry: QueueEntity) = viewModelScope.launch { queue.remove(entry.campaignId) }
    fun pauseAll() = viewModelScope.launch { queue.pauseAll() }
    fun resumeAll() = viewModelScope.launch { queue.resumeAll() }
    fun clearFinished() = viewModelScope.launch { queue.clearFinished() }

    fun changeSettings(change: (Settings) -> Settings) {
        viewModelScope.launch { graph.settings.update(change) }
    }

    fun checkUpdatesAutomatically() = graph.updater.checkAutomatically()
    fun checkUpdates() = graph.updater.check()
    fun downloadUpdate(release: Release) = graph.updater.download(release)
    fun installUpdate(file: File) = graph.updater.install(file)

    fun measureCache() {
        viewModelScope.launch(Dispatchers.IO) { _cacheBytes.value = cacheSize() }
    }

    /** Ne touche qu'aux aperçus : ni les téléchargements, ni une conversion vidéo en cours. */
    fun clearCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val images = SingletonImageLoader.get(getApplication())
            graph.thumbnails.clear()
            images.diskCache?.clear()
            images.memoryCache?.clear()
            _cacheBytes.value = cacheSize()
        }
    }

    private fun cacheSize(): Long =
        graph.thumbnails.size() + (SingletonImageLoader.get(getApplication()).diskCache?.size ?: 0L)

    fun logout() {
        viewModelScope.launch {
            queue.stop()
            graph.database.dao().clearEverything()
            // Avant de quitter la session : l'écran de connexion ne doit pas relire l'ancien cookie.
            suspendCoroutine { continuation ->
                CookieManager.getInstance().removeAllCookies { continuation.resume(Unit) }
            }
            WebStorage.getInstance().deleteAllData()
            graph.session.clear()
        }
    }
}
