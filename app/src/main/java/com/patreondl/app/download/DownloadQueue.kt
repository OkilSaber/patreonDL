package com.patreondl.app.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.patreondl.app.data.AppDao
import com.patreondl.app.data.CreatorEntity
import com.patreondl.app.data.QueueEntity
import com.patreondl.app.data.QueueStatus
import com.patreondl.app.data.SelectionItem

fun selectionEntryId(campaignId: String) = "$campaignId#selection"

class DownloadQueue(private val context: Context, private val dao: AppDao) {
    val entries = dao.queue()

    suspend fun enqueue(creators: List<CreatorEntity>) {
        creators.forEach { creator ->
            val existing = dao.queueEntry(creator.campaignId)
            if (existing?.status == QueueStatus.RUNNING || existing?.status == QueueStatus.QUEUED) return@forEach
            val isResumable = existing?.status == QueueStatus.PAUSED || existing?.nextUrl != null
            dao.saveQueueEntry(
                (existing?.takeIf { isResumable } ?: QueueEntity(
                    campaignId = creator.campaignId,
                    name = creator.name,
                    status = QueueStatus.QUEUED,
                    position = 0,
                )).copy(status = QueueStatus.QUEUED, position = dao.nextPosition(), message = null),
            )
        }
        start()
    }

    /** Une seule entrée de sélection par créateur : un nouveau choix s'ajoute à celui en attente. */
    suspend fun enqueueSelection(creator: CreatorEntity, media: List<SelectedMedia>) {
        val entryId = selectionEntryId(creator.campaignId)
        val existing = dao.queueEntry(entryId)
        val isPending = existing != null && existing.status != QueueStatus.DONE && existing.status != QueueStatus.FAILED
        if (!isPending) {
            dao.clearSelection(entryId)
            dao.saveQueueEntry(
                QueueEntity(
                    campaignId = entryId,
                    name = creator.name,
                    status = QueueStatus.QUEUED,
                    position = dao.nextPosition(),
                    postsTotal = 0,
                    selectionOf = creator.campaignId,
                ),
            )
        }
        val added = dao.addSelectionItems(
            media.map {
                SelectionItem(
                    entryId = entryId,
                    postId = it.postId,
                    fileKey = it.asset.key,
                    url = it.asset.url,
                    name = it.asset.name,
                    kind = it.asset.kind.name,
                    postTitle = it.postTitle,
                    publishedAt = it.publishedAt,
                )
            },
        ).count { it != -1L }
        dao.addToTotal(entryId, added)
        if (existing?.status == QueueStatus.PAUSED) dao.setStatus(entryId, QueueStatus.QUEUED)
        start()
    }

    /** Le worker voit le changement d'état avant le fichier suivant et s'arrête de lui-même. */
    suspend fun remove(campaignId: String) {
        dao.removeFromQueue(campaignId)
        dao.clearSelection(campaignId)
    }

    suspend fun pauseAll() = dao.pauseAll()

    suspend fun resumeAll() {
        dao.resumeAll()
        start()
    }

    suspend fun clearFinished() = dao.clearFinished()

    fun start() {
        val request = OneTimeWorkRequestBuilder<QueueWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun stop() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    private companion object {
        const val WORK_NAME = "download-queue"
    }
}
