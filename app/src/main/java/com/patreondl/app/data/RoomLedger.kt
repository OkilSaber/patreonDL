package com.patreondl.app.data

import com.patreondl.app.download.DownloadLedger
import com.patreondl.app.download.RunStats

class RoomLedger(private val dao: AppDao) : DownloadLedger {
    override suspend fun isComplete(itemId: String) = dao.isComplete(itemId)

    override suspend fun markComplete(campaignId: String, itemId: String) =
        dao.markComplete(CompletedItem(itemId, campaignId))

    override suspend fun savedFile(itemId: String, key: String) = dao.savedPath(itemId, key)

    override suspend fun saveFile(itemId: String, key: String, path: String, folder: String) =
        dao.saveFile(SavedFileEntity(itemId, key, path, folder))

    override suspend fun isExtracted(itemId: String, key: String) = dao.isExtracted(itemId, key)

    override suspend fun saveArchive(itemId: String, key: String, paths: List<String>) =
        dao.addArchiveEntries(paths.mapIndexed { index, path -> ArchiveEntryEntity(itemId, key, path, index) })

    override suspend fun cursor(campaignId: String) = dao.queueEntry(campaignId)?.nextUrl

    override suspend fun saveCursor(campaignId: String, next: String?) = dao.setCursor(campaignId, next)

    override suspend fun rewindToCursor(campaignId: String) = dao.rewindToCursor(campaignId)

    override suspend fun begin(campaignId: String) {
        dao.resetCounters(campaignId)
        dao.clearIssues(campaignId)
    }

    override suspend fun setTotal(campaignId: String, total: Int) = dao.setTotal(campaignId, total)

    override suspend fun count(campaignId: String, posts: Int, files: Int, skipped: Int, failed: Int) =
        dao.addCounts(campaignId, posts, files, skipped, failed)

    override suspend fun addIssue(campaignId: String, text: String) =
        dao.addIssue(IssueEntity(campaignId = campaignId, text = text))

    override suspend fun issues(campaignId: String) = dao.issues(campaignId)

    override suspend fun stats(campaignId: String): RunStats {
        val entry = dao.queueEntry(campaignId) ?: return RunStats()
        return RunStats(entry.postsDone, entry.filesDone, entry.skipped, entry.failed)
    }

    override suspend fun finishSelected(entryId: String, postId: String, key: String) {
        dao.removeSelectionItem(entryId, postId, key)
        dao.addCounts(entryId, 1, 0, 0, 0)
    }

    override suspend fun isActive(campaignId: String) =
        dao.queueEntry(campaignId)?.status == QueueStatus.RUNNING
}
