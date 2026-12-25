package com.patreondl.app.ui

import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.PatreonParser
import com.patreondl.app.api.RemoteAsset
import com.patreondl.app.data.ArchiveDisplay
import com.patreondl.app.data.SavedFileEntity
import com.patreondl.app.download.ArchiveExtractor
import com.patreondl.app.download.FileNames
import com.patreondl.app.download.SelectedMedia
import com.patreondl.app.media.MediaThumb

/** [localPath] part de la racine choisie. [contents] n'existe que pour une archive déjà extraite. */
data class GalleryItem(
    val media: SelectedMedia,
    val localPath: String? = null,
    val contents: List<GalleryItem>? = null,
) {
    val id: String get() = mediaId(media)
    val saved: Boolean get() = localPath != null
    val name: String? get() = media.asset.name ?: localPath?.substringAfterLast('/')
    val isArchive: Boolean
        get() = media.asset.kind == AssetKind.ARCHIVE || ArchiveExtractor.isArchive(localPath)

    val thumb: MediaThumb?
        get() {
            val asset = media.asset
            val isVideo = asset.kind == AssetKind.VIDEO_FILE || asset.kind == AssetKind.VIDEO_HLS
            val url = asset.thumbnailUrl ?: asset.url.takeIf { asset.kind == AssetKind.IMAGE && it.isNotEmpty() }
            val local = localPath.takeIf { asset.kind == AssetKind.IMAGE || isVideo }
            if (isArchive || (url == null && local == null)) return null
            return MediaThumb(id, url, local, isVideo)
        }
}

fun mediaId(media: SelectedMedia): String = media.postId + "/" + media.asset.key

/** Associe les médias distants à leur copie locale, et remplace les archives par leur contenu si demandé. */
fun galleryItems(
    media: List<SelectedMedia>,
    saved: Map<String, SavedFileEntity>,
    archives: Map<String, List<String>>,
    display: ArchiveDisplay,
    creatorFolder: String,
): List<GalleryItem> = media.flatMap { item ->
    val id = mediaId(item)
    val file = saved[id] ?: return@flatMap listOf(GalleryItem(item))
    val folder = file.folder
        ?: ("$creatorFolder/posts/" + FileNames.postFolder(item.postTitle, item.publishedAt, item.postId))
    val contents = archives[id]?.map { path -> archiveItem(item, path, folder) }
    if (contents != null && display == ArchiveDisplay.FLAT) {
        contents
    } else {
        listOf(GalleryItem(item, "$folder/${file.path}", contents))
    }
}

private fun archiveItem(archive: SelectedMedia, path: String, folder: String): GalleryItem {
    val name = path.substringAfterLast('/')
    val asset = RemoteAsset(listOf("zip:${archive.asset.key}:$path"), url = "", name = name, kind = PatreonParser.kindOf(name))
    return GalleryItem(archive.copy(asset = asset), "$folder/$path")
}
