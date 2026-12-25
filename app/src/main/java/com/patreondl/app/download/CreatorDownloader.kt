package com.patreondl.app.download

import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.HttpStatusException
import com.patreondl.app.api.PatreonApi
import com.patreondl.app.api.PatreonHttp
import com.patreondl.app.api.PatreonPost
import com.patreondl.app.api.RemoteAsset
import com.patreondl.app.api.ShopProduct
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class RunStats(val posts: Int = 0, val files: Int = 0, val skipped: Int = 0, val failed: Int = 0)

/** État de reprise et de progression, stocké dans Room par l'app. */
interface DownloadLedger {
    suspend fun isComplete(itemId: String): Boolean
    suspend fun markComplete(campaignId: String, itemId: String)
    suspend fun savedFile(itemId: String, key: String): String?
    /** [path] est relatif au dossier du post, [folder] à la racine choisie. */
    suspend fun saveFile(itemId: String, key: String, path: String, folder: String)
    suspend fun isExtracted(itemId: String, key: String): Boolean
    suspend fun saveArchive(itemId: String, key: String, paths: List<String>)
    suspend fun cursor(campaignId: String): String?
    suspend fun saveCursor(campaignId: String, next: String?)
    suspend fun begin(campaignId: String)

    /** Une reprise relit la page en cours : ses compteurs repartent de l'état du dernier curseur. */
    suspend fun rewindToCursor(campaignId: String)
    suspend fun setTotal(campaignId: String, total: Int)
    suspend fun count(campaignId: String, posts: Int = 0, files: Int = 0, skipped: Int = 0, failed: Int = 0)
    suspend fun addIssue(campaignId: String, text: String)
    suspend fun issues(campaignId: String): List<String>
    suspend fun stats(campaignId: String): RunStats
    suspend fun isActive(campaignId: String): Boolean
    suspend fun finishSelected(entryId: String, postId: String, key: String)
}

/** Média choisi dans la galerie, en attente de téléchargement. */
data class SelectedMedia(
    val postId: String,
    val postTitle: String,
    val publishedAt: String?,
    val asset: RemoteAsset,
)

/** Convertit un flux HLS en MP4 local ; une erreur est une vidéo perdue, pas un arrêt général. */
fun interface HlsConverter {
    suspend fun convert(url: String, output: File)
}

class RunInterrupted : CancellationException("Téléchargement interrompu")

