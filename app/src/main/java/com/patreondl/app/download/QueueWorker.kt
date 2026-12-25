package com.patreondl.app.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.patreondl.app.MainActivity
import com.patreondl.app.R
import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.HttpStatusException
import com.patreondl.app.api.RemoteAsset
import com.patreondl.app.api.SessionExpiredException
import com.patreondl.app.data.QueueEntity
import com.patreondl.app.data.QueueStatus
import com.patreondl.app.data.SelectionItem
import com.patreondl.app.data.displayName
import com.patreondl.app.graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

/** Traite la file un créateur à la fois. Tout l'état est dans Room, le worker peut être tué à tout moment. */
class QueueWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val graph = context.graph
    private val dao = graph.database.dao()

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo("Préparation…", null)

    override suspend fun doWork(): Result {
        dao.requeueRunning()
        val folder = graph.session.folder.value
        if (dao.nextQueued() == null) return Result.success()
        // Android peut refuser le premier plan lors d'une relance en arrière-plan : on continue sans.
        runCatching { setForeground(foregroundInfo("Préparation…", null)) }
        while (true) {
            val entry = dao.nextQueued() ?: return Result.success()
            if (folder == null) {
                dao.setStatus(entry.campaignId, QueueStatus.PAUSED, "Choisis un dossier pour continuer.")
                continue
            }
            dao.setStatus(entry.campaignId, QueueStatus.RUNNING)
            try {
                coroutineScope {
                    val progress = launch { keepNotificationCurrent(entry) }
                    try {
                        val downloader = CreatorDownloader(
                            api = graph.api,
                            http = graph.http,
                            ledger = graph.ledger,
                            root = SafDir.open(applicationContext, Uri.parse(folder)),
                            hls = graph.hls,
                            tempDir = applicationContext.cacheDir,
                            keepArchives = graph.settings.state.value.keepArchives,
                        )
                        if (entry.selectionOf != null) {
                            runSelection(downloader, entry)
                        } else {
                            downloader.run(entry.campaignId, entry.name)
                        }
                    } finally {
                        progress.cancel()
                    }
                }
                finish(entry)
            } catch (_: RunInterrupted) {
                continue
            } catch (error: CancellationException) {
                throw error
            } catch (_: SessionExpiredException) {
                dao.pauseAll()
                graph.session.expire()
                return Result.success()
            } catch (error: StorageException) {
                dao.pauseAll()
                dao.setStatus(entry.campaignId, QueueStatus.PAUSED, error.message)
                return Result.success()
            } catch (error: HttpStatusException) {
                dao.setStatus(entry.campaignId, QueueStatus.FAILED, "Patreon a répondu ${error.code}. Réessaie plus tard.")
            } catch (_: IOException) {
                // Réseau perdu : la contrainte de connexion relancera la file là où elle en était.
                dao.setStatus(entry.campaignId, QueueStatus.QUEUED)
                return Result.retry()
            } catch (_: Exception) {
                // Réponse illisible ou écriture refusée : on passe au créateur suivant sans exposer de détail brut.
                dao.setStatus(entry.campaignId, QueueStatus.FAILED, "Ce téléchargement a échoué. Réessaie plus tard.")
            }
        }
    }

    /** Relit la table : un média ajouté pendant le téléchargement est pris dans le passage suivant. */
    private suspend fun runSelection(downloader: CreatorDownloader, entry: QueueEntity) {
        var previous = emptySet<String>()
        while (true) {
            val items = dao.selectionItems(entry.campaignId)
            val current = items.map { it.postId + it.fileKey }.toSet()
            if (items.isEmpty() || current == previous) break
            previous = current
            downloader.runSelection(entry.campaignId, entry.name, items.map(SelectionItem::toSelectedMedia))
        }
    }

    private suspend fun finish(entry: QueueEntity) {
        if (entry.selectionOf != null) {
            dao.clearSelection(entry.campaignId)
            dao.setStatus(entry.campaignId, QueueStatus.DONE)
            return
        }
        dao.setCursor(entry.campaignId, null)
        dao.setStatus(entry.campaignId, QueueStatus.DONE)
        val latest = dao.queueEntry(entry.campaignId)
        if (latest?.failed == 0) dao.setLastComplete(entry.campaignId, System.currentTimeMillis())
        runCatching { graph.creators.refreshCounts(entry.campaignId) }
    }

    private suspend fun keepNotificationCurrent(entry: QueueEntity) = coroutineScope {
        while (isActive) {
            val current = dao.queueEntry(entry.campaignId)
            val percent = current?.percent()
            val text = if (percent != null) "${entry.displayName} · $percent %" else entry.displayName
            runCatching { setForeground(foregroundInfo(text, percent)) }
            delay(3_000)
        }
    }

    private fun foregroundInfo(text: String, percent: Int?): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Téléchargements", NotificationManager.IMPORTANCE_LOW),
        )
        val openApp = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("PatreonDL")
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent ?: 0, percent == null)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val NOTIFICATION_ID = 1
    }
}

private fun SelectionItem.toSelectedMedia() = SelectedMedia(
    postId = postId,
    postTitle = postTitle,
    publishedAt = publishedAt,
    asset = RemoteAsset(listOf(fileKey), url, name, AssetKind.valueOf(kind)),
)

fun QueueEntity.percent(): Int? {
    val total = postsTotal?.takeIf { it > 0 } ?: return null
    return (postsDone * 100 / total).coerceIn(0, 100)
}
