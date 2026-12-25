package com.patreondl.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Vignette d'un média. [key] est stable, contrairement aux adresses signées de Patreon. */
data class MediaThumb(val key: String, val url: String?, val localPath: String?, val isVideo: Boolean)

/**
 * Cache de vignettes sur disque : une petite image par média, tirée du fichier déjà téléchargé
 * quand il existe, sinon de Patreon.
 */
class ThumbnailStore(private val context: Context, client: OkHttpClient, private val local: LocalMedia) {
    private val directory = File(context.cacheDir, "thumbnails")
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val decoding = Semaphore(3)

    // Cinq requêtes par hôte (réglage d'origine) ne suivent pas un défilement rapide.
    private val client = client.newBuilder().dispatcher(Dispatcher().apply { maxRequestsPerHost = 16 }).build()

    suspend fun file(thumb: MediaThumb): File? {
        val file = File(directory, hash(thumb.key))
        if (isCached(file)) return file
        return locks.getOrPut(thumb.key) { Mutex() }.withLock {
            if (isCached(file) || fromLocal(thumb, file) || fromNetwork(thumb, file)) file else null
        }
    }

    private fun isCached(file: File): Boolean {
        val age = System.currentTimeMillis() - file.lastModified()
        if (!file.exists()) return false
        // La date sert à savoir quoi supprimer en premier ; un rafraîchissement par jour suffit.
        if (age > DAY_MS) file.setLastModified(System.currentTimeMillis())
        return true
    }

    private suspend fun fromLocal(thumb: MediaThumb, target: File): Boolean {
        val uri = thumb.localPath?.let(local::uri) ?: return false
        return decoding.withPermit {
            withContext(Dispatchers.IO) {
                val bitmap = runCatching { if (thumb.isVideo) videoFrame(uri) else decode(uri) }.getOrNull()
                bitmap != null && save(bitmap, target)
            }
        }
    }

    private suspend fun fromNetwork(thumb: MediaThumb, target: File): Boolean {
        val url = thumb.url ?: return false
        return client.newCall(Request.Builder().url(url).build()).await().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            withContext(Dispatchers.IO) {
                val part = File.createTempFile("thumb", ".part", ready())
                try {
                    part.outputStream().use { response.body!!.byteStream().copyTo(it) }
                    if (part.length() <= MAX_RAW_BYTES) {
                        part.renameTo(target)
                    } else {
                        val bitmap = decoding.withPermit { runCatching { decode(Uri.fromFile(part)) }.getOrNull() }
                        bitmap != null && save(bitmap, target)
                    }
                } finally {
                    part.delete()
                }
            }
        }
    }

    private fun decode(uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = SIZE.toFloat() / minOf(info.size.width, info.size.height)
                if (scale < 1f) {
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = (minOf(options.outWidth, options.outHeight) / SIZE).coerceAtLeast(1)
        options.inJustDecodeBounds = false
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    private fun videoFrame(uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val frame = retriever.getFrameAtTime(1_000_000) ?: retriever.frameAtTime ?: return null
            val scale = SIZE.toFloat() / minOf(frame.width, frame.height)
            if (scale >= 1f) return frame
            return Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true)
        } finally {
            retriever.release()
        }
    }

    private fun save(bitmap: Bitmap, target: File): Boolean {
        val part = File.createTempFile("thumb", ".part", ready())
        return try {
            @Suppress("DEPRECATION")
            part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP, 80, it) } && part.renameTo(target)
        } finally {
            part.delete()
        }
    }

    private fun ready(): File = directory.apply { mkdirs() }

    fun size(): Long = directory.listFiles().orEmpty().sumOf { it.length() }

    fun clear() {
        directory.listFiles().orEmpty().forEach { it.delete() }
    }

    /** Supprime les vignettes les plus anciennes quand le cache devient trop gros. */
    fun trim() {
        var total = size()
        if (total <= MAX_CACHE_BYTES) return
        directory.listFiles().orEmpty().sortedBy { it.lastModified() }.forEach { file ->
            if (total <= MAX_CACHE_BYTES * 3 / 4) return
            total -= file.length()
            file.delete()
        }
    }

    private fun hash(key: String): String =
        MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Contrairement à `execute()`, l'annulation d'une vignette sortie de l'écran libère tout de suite la connexion. */
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) =
                continuation.resume(response) { _, value, _ -> value.close() }
        })
    }

    private companion object {
        const val SIZE = 360
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val MAX_RAW_BYTES = 200L * 1024
        const val MAX_CACHE_BYTES = 400L * 1024 * 1024
    }
}

class ThumbFetcher(private val thumb: MediaThumb, private val store: () -> ThumbnailStore) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val file = store().file(thumb) ?: throw IOException("Pas de vignette")
        return SourceFetchResult(ImageSource(file.toOkioPath(), FileSystem.SYSTEM), null, DataSource.DISK)
    }

    class Factory(private val store: () -> ThumbnailStore) : Fetcher.Factory<MediaThumb> {
        override fun create(data: MediaThumb, options: Options, imageLoader: ImageLoader): Fetcher = ThumbFetcher(data, store)
    }
}

object ThumbKeyer : Keyer<MediaThumb> {
    override fun key(data: MediaThumb, options: Options): String = memoryKey(data)
    fun memoryKey(thumb: MediaThumb): String = "thumb:" + thumb.key
}

/** Met les vignettes en cache avant qu'elles n'arrivent à l'écran, sans gêner celles qui y sont déjà. */
suspend fun ThumbnailStore.prefetch(thumbs: List<MediaThumb>) = coroutineScope {
    val permits = Semaphore(6)
    thumbs.forEach { thumb ->
        permits.acquire()
        launch {
            try {
                file(thumb)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Une vignette ratée sera redemandée à l'affichage.
            } finally {
                permits.release()
            }
        }
    }
}
