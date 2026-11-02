package com.patreondl.app.download

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.datasource.DataSourceBitmapLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Assemble le flux HLS en MP4 sans réencodage ; Transformer choisit la meilleure qualité. */
@OptIn(UnstableApi::class)
class Media3HlsConverter(
    private val context: Context,
    private val referer: String,
    private val userAgent: String,
) : HlsConverter {

    override suspend fun convert(url: String, output: File) = withContext(Dispatchers.Main) {
        val dataSource = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(mapOf("Referer" to referer))
            .setAllowCrossProtocolRedirects(true)
        val assetLoader = DefaultAssetLoaderFactory(
            context,
            DefaultDecoderFactory.Builder(context).build(),
            Clock.DEFAULT,
            DefaultMediaSourceFactory(context).setDataSourceFactory(dataSource),
            DataSourceBitmapLoader.Builder(context).build(),
        )
        val item = MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build()
        suspendCancellableCoroutine<Unit> { continuation ->
            val transformer = Transformer.Builder(context)
                .setAssetLoaderFactory(assetLoader)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        continuation.resume(Unit)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        // Une coupure réseau doit reprendre plus tard, pas compter la vidéo comme perdue.
                        val error = if (exportException.errorCode in NETWORK_ERRORS) {
                            IOException(exportException.errorCodeName, exportException)
                        } else {
                            IllegalStateException(exportException.errorCodeName, exportException)
                        }
                        continuation.resumeWithException(error)
                    }
                })
                .build()
            continuation.invokeOnCancellation {
                context.mainExecutor.execute { transformer.cancel() }
            }
            transformer.start(EditedMediaItem.Builder(item).build(), output.absolutePath)
        }
    }

    private companion object {
        val NETWORK_ERRORS = setOf(
            ExportException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            ExportException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        )
    }
}