class CreatorDownloader(
    private val api: PatreonApi,
    private val http: PatreonHttp,
    private val ledger: DownloadLedger,
    private val root: OutputDir,
    private val hls: HlsConverter,
    private val tempDir: File,
    private val keepArchives: Boolean = true,
    private val concurrency: Int = 3,
) {
    /** Lève [RunInterrupted] si l'entrée n'est plus active (pause, retrait de la file). */
    suspend fun run(campaignId: String, creatorName: String) {
        val creatorFolder = FileNames.sanitize(creatorName, "Créateur $campaignId")
        val creatorDir = root.child(creatorFolder)
        var next = ledger.cursor(campaignId)
        if (next == null) ledger.begin(campaignId) else ledger.rewindToCursor(campaignId)
        val postsDir by lazy { creatorDir.child("posts") }
        do {
            val page = api.posts(campaignId, next)
            page.total?.let { ledger.setTotal(campaignId, it) }
            page.items.forEach { post ->
                checkActive(campaignId)
                processPost(campaignId, post, postsDir, "$creatorFolder/posts")
                ledger.count(campaignId, posts = 1)
            }
            next = page.next
            ledger.saveCursor(campaignId, next)
        } while (next != null)
        downloadShop(campaignId, creatorDir, creatorFolder)
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        creatorDir.writeText(
            "rapport.txt",
            PostWriter.report(creatorName, ledger.stats(campaignId), ledger.issues(campaignId).distinct(), stamp),
        )
    }

    /** Télécharge les médias choisis dans la galerie, rangés comme un téléchargement complet. */
    suspend fun runSelection(entryId: String, creatorName: String, items: List<SelectedMedia>) {
        val creatorFolder = FileNames.sanitize(creatorName, "Créateur")
        val postsDir = root.child(creatorFolder).child("posts")
        items.groupBy { it.postId }.values.forEach { media ->
            checkActive(entryId)
            val first = media.first()
            val folder = FileNames.postFolder(first.postTitle, first.publishedAt, first.postId)
            val location = "$creatorFolder/posts/$folder"
            downloadAssets(entryId, first.postId, first.postTitle, media.map { it.asset }, postsDir.child(folder), location) { asset ->
                ledger.finishSelected(entryId, first.postId, asset.key)
            }
        }
    }

    private suspend fun checkActive(campaignId: String) {
        if (!ledger.isActive(campaignId)) throw RunInterrupted()
    }

    private suspend fun processPost(campaignId: String, post: PatreonPost, postsDir: OutputDir, postsFolder: String) {
        if (ledger.isComplete(post.id)) return
        if (!post.canView) {
            ledger.count(campaignId, skipped = 1)
            ledger.addIssue(campaignId, "Verrouillé pour ton palier : ${post.title}")
            return
        }
        val folder = FileNames.postFolder(post.title, post.publishedAt, post.id)
        val dir = postsDir.child(folder)
        val complete = downloadAssets(campaignId, post.id, post.title, post.assets, dir, "$postsFolder/$folder")
        if (post.links.isNotEmpty()) write(dir, "links.txt", post.links.joinToString("\n", postfix = "\n"))
        if (complete) ledger.markComplete(campaignId, post.id)
    }

    private suspend fun downloadShop(campaignId: String, creatorDir: OutputDir, creatorFolder: String) {
        var next: String? = null
        try {
            do {
                val page = api.products(campaignId, next)
                page.items.filter { it.accessible }.forEach { product ->
                    checkActive(campaignId)
                    processProduct(campaignId, product, creatorDir, creatorFolder)
                }
                next = page.next
            } while (next != null)
        } catch (error: HttpStatusException) {
            // Beaucoup de créateurs n'ont pas de boutique : cela ne doit pas faire échouer les posts.
            if (error.code != 404) ledger.addIssue(campaignId, "Boutique non lue (HTTP ${error.code})")
        }
    }

    private suspend fun processProduct(campaignId: String, product: ShopProduct, creatorDir: OutputDir, creatorFolder: String) {
        val itemId = "product:${product.id}"
        if (ledger.isComplete(itemId)) return
        val folder = FileNames.postFolder(product.name, null, product.id)
        val dir = creatorDir.child("shop").child(folder)
        val location = "$creatorFolder/shop/$folder"
        if (downloadAssets(campaignId, itemId, product.name, product.assets, dir, location)) ledger.markComplete(campaignId, itemId)
    }

    private suspend fun downloadAssets(
        campaignId: String,
        itemId: String,
        title: String,
        assets: List<RemoteAsset>,
        dir: OutputDir,
        location: String,
        afterEach: suspend (RemoteAsset) -> Unit = {},
    ): Boolean = coroutineScope {
        val permits = Semaphore(concurrency)
        val names = Mutex()
        val reserved = HashSet<String>()
        val results = assets.map { asset ->
            async {
                permits.withPermit {
                    downloadAsset(campaignId, itemId, title, asset, dir, location) { wanted, target ->
                        names.withLock {
                            FileNames.unique(wanted) { "${asset.kind.folder}/$it" in reserved || target.exists(it) }
                                .also { reserved += "${asset.kind.folder}/$it" }
                        }
                    }.also { afterEach(asset) }
                }
            }
        }.awaitAll()
        results.none { it.failed }
    }

    private class AssetResult(val failed: Boolean = false)

    private suspend fun downloadAsset(
        campaignId: String,
        itemId: String,
        title: String,
        asset: RemoteAsset,
        itemDir: OutputDir,
        location: String,
        allocate: suspend (String, OutputDir) -> String,
    ): AssetResult {
        ledger.savedFile(itemId, asset.key)?.let { path ->
            // Interrompu entre l'enregistrement du ZIP et la fin de son extraction.
            extractIfArchive(campaignId, itemId, title, asset, itemDir, path)
            return AssetResult()
        }
        checkActive(campaignId)
        val folder = asset.kind.folder
        return try {
            val name = if (asset.kind == AssetKind.VIDEO_HLS) {
                saveHls(asset, itemDir, allocate) ?: run {
                    ledger.count(campaignId, skipped = 1)
                    ledger.addIssue(campaignId, "Vidéo protégée par DRM ignorée : $title")
                    return AssetResult()
                }
            } else {
                saveFile(asset, itemDir.child(folder), allocate)
            }
            val path = "$folder/$name"
            ledger.saveFile(itemId, asset.key, path, location)
            ledger.count(campaignId, files = 1)
            extractIfArchive(campaignId, itemId, title, asset, itemDir, path)
            AssetResult()
        } catch (error: HttpStatusException) {
            ledger.count(campaignId, failed = 1)
            ledger.addIssue(campaignId, "Échec HTTP ${error.code} : $title")
            AssetResult(failed = true)
        } catch (error: HlsFailure) {
            ledger.count(campaignId, failed = 1)
            ledger.addIssue(campaignId, "Vidéo non convertie : $title (${error.message})")
            AssetResult(failed = true)
        }
    }

    /** Une archive illisible reste enregistrée telle quelle : ce n'est pas un échec de téléchargement. */
    private suspend fun extractIfArchive(
        campaignId: String,
        itemId: String,
        title: String,
        asset: RemoteAsset,
        itemDir: OutputDir,
        path: String,
    ) {
        if (!ArchiveExtractor.isArchive(path) || ledger.isExtracted(itemId, asset.key)) return
        try {
            val paths = ArchiveExtractor.extract(itemDir, path) { checkActive(campaignId) }
            ledger.saveArchive(itemId, asset.key, paths)
            if (!keepArchives) itemDir.child(path.substringBeforeLast('/')).delete(path.substringAfterLast('/'))
        } catch (error: ArchiveException) {
            ledger.addIssue(campaignId, "Archive non extraite : $title (${error.message})")
        }
    }

    private suspend fun saveFile(
        asset: RemoteAsset,
        target: OutputDir,
        allocate: suspend (String, OutputDir) -> String,
    ): String {
        val response = http.open(Request.Builder().url(asset.url).build())
        return response.use {
            val wanted = asset.name
                ?: FileNames.fromContentDisposition(it.header("Content-Disposition"))
                ?: asset.url.substringBefore('?').substringAfterLast('/')
            val withExtension = FileNames.sanitize(wanted).let { safe ->
                if ('.' in safe) safe else safe + FileNames.extensionForMime(it.header("Content-Type"))
            }
            val name = allocate(withExtension, target)
            streamToPart(target, name) { output ->
                it.body!!.byteStream().use { input -> copyInto(input, output) }
            }
            name
        }
    }

    /** `null` si la vidéo est protégée par DRM. */
    private suspend fun saveHls(
        asset: RemoteAsset,
        itemDir: OutputDir,
        allocate: suspend (String, OutputDir) -> String,
    ): String? {
        if (isDrm(asset.url)) return null
        val target = itemDir.child(asset.kind.folder)
        val temp = File.createTempFile("hls", ".mp4", tempDir)
        try {
            try {
                hls.convert(asset.url, temp)
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                throw error
            } catch (error: Exception) {
                throw HlsFailure(error.message ?: "erreur inconnue")
            }
            val stem = FileNames.sanitize(asset.name, "video").substringBeforeLast('.')
            val name = allocate("$stem.mp4", target)
            streamToPart(target, name) { output ->
                temp.inputStream().use { input -> copyInto(input, output) }
            }
            return name
        } finally {
            temp.delete()
        }
    }

    private suspend fun isDrm(url: String): Boolean {
        val master = fetchText(url) ?: return false
        if (HlsManifest.isDrmProtected(master)) return true
        val variant = HlsManifest.firstVariant(master) ?: return false
        val resolved = url.toHttpUrlOrNull()?.resolve(variant) ?: return false
        return fetchText(resolved.toString())?.let(HlsManifest::isDrmProtected) == true
    }

    private suspend fun fetchText(url: String): String? = try {
        val request = Request.Builder().url(url).header("Referer", http.base.toString()).build()
        http.open(request).use { response -> withContext(Dispatchers.IO) { response.body!!.string() } }
    } catch (_: HttpStatusException) {
        null
    }

    private suspend fun streamToPart(target: OutputDir, name: String, copy: (java.io.OutputStream) -> Unit) {
        val part = "$name.part"
        withContext(Dispatchers.IO) {
            try {
                val output = try {
                    target.openOutput(part)
                } catch (error: StorageException) {
                    throw error
                } catch (error: Exception) {
                    throw StorageException("Écriture impossible dans le dossier choisi", error)
                }
                output.use(copy)
                target.rename(part, name)
            } catch (error: Throwable) {
                runCatching { target.delete(part) }
                throw error
            }
        }
    }

    private fun copyInto(input: java.io.InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            try {
                output.write(buffer, 0, read)
            } catch (error: IOException) {
                throw StorageException("Écriture impossible dans le dossier choisi", error)
            }
        }
    }

    private suspend fun write(dir: OutputDir, name: String, text: String) = withContext(Dispatchers.IO) {
        try {
            dir.writeText(name, text)
        } catch (error: StorageException) {
            throw error
        } catch (error: Exception) {
            throw StorageException("Écriture impossible dans le dossier choisi", error)
        }
    }

    private class HlsFailure(message: String) : Exception(message)
}
