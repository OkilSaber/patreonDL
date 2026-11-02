package com.patreondl.app.data

import com.patreondl.app.api.HttpStatusException
import com.patreondl.app.api.PatreonApi

class CreatorsRepository(private val api: PatreonApi, private val dao: AppDao) {
    val creators = dao.creators()

    suspend fun refresh() {
        val remote = api.creators()
        dao.deleteCreatorsExcept(remote.map { it.campaignId })
        remote.forEach { creator ->
            val known = dao.creator(creator.campaignId)
            dao.saveCreator(
                CreatorEntity(
                    campaignId = creator.campaignId,
                    name = creator.name,
                    avatarUrl = creator.avatarUrl,
                    url = creator.url,
                    isFree = creator.isFree,
                    totalPosts = known?.totalPosts,
                    newPosts = known?.newPosts ?: 0,
                    moreThanCounted = known?.moreThanCounted ?: false,
                    lastCompleteAt = known?.lastCompleteAt,
                ),
            )
        }
        remote.forEach { refreshCounts(it.campaignId) }
    }

    /** La première page suffit : si elle est entièrement nouvelle, on affiche « au moins ». */
    suspend fun refreshCounts(campaignId: String) {
        val page = try {
            api.posts(campaignId)
        } catch (_: HttpStatusException) {
            return
        }
        val fresh = page.items.count { it.canView && !dao.isComplete(it.id) }
        val more = fresh == page.items.size && page.next != null
        dao.setCounts(campaignId, page.total ?: page.items.size, fresh, more)
    }
}
