package com.patreondl.app.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Points d'accès web non officiels, repérés dans gallery-dl et patreon-dl. */
class PatreonApi(private val http: PatreonHttp) {

    /** Sur `current_user`, un 403 veut dire comme un 401 que la session n'est plus valable. */
    suspend fun creators(): List<Creator> = try {
        PatreonParser.creators(JsonApiDocument(http.getJson(currentUserUrl().toString())))
    } catch (error: HttpStatusException) {
        if (error.code == 403) throw SessionExpiredException() else throw error
    }

    /** Valide un cookie fraîchement obtenu : une session anonyme n'a pas d'utilisateur. */
    suspend fun isLoggedIn(): Boolean = try {
        JsonApiDocument(http.getJson(currentUserUrl().toString())).single?.str("id") != null
    } catch (_: SessionExpiredException) {
        false
    } catch (error: HttpStatusException) {
        if (error.code == 403) false else throw error
    }

    suspend fun posts(campaignId: String, next: String? = null, sort: String = "-published_at"): Page<PatreonPost> {
        val url = next?.let(::sameSiteUrl) ?: postsUrl(campaignId, sort).toString()
        return PatreonParser.posts(JsonApiDocument(http.getJson(url)))
    }

    suspend fun products(campaignId: String, next: String? = null): Page<ShopProduct> {
        val url = next?.let(::sameSiteUrl) ?: productsUrl(campaignId).toString()
        return PatreonParser.products(JsonApiDocument(http.getJson(url)))
    }

    private fun api(path: String): HttpUrl.Builder =
        http.base.newBuilder().encodedPath(path).addQueryParameter("json-api-version", "1.0")

    private fun currentUserUrl(): HttpUrl = api("/api/current_user")
        .addQueryParameter("include", "active_memberships.campaign")
        .addQueryParameter("fields[campaign]", "avatar_photo_url,avatar_photo_image_urls,name,url,vanity")
        .addQueryParameter("fields[member]", "is_free_member,is_free_trial")
        .addQueryParameter("json-api-use-default-includes", "false")
        .build()

    private fun postsUrl(campaignId: String, sort: String): HttpUrl = api("/api/posts")
        .addQueryParameter(
            "include",
            "campaign,access_rules,attachments,attachments_media,audio,images,media,poll.choices,user,user_defined_tags",
        )
        .addQueryParameter(
            "fields[post]",
            "content,content_json_string,current_user_can_view,embed,image,is_paid,post_file,post_metadata,thumbnail," +
                "published_at,patreon_url,post_type,teaser_text,title,url,video_preview",
        )
        .addQueryParameter("fields[media]", "id,image_urls,download_url,metadata,file_name,mimetype,media_type,display")
        .addQueryParameter("filter[campaign_id]", campaignId)
        .addQueryParameter("filter[contains_exclusive_posts]", "true")
        .addQueryParameter("filter[is_draft]", "false")
        .addQueryParameter("sort", sort)
        .build()

    private fun productsUrl(campaignId: String): HttpUrl = api("/api/campaigns/$campaignId/products")
        .addQueryParameter("include", "content_media,preview_media,campaign")
        .addQueryParameter(
            "fields[product-variant]",
            "name,price_cents,description,is_hidden,published_at_datetime,url,access_metadata,content_type",
        )
        .addQueryParameter("filter[campaign_id]", campaignId)
        .addQueryParameter("filter[is_hidden]", "active")
        .addQueryParameter("filter[include_suspended]", "false")
        .addQueryParameter("filter[include_featured]", "all_products")
        .addQueryParameter("page[count]", "24")
        .addQueryParameter("page[pageType]", "offset")
        .addQueryParameter("sort", "-published_at")
        .addQueryParameter("json-api-use-default-includes", "false")
        .build()

    /** `links.next` vient du serveur : il ne doit jamais nous envoyer, cookie compris, ailleurs. */
    private fun sameSiteUrl(next: String): String {
        val resolved = when {
            next.startsWith("http://") || next.startsWith("https://") -> next.toHttpUrlOrNull()
            next.startsWith("/") -> http.base.resolve(next)
            else -> "https://$next".toHttpUrlOrNull()
        }
        require(resolved != null && resolved.host == http.base.host) { "Lien de pagination inattendu" }
        return resolved.toString()
    }
}
