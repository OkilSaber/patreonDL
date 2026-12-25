package com.patreondl.app.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Traduit les réponses de l'API web de Patreon. Toute dépendance à leur forme reste ici. */
object PatreonParser {
    private val AUDIO_EXT = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "gif", "webp", "avif", "bmp")
    private val VIDEO_EXT = setOf("mp4", "mov", "webm", "mkv", "m4v", "avi")
    private val HASH = Regex("^[0-9a-f]{32}$")
    private val ZIP_MIME = setOf("application/zip", "application/x-zip-compressed", "application/x-zip")
    private val LINKED_FILE = Regex(
        "<a\\b[^>]*?\\bhref=\"(https?://(?:www\\.)?patreon\\.com/file\\?[^\"]+)\"[^>]*>(.*?)</a>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )
    private val TAG = Regex("<[^>]+>")
    private val INLINE_IMAGE = Regex("<img\\b[^>]*?\\bsrc=\"([^\"]+)\"[^>]*>", RegexOption.IGNORE_CASE)

    fun creators(document: JsonApiDocument): List<Creator> {
        val user = document.single ?: return emptyList()
        return document.related(user, "active_memberships").mapNotNull { member ->
            val campaign = document.relatedOne(member, "campaign") ?: return@mapNotNull null
            val id = campaign.str("id") ?: return@mapNotNull null
            val attrs = campaign.attributes
            Creator(
                campaignId = id,
                name = attrs.str("name") ?: attrs.str("vanity") ?: "Créateur $id",
                avatarUrl = attrs.str("avatar_photo_url")
                    ?: attrs.obj("avatar_photo_image_urls")?.let { it.str("thumbnail") ?: it.str("default") },
                url = attrs.str("url"),
                isFree = member.attributes.bool("is_free_member") == true,
            )
        }.distinctBy { it.campaignId }.sortedBy { it.name.lowercase() }
    }

    fun posts(document: JsonApiDocument): Page<PatreonPost> =
        Page(document.list.mapNotNull { post(it, document) }, document.next, document.total)

    fun products(document: JsonApiDocument): Page<ShopProduct> {
        val items = document.list.filter { it.str("type") == "product-variant" }.mapNotNull { product(it, document) }
        return Page(items, document.next, document.total)
    }

    private fun post(resource: JsonObject, document: JsonApiDocument): PatreonPost? {
        val id = resource.str("id") ?: return null
        val attrs = resource.attributes
        val html = attrs.str("content") ?: attrs.str("content_json_string")?.let(Tiptap::toHtml).orEmpty()
        val candidates = buildList {
            orderedImages(resource, document).forEach { media -> mediaAsset(media, AssetKind.IMAGE)?.let(::add) }
            attrs.obj("image")?.let { image ->
                (image.str("large_url") ?: image.str("url"))?.let { url ->
                    add(asset(url, null, AssetKind.IMAGE, thumbnail = image.str("thumb_square_large_url") ?: image.str("thumb_url")))
                }
            }
            document.related(resource, "attachments").forEach { attachment ->
                val attachmentAttrs = attachment.attributes
                attachmentAttrs.str("url")?.let { url ->
                    val name = attachmentAttrs.str("name")
                    add(asset(url, name, attachmentKind(url, name, null)))
                }
            }
            document.related(resource, "attachments_media").forEach { media ->
                mediaAsset(media, AssetKind.ATTACHMENT)?.let(::add)
            }
            document.related(resource, "audio").forEach { media -> mediaAsset(media, AssetKind.AUDIO)?.let(::add) }
            attrs.obj("post_file")?.let { postFile(it, document)?.let(::add) }
            INLINE_IMAGE.findAll(html).forEach { match ->
                add(asset(Tiptap.unescape(match.groupValues[1]), null, AssetKind.IMAGE))
            }
            LINKED_FILE.findAll(html).forEach { match -> add(linkedFile(match)) }
        }
        return PatreonPost(
            id = id,
            title = attrs.str("title") ?: "Sans titre",
            publishedAt = attrs.str("published_at"),
            canView = attrs.bool("current_user_can_view") != false,
            assets = withPosterThumbnail(dedupe(candidates), attrs),
            links = listOfNotNull(attrs.obj("embed")?.str("url")),
        )
    }

    private fun product(resource: JsonObject, document: JsonApiDocument): ShopProduct? {
        val id = resource.str("id") ?: return null
        val attrs = resource.attributes
        val accessible = (attrs["access_metadata"] as? JsonArray).orEmpty()
            .any { it.asObject()?.str("access_created_at") != null }
        val assets = document.related(resource, "content_media").mapNotNull { media ->
            val mediaAttrs = media.attributes
            val mime = mediaAttrs.str("mimetype").orEmpty()
            val type = mediaAttrs.str("media_type")
            when {
                mime == "application/x-mpegURL" || mime.startsWith("video/") || type == "video" ->
                    mediaAttrs.obj("display")?.str("url")?.let { url ->
                        asset(url, mediaAttrs.str("file_name"), videoKind(url), mediaId(media), videoThumbnail(media))
                    }
                mime.startsWith("image/") || type == "image" -> mediaAsset(media, AssetKind.IMAGE)
                mime.startsWith("audio/") || type == "audio" -> mediaAsset(media, AssetKind.AUDIO)
                else -> mediaAsset(media, AssetKind.ATTACHMENT)
            }
        }
        return ShopProduct(
            id = id,
            name = attrs.str("name") ?: "Produit $id",
            accessible = accessible,
            assets = dedupe(assets),
        )
    }

    /** Fichier joint à un post sous forme de lien dans son texte : `patreon.com/file?h=<post>&m=<média>`. */
    private fun linkedFile(match: MatchResult): RemoteAsset {
        val url = Tiptap.unescape(match.groupValues[1])
        val query = url.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
        val key = query["m"]?.let { "media:$it" } ?: ("url:file:" + query["h"] + ":" + query["i"])
        val label = Tiptap.unescape(match.groupValues[2].replace(TAG, "")).trim()
        val name = label.takeIf { text -> extension(text)?.let { it.length in 2..4 && it.all(Char::isLetterOrDigit) } == true }
        return asset(url, name, attachmentKind(url, name, null), key)
    }

    private fun orderedImages(resource: JsonObject, document: JsonApiDocument): List<JsonObject> {
        val images = document.related(resource, "images")
        val order = (resource.attributes.obj("post_metadata")?.get("image_order") as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?: return images
        return images.sortedBy { media ->
            order.indexOf(media.str("id")).let { if (it < 0) Int.MAX_VALUE else it }
        }
    }

    private fun mediaAsset(media: JsonObject, kind: AssetKind): RemoteAsset? {
        val attrs = media.attributes
        val url = attrs.str("download_url")
            ?: attrs.obj("image_urls")?.let { it.str("original") ?: it.str("default") }
            ?: return null
        val images = attrs.obj("image_urls")
        val name = attrs.str("file_name")
        return asset(
            url,
            name,
            if (kind == AssetKind.ATTACHMENT) attachmentKind(url, name, attrs.str("mimetype")) else kind,
            mediaId(media),
            thumbnail = images?.let { it.str("thumbnail_large") ?: it.str("thumbnail") ?: it.str("default_small") ?: it.str("default") },
            preview = images?.str("default"),
        )
    }

    private fun postFile(file: JsonObject, document: JsonApiDocument): RemoteAsset? {
        val url = file.str("download_url") ?: file.str("url") ?: return null
        val name = file.str("name")
        val mediaId = file.str("media_id")
        val thumbnail = mediaId?.let { document.resource("media", it) }?.let(::videoThumbnail)
        return asset(url, name, attachmentKind(url, name, null), mediaId?.let { "media:$it" }, thumbnail)
    }

    private fun videoThumbnail(media: JsonObject): String? =
        media.attributes.obj("display")?.obj("default_thumbnail")?.str("url")

    /** Vidéos et audios sans vignette propre : l'image d'illustration du post en tient lieu. */
    private fun withPosterThumbnail(assets: List<RemoteAsset>, attrs: JsonObject): List<RemoteAsset> {
        val poster = attrs.obj("thumbnail")?.let { it.str("large") ?: it.str("url") }
            ?: attrs.obj("image")?.let { it.str("large_url") ?: it.str("url") }
            ?: return assets
        return assets.map { asset ->
            if (asset.thumbnailUrl == null && asset.kind != AssetKind.IMAGE && asset.kind != AssetKind.ATTACHMENT &&
                asset.kind != AssetKind.ARCHIVE
            ) {
                asset.copy(thumbnailUrl = poster)
            } else {
                asset
            }
        }
    }

    /** Une pièce jointe peut être une vidéo, un audio ou une image : son vrai type décide du lecteur. */
    private fun attachmentKind(url: String, name: String?, mime: String?): AssetKind {
        val extension = extension(name) ?: extension(pathOf(url).substringAfterLast('/'))
        return when {
            isHls(url) || mime == "application/x-mpegURL" -> AssetKind.VIDEO_HLS
            mime?.startsWith("video/") == true || extension in VIDEO_EXT -> AssetKind.VIDEO_FILE
            mime?.startsWith("audio/") == true || extension in AUDIO_EXT -> AssetKind.AUDIO
            mime?.startsWith("image/") == true || extension in IMAGE_EXT -> AssetKind.IMAGE
            mime in ZIP_MIME || extension == "zip" -> AssetKind.ARCHIVE
            else -> AssetKind.ATTACHMENT
        }
    }

    /** Type d'un fichier extrait d'une archive, d'après son seul nom. */
    fun kindOf(name: String): AssetKind = attachmentKind("", name, null)

    private fun videoKind(url: String) = if (isHls(url)) AssetKind.VIDEO_HLS else AssetKind.VIDEO_FILE

    private fun isHls(url: String): Boolean =
        pathOf(url).endsWith(".m3u8", ignoreCase = true) || url.startsWith("https://stream.mux.com/")

    private fun mediaId(media: JsonObject): String? = media.str("id")?.let { "media:$it" }

    private fun asset(
        url: String,
        name: String?,
        kind: AssetKind,
        mediaKey: String? = null,
        thumbnail: String? = null,
        preview: String? = null,
    ): RemoteAsset {
        val keys = listOfNotNull(mediaKey, urlHash(url)?.let { "hash:$it" })
            .ifEmpty { listOf("url:" + pathOf(url)) }
        return RemoteAsset(keys, url, name, kind, thumbnail, preview ?: url)
    }

    private fun dedupe(assets: List<RemoteAsset>): List<RemoteAsset> {
        val seen = HashSet<String>()
        return assets.filter { asset ->
            val isNew = asset.keys.none { it in seen }
            seen += asset.keys
            isNew
        }
    }

    /** Le même fichier change d'URL signée à chaque appel, mais garde ce hash dans son chemin. */
    fun urlHash(url: String): String? =
        pathOf(url).split('/').lastOrNull { HASH.matches(it) }

    private fun pathOf(url: String): String = url.substringBefore('?').substringBefore('#')

    private fun extension(name: String?): String? =
        name?.substringAfterLast('.', "")?.lowercase()?.ifEmpty { null }
}
