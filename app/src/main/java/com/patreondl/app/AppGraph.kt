package com.patreondl.app

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import androidx.room.Room
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.patreondl.app.api.PatreonApi
import com.patreondl.app.api.PatreonHttp
import com.patreondl.app.auth.SessionStore
import com.patreondl.app.data.AppDatabase
import com.patreondl.app.data.CreatorsRepository
import com.patreondl.app.data.AppSettings
import com.patreondl.app.data.MIGRATION_1_2
import com.patreondl.app.data.MIGRATION_2_3
import com.patreondl.app.data.RoomLedger
import com.patreondl.app.download.DownloadQueue
import com.patreondl.app.download.Media3HlsConverter
import com.patreondl.app.media.LocalMedia
import com.patreondl.app.media.ThumbFetcher
import com.patreondl.app.media.ThumbKeyer
import com.patreondl.app.media.ThumbnailStore
import com.patreondl.app.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath

/** Dépendances de l'app, créées une seule fois et partagées entre l'interface et le worker. */
class AppGraph(context: Context) {
    val baseUrl: String = BuildConfig.PATREON_BASE_URL

    // Le user-agent de la WebView : celui avec lequel le cookie a été obtenu.
    private val userAgent: String = WebSettings.getDefaultUserAgent(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val session = SessionStore(context)
    val settings = AppSettings(context)
    val database: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "patreondl.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
        .build()
    val http = PatreonHttp(baseUrl, userAgent, cookie = { session.cookie })
    val api = PatreonApi(http)
    val ledger = RoomLedger(database.dao())
    val hls = Media3HlsConverter(context, http.base.toString(), userAgent)
    val creators = CreatorsRepository(api, database.dao())
    val queue = DownloadQueue(context, database.dao())
    val local = LocalMedia(context, session.folder)
    val thumbnails = ThumbnailStore(context, http.client, local)
    val updater = Updater(context, settings, scope, BuildConfig.UPDATE_BASE_URL, BuildConfig.VERSION_NAME)

    init {
        runBlocking {
            session.load()
            settings.load()
        }
        scope.launch(Dispatchers.IO) { thumbnails.trim() }
    }
}

class PatreonDlApp : Application(), SingletonImageLoader.Factory {
    val graph: AppGraph by lazy { AppGraph(this) }

    /** Les vignettes passent par le même client : le cookie ne part que vers Patreon. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(ThumbKeyer)
            add(ThumbFetcher.Factory { graph.thumbnails })
            add(OkHttpNetworkFetcherFactory(callFactory = { graph.http.client }))
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("images").toOkioPath())
                .maxSizeBytes(500L * 1024 * 1024)
                .build()
        }
        .build()
}

val Context.graph: AppGraph get() = (applicationContext as PatreonDlApp).graph
