package com.patreondl.app

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import androidx.room.Room
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.patreondl.app.api.PatreonApi
import com.patreondl.app.api.PatreonHttp
import com.patreondl.app.auth.SessionStore
import com.patreondl.app.data.AppDatabase
import com.patreondl.app.data.CreatorsRepository
import com.patreondl.app.data.MIGRATION_1_2
import com.patreondl.app.data.RoomLedger
import com.patreondl.app.download.DownloadQueue
import com.patreondl.app.download.Media3HlsConverter
import kotlinx.coroutines.runBlocking

/** Dépendances de l'app, créées une seule fois et partagées entre l'interface et le worker. */
class AppGraph(context: Context) {
    val baseUrl: String = BuildConfig.PATREON_BASE_URL

    // Le user-agent de la WebView : celui avec lequel le cookie a été obtenu.
    private val userAgent: String = WebSettings.getDefaultUserAgent(context)

    val session = SessionStore(context)
    val database: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "patreondl.db")
        .addMigrations(MIGRATION_1_2)
        .build()
    val http = PatreonHttp(baseUrl, userAgent, cookie = { session.cookie })
    val api = PatreonApi(http)
    val ledger = RoomLedger(database.dao())
    val hls = Media3HlsConverter(context, http.base.toString(), userAgent)
    val creators = CreatorsRepository(api, database.dao())
    val queue = DownloadQueue(context, database.dao())

    init {
        runBlocking { session.load() }
    }
}

class PatreonDlApp : Application(), SingletonImageLoader.Factory {
    val graph: AppGraph by lazy { AppGraph(this) }

    /** Les vignettes passent par le même client : le cookie ne part que vers Patreon. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { graph.http.client })) }
        .build()
}

val Context.graph: AppGraph get() = (applicationContext as PatreonDlApp).graph
