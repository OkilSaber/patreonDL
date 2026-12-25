package com.patreondl.app.api

enum class AssetKind(val folder: String) {
    IMAGE("images"),
    ATTACHMENT("attachments"),
    ARCHIVE("attachments"),
    AUDIO("audio"),
    VIDEO_FILE("video"),
    VIDEO_HLS("video"),
}

/** [keys] : identifiants stables du fichier, le premier sert de clé de reprise. */
data class RemoteAsset(
    val keys: List<String>,
    val url: String,
    val name: String?,
    val kind: AssetKind,
    val thumbnailUrl: String? = null,
    val previewUrl: String = url,
) {
    val key: String get() = keys.first()
}

data class Creator(
    val campaignId: String,
    val name: String,
    val avatarUrl: String?,
    val url: String?,
    val isFree: Boolean,
)

data class PatreonPost(
    val id: String,
    val title: String,
    val publishedAt: String?,
    val canView: Boolean,
    val assets: List<RemoteAsset>,
    val links: List<String>,
)

data class ShopProduct(
    val id: String,
    val name: String,
    val accessible: Boolean,
    val assets: List<RemoteAsset>,
)

data class Page<T>(val items: List<T>, val next: String?, val total: Int?)
