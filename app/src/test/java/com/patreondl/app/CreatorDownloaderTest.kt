package com.patreondl.app

import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.PatreonApi
import com.patreondl.app.api.RemoteAsset
import com.patreondl.app.api.PatreonHttp
import com.patreondl.app.download.CreatorDownloader
import com.patreondl.app.download.DownloadLedger
import com.patreondl.app.download.PlainDir
import com.patreondl.app.download.RunInterrupted
import com.patreondl.app.download.RunStats
import com.patreondl.app.download.SelectedMedia
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class FakeLedger : DownloadLedger {
    val complete = HashSet<String>()
    val files = HashMap<Pair<String, String>, String>()
    var cursor: String? = null
    var stats = RunStats()
    val issues = ArrayList<String>()
    var activeChecksLeft = Int.MAX_VALUE

    override suspend fun isComplete(itemId: String) = itemId in complete
    override suspend fun markComplete(campaignId: String, itemId: String) { complete += itemId }
    override suspend fun savedFile(itemId: String, key: String) = synchronized(files) { files[itemId to key] }
    override suspend fun saveFile(itemId: String, key: String, path: String, folder: String) {
        synchronized(files) { files[itemId to key] = path }
        synchronized(folders) { folders += folder }
    }
    val folders = HashSet<String>()
    val archives = HashMap<Pair<String, String>, List<String>>()
    override suspend fun isExtracted(itemId: String, key: String) = (itemId to key) in archives
    override suspend fun saveArchive(itemId: String, key: String, paths: List<String>) { archives[itemId to key] = paths }
    override suspend fun cursor(campaignId: String) = cursor
    override suspend fun saveCursor(campaignId: String, next: String?) { cursor = next }
    override suspend fun begin(campaignId: String) { stats = RunStats(); issues.clear() }
    var rewound = false
    override suspend fun rewindToCursor(campaignId: String) { rewound = true }
    override suspend fun setTotal(campaignId: String, total: Int) = Unit
    override suspend fun count(campaignId: String, posts: Int, files: Int, skipped: Int, failed: Int) = synchronized(this) {
        stats = RunStats(stats.posts + posts, stats.files + files, stats.skipped + skipped, stats.failed + failed)
    }
    override suspend fun addIssue(campaignId: String, text: String) { synchronized(issues) { issues += text } }
    override suspend fun issues(campaignId: String) = issues.toList()
    override suspend fun stats(campaignId: String) = stats
    override suspend fun isActive(campaignId: String) = synchronized(this) { activeChecksLeft-- > 0 }
    val finished = ArrayList<String>()
    override suspend fun finishSelected(entryId: String, postId: String, key: String) { synchronized(finished) { finished += key } }
}

class CreatorDownloaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<String>()
    private val failing = HashSet<String>()
    private lateinit var ledger: FakeLedger
    private lateinit var output: File

    private val pageOne by lazy {
        """
        {"data":[
          {"id":"1","type":"post","attributes":{"title":"Premier / post","published_at":"2026-10-14T10:00:00.000+00:00",
             "content":"<p>Texte</p><img src=\"${url("/cdn/inline.png")}\">","current_user_can_view":true,
             "embed":{"url":"https://youtu.be/abc"}},
           "relationships":{"images":{"data":[{"id":"m1","type":"media"}]},"attachments_media":{"data":[{"id":"m2","type":"media"}]}}},
          {"id":"2","type":"post","attributes":{"title":"Verrouillé","current_user_can_view":false}}
         ],
         "included":[
           {"id":"m1","type":"media","attributes":{"download_url":"${url("/cdn/image.jpg")}","file_name":"image.jpg"}},
           {"id":"m2","type":"media","attributes":{"download_url":"${url("/cdn/doc.pdf")}","file_name":"../doc.pdf"}}
         ],
         "links":{"next":"${url("/api/posts?page=2")}"},"meta":{"pagination":{"total":3}}}
        """
    }

    private val pageTwo by lazy {
        """
        {"data":[{"id":"3","type":"post","attributes":{"title":"Vidéo","current_user_can_view":true,
           "post_file":{"url":"${url("/cdn/drm.m3u8")}","name":"v.mp4"}}}],
         "meta":{"pagination":{"total":3}}}
        """
    }

    private fun url(path: String) = server.url(path).toString()

    @Before
    fun setUp() {
        ledger = FakeLedger()
        output = temp.newFolder("sortie")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!
                requests += path
                return when {
                    path.substringBefore('?') in failing -> MockResponse().setResponseCode(404)
                    path.contains("/products") -> MockResponse().setResponseCode(404)
                    path.startsWith("/api/posts?page=2") -> MockResponse().setBody(pageTwo)
                    path.startsWith("/api/posts") -> MockResponse().setBody(pageOne)
                    path == "/cdn/drm.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://k\"\na.ts")
                    path == "/cdn/pack.zip" -> MockResponse().setBody(okio.Buffer().write(zipBytes()))
                    else -> MockResponse().setBody("contenu de $path")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun downloader(): CreatorDownloader {
        val http = PatreonHttp(url("/").trimEnd('/'), "test", { "session_id=s" }, 0, 1)
        return CreatorDownloader(
            api = PatreonApi(http),
            http = http,
            ledger = ledger,
            root = PlainDir(output),
            hls = { _, _ -> error("une vidéo DRM ne doit pas être convertie") },
            tempDir = temp.newFolder(),
        )
    }

    private fun run() = runBlocking { downloader().run("c", "Créateur") }

    private val postDir get() = File(output, "Créateur/posts/2026-10-14 - Premier post (1)")

    @Test
    fun downloadsFilesWritesPostsAndReports() {
        run()
        assertEquals("contenu de /cdn/image.jpg", File(postDir, "images/image.jpg").readText())
        assertEquals("contenu de /cdn/inline.png", File(postDir, "images/inline.png").readText())
        assertEquals("contenu de /cdn/doc.pdf", File(postDir, "attachments/doc.pdf").readText())
        assertEquals("https://youtu.be/abc\n", File(postDir, "links.txt").readText())
        assertFalse(output.walk().any { it.extension == "html" || it.extension == "json" })

        assertEquals(RunStats(posts = 3, files = 3, skipped = 2, failed = 0), ledger.stats)
        val report = File(output, "Créateur/rapport.txt").readText()
        assertTrue(report.contains("Verrouillé pour ton palier : Verrouillé"))
        assertTrue(report.contains("Vidéo protégée par DRM ignorée : Vidéo"))
        assertFalse(output.walk().any { it.name.endsWith(".part") })
        assertFalse(File(output, "Créateur/posts/Vidéo (3)/video").exists())
    }

    @Test
    fun drmVideoCountsAsHandledAndLockedPostIsRecheckedNextTime() {
        run()
        assertTrue("1" in ledger.complete)
        assertTrue("3" in ledger.complete)
        assertFalse("2" in ledger.complete)
    }

    @Test
    fun secondRunDownloadsNothingAgain() {
        run()
        requests.clear()
        run()
        assertTrue(requests.none { it.startsWith("/cdn/image") || it.startsWith("/cdn/doc") || it.startsWith("/cdn/inline") })
        assertEquals(0, ledger.stats.files)
        assertFalse(File(postDir, "images/image (2).jpg").exists())
    }

    @Test
    fun failedFileIsReportedAndRetriedOnNextRunWithoutRefetchingTheOthers() {
        failing += "/cdn/doc.pdf"
        run()
        assertEquals(1, ledger.stats.failed)
        assertFalse("1" in ledger.complete)
        assertTrue(File(output, "Créateur/rapport.txt").readText().contains("Échec HTTP 404 : Premier / post"))
        assertTrue(File(postDir, "images/image.jpg").exists())

        failing.clear()
        requests.clear()
        run()
        assertTrue("1" in ledger.complete)
        assertEquals(listOf("/cdn/doc.pdf"), requests.filter { it.startsWith("/cdn/") && !it.contains("m3u8") })
        assertEquals("contenu de /cdn/doc.pdf", File(postDir, "attachments/doc.pdf").readText())
    }

    @Test
    fun interruptedRunResumesFromSavedCursor() {
        ledger.cursor = url("/api/posts?page=2")
        run()
        assertFalse(requests.any { it.startsWith("/api/posts") && !it.contains("page=2") })
        assertTrue("3" in ledger.complete)
        assertEquals(null, ledger.cursor)
        assertTrue(ledger.rewound)
    }

    @Test
    fun selectionDownloadsOnlyChosenMediaAndAFullRunSkipsThem() {
        val http = PatreonHttp(url("/").trimEnd('/'), "test", { null }, 0, 1)
        val chosen = SelectedMedia(
            postId = "1",
            postTitle = "Premier / post",
            publishedAt = "2026-10-14T10:00:00.000+00:00",
            asset = RemoteAsset(listOf("media:m1"), url("/cdn/image.jpg"), "image.jpg", AssetKind.IMAGE),
        )
        val downloader = CreatorDownloader(PatreonApi(http), http, ledger, PlainDir(output), { _, _ -> }, temp.newFolder())
        runBlocking { downloader.runSelection("c#selection", "Créateur", listOf(chosen)) }

        assertEquals("contenu de /cdn/image.jpg", File(postDir, "images/image.jpg").readText())
        assertFalse(File(postDir, "attachments").exists())
        assertEquals(listOf("media:m1"), ledger.finished)

        requests.clear()
        run()
        assertFalse(requests.contains("/cdn/image.jpg"))
        assertTrue(requests.contains("/cdn/doc.pdf"))
        assertFalse(File(postDir, "images/image (2).jpg").exists())
    }

    private fun zipBytes(): ByteArray = java.io.ByteArrayOutputStream().also { bytes ->
        java.util.zip.ZipOutputStream(bytes).use {
            it.putNextEntry(java.util.zip.ZipEntry("1.png"))
            it.write(1)
            it.closeEntry()
        }
    }.toByteArray()

    private fun runArchive(keep: Boolean) {
        val http = PatreonHttp(url("/").trimEnd('/'), "test", { null }, 0, 1)
        val media = SelectedMedia("1", "T", null, RemoteAsset(listOf("media:z"), url("/cdn/pack.zip"), "pack.zip", AssetKind.ARCHIVE))
        val downloader = CreatorDownloader(PatreonApi(http), http, ledger, PlainDir(output), { _, _ -> }, temp.newFolder(), keep)
        runBlocking { downloader.runSelection("c#selection", "Créateur", listOf(media)) }
    }

    @Test
    fun zipIsExtractedAndKeptOrNot() {
        val folder = File(output, "Créateur/posts/T (1)/attachments")
        runArchive(keep = true)
        assertEquals(listOf("attachments/pack/1.png"), ledger.archives["1" to "media:z"])
        assertEquals(setOf("Créateur/posts/T (1)"), ledger.folders)
        assertTrue(File(folder, "pack/1.png").exists())
        assertTrue(File(folder, "pack.zip").exists())

        // Extraction interrompue : elle reprend sans retélécharger le ZIP.
        ledger.archives.clear()
        requests.clear()
        runArchive(keep = false)
        assertTrue(requests.isEmpty())
        assertEquals(listOf("attachments/pack/1.png"), ledger.archives["1" to "media:z"])
        assertFalse(File(folder, "pack.zip").exists())
        assertTrue(File(folder, "pack/1.png").exists())
    }

    @Test
    fun pauseStopsTheRunBeforeTheNextPost() {
        ledger.activeChecksLeft = 0
        assertThrows(RunInterrupted::class.java) { run() }
        assertFalse(requests.any { it.startsWith("/cdn/") })
    }

    @Test
    fun fileRefusedByTheCdnNeverLeavesAPartFile() {
        failing += "/cdn/image.jpg"
        run()
        assertFalse(output.walk().any { it.name.endsWith(".part") })
    }
}
