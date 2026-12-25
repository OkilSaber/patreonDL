package com.patreondl.app.update

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.patreondl.app.data.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val percent: Int?) : UpdateState
    data class Ready(val release: Release, val file: File) : UpdateState
    data class Failed(val message: String, val release: Release? = null) : UpdateState
}

/** Cherche la dernière release GitHub et prépare son installation. Android demande toujours confirmation à la fin. */
class Updater(
    private val context: Context,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
    private val apiBase: String,
    private val currentVersion: String,
) {
    private val client = OkHttpClient()
    private val directory = File(context.filesDir, "updates")
    private var job: Job? = null
    private var lastCheck = 0L

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    /** Au passage de l'app au premier plan, au plus une fois par heure. */
    fun checkAutomatically() {
        if (!settings.state.value.autoCheckUpdates) return
        if (System.currentTimeMillis() - lastCheck < HOUR_MS) return
        check(silent = true)
    }

    fun check(silent: Boolean = false) {
        if (job?.isActive == true) return
        val before = _state.value
        lastCheck = System.currentTimeMillis()
        job = scope.launch {
            _state.value = UpdateState.Checking
            try {
                val release = latest()
                if (release == null || !Releases.isNewer(release.version, currentVersion)) {
                    directory.deleteRecursively()
                    _state.value = UpdateState.UpToDate
                    return@launch
                }
                val existing = apkFile(release)
                if (existing.exists()) {
                    _state.value = UpdateState.Ready(release, existing)
                } else {
                    _state.value = UpdateState.Available(release)
                    if (settings.state.value.autoDownloadUpdates) fetch(release)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Une vérification automatique ratée ne mérite pas d'alerte : la prochaine s'en chargera.
                _state.value = if (silent) before else UpdateState.Failed("Impossible de joindre GitHub.")
            }
        }
    }

    fun download(release: Release) {
        if (job?.isActive == true) return
        job = scope.launch { fetch(release) }
    }

    private suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$apiBase/repos/$REPOSITORY/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            Releases.parse(response.body!!.string())
        }
    }

    private suspend fun fetch(release: Release) {
        _state.value = UpdateState.Downloading(release, 0)
        try {
            val file = withContext(Dispatchers.IO) { save(release) }
            _state.value = UpdateState.Ready(release, file)
        } catch (error: CancellationException) {
            throw error
        } catch (_: CorruptedApk) {
            _state.value = UpdateState.Failed("Le fichier reçu est incomplet ou modifié.", release)
        } catch (_: Exception) {
            _state.value = UpdateState.Failed("Le téléchargement de la mise à jour a échoué.", release)
        }
    }

    private fun save(release: Release): File {
        val url = release.apkUrl.toHttpUrl()
        if (url.host != "github.com" && url.host != apiBase.toHttpUrl().host) throw IOException("Hôte inattendu")
        directory.deleteRecursively()
        directory.mkdirs()
        val part = File(directory, "download.part")
        val digest = MessageDigest.getInstance("SHA-256")
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val total = release.size ?: response.body!!.contentLength()
            var received = 0L
            part.outputStream().use { output ->
                val input = response.body!!.byteStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    received += read
                    val percent = if (total > 0) (received * 100 / total).toInt().coerceIn(0, 100) else null
                    _state.value = UpdateState.Downloading(release, percent)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if ((release.size != null && received != release.size) || (release.sha256 != null && hash != release.sha256)) {
                part.delete()
                throw CorruptedApk()
            }
        }
        val file = apkFile(release)
        if (!part.renameTo(file)) throw IOException("Fichier non enregistré")
        return file
    }

    private fun apkFile(release: Release) =
        File(directory, "PatreonDL-${release.version.filter { it.isLetterOrDigit() || it in ".-" }}.apk")

    fun install(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private class CorruptedApk : IOException()

    private companion object {
        const val REPOSITORY = "OkilSaber/patreonDL"
        const val HOUR_MS = 60L * 60 * 1000
    }
}
