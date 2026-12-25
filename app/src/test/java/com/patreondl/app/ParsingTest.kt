package com.patreondl.app

import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.JsonApiDocument
import com.patreondl.app.api.PatreonParser
import com.patreondl.app.api.Tiptap
import com.patreondl.app.download.FileNames
import com.patreondl.app.download.HlsManifest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HASH = "0123456789abcdef0123456789abcdef"

class ParsingTest {
    private fun document(text: String) = JsonApiDocument(Json.parseToJsonElement(text).jsonObject)

    @Test
    fun creatorsComeFromActiveMemberships() {
        val creators = PatreonParser.creators(
            document(
                """
                {"data":{"id":"1","type":"user","relationships":{"active_memberships":{"data":[
                  {"id":"m1","type":"member"},{"id":"m2","type":"member"}]}}},
                 "included":[
                  {"id":"m1","type":"member","attributes":{"is_free_member":true},"relationships":{"campaign":{"data":{"id":"c1","type":"campaign"}}}},
                  {"id":"m2","type":"member","attributes":{"is_free_member":false},"relationships":{"campaign":{"data":{"id":"c2","type":"campaign"}}}},
                  {"id":"c1","type":"campaign","attributes":{"name":"Zeta","avatar_photo_url":"https://x/z.png"}},
                  {"id":"c2","type":"campaign","attributes":{"name":"alpha"}}
                 ]}
                """,
            ),
        )
        assertEquals(listOf("alpha", "Zeta"), creators.map { it.name })
        assertTrue(creators[1].isFree)
        assertEquals("https://x/z.png", creators[1].avatarUrl)
    }

    @Test
    fun postAssetsAreClassifiedAndDeduplicated() {
        val page = PatreonParser.posts(
            document(
                """
                {"data":[{"id":"10","type":"post","attributes":{
                   "title":"T","current_user_can_view":true,"published_at":"2026-10-14T10:00:00.000+00:00",
                   "content":"<p>x</p><figure><img src=\"https://cdn/p/$HASH/a.png?token=2\" data-media-id=\"m1\"></figure><img src=\"https://cdn/other.png?a=1&amp;b=2\">",
                   "image":{"large_url":"https://cdn/p/$HASH/large.png?token=3"},
                   "post_metadata":{"image_order":["m2","m1"]},
                   "embed":{"url":"https://youtu.be/abc"},
                   "post_file":{"url":"https://stream.mux.com/v.m3u8?token=z","name":"film.mp4","media_id":77}
                 },"relationships":{
                   "images":{"data":[{"id":"m1","type":"media"},{"id":"m2","type":"media"}]},
                   "attachments_media":{"data":[{"id":"m3","type":"media"}]},
                   "audio":{"data":{"id":"m4","type":"media"}}
                 }}],
                 "included":[
                  {"id":"m1","type":"media","attributes":{"download_url":"https://cdn/p/$HASH/a.png?token=1","file_name":"a.png"}},
                  {"id":"m2","type":"media","attributes":{"image_urls":{"original":"https://cdn/b.png"},"file_name":"b.png"}},
                  {"id":"m3","type":"media","attributes":{"download_url":"https://www.patreon.com/file?h=1","file_name":"doc.pdf"}},
                  {"id":"m4","type":"media","attributes":{"download_url":"https://cdn/s.mp3","file_name":"s.mp3"}}
                 ],
                 "links":{"next":"https://www.patreon.com/api/posts?page%5Bcursor%5D=abc"},
                 "meta":{"pagination":{"total":42}}}
                """,
            ),
        )
        assertEquals(42, page.total)
        assertEquals("https://www.patreon.com/api/posts?page%5Bcursor%5D=abc", page.next)
        val post = page.items.single()
        assertEquals(listOf("https://youtu.be/abc"), post.links)
        assertEquals(
            listOf(
                "b.png" to AssetKind.IMAGE,
                "a.png" to AssetKind.IMAGE,
                "doc.pdf" to AssetKind.ATTACHMENT,
                "s.mp3" to AssetKind.AUDIO,
                "film.mp4" to AssetKind.VIDEO_HLS,
                null to AssetKind.IMAGE,
            ),
            post.assets.map { it.name to it.kind },
        )
        assertEquals("https://cdn/other.png?a=1&b=2", post.assets.last().url)
        assertEquals("media:77", post.assets[4].key)
    }

    @Test
    fun thumbnailsPreferSmallImagesAndVideosFallBackOnThePoster() {
        val post = PatreonParser.posts(
            document(
                """
                {"data":[{"id":"1","attributes":{
                   "thumbnail":{"large":"https://cdn/poster.jpg"},
                   "post_file":{"url":"https://stream.mux.com/v.m3u8","name":"v.mp4"}
                 },"relationships":{"images":{"data":[{"id":"m","type":"media"}]}}}],
                 "included":[{"id":"m","type":"media","attributes":{"download_url":"https://cdn/o.png","file_name":"o.png",
                   "image_urls":{"thumbnail_large":"https://cdn/t.png","default":"https://cdn/d.png"}}}]}
                """,
            ),
        ).items.single()
        assertEquals("https://cdn/t.png", post.assets[0].thumbnailUrl)
        assertEquals("https://cdn/d.png", post.assets[0].previewUrl)
        assertEquals("https://cdn/o.png", post.assets[0].url)
        assertEquals("https://cdn/poster.jpg", post.assets[1].thumbnailUrl)
    }

    @Test
    fun attachmentsAreClassifiedByTheirRealType() {
        val post = PatreonParser.posts(
            document(
                """
                {"data":[{"id":"1","attributes":{"thumbnail":{"url":"https://cdn/poster.jpg"}},
                  "relationships":{
                    "attachments_media":{"data":[{"id":"a","type":"media"},{"id":"b","type":"media"},{"id":"c","type":"media"},{"id":"d","type":"media"}]},
                    "attachments":{"data":[{"id":"e","type":"attachment"}]}
                  }}],
                 "included":[
                  {"id":"a","type":"media","attributes":{"download_url":"https://cdn/1","file_name":"216a2ff0576526.mp4"}},
                  {"id":"b","type":"media","attributes":{"download_url":"https://cdn/2","file_name":"sans-extension","mimetype":"video/mp4"}},
                  {"id":"c","type":"media","attributes":{"download_url":"https://cdn/3","file_name":"piste.mp3"}},
                  {"id":"d","type":"media","attributes":{"download_url":"https://cdn/4","file_name":"notes.pdf"}},
                  {"id":"e","type":"attachment","attributes":{"url":"https://www.patreon.com/file?h=1","name":"ancien.mov"}}
                 ]}
                """,
            ),
        ).items.single()
        assertEquals(
            listOf(AssetKind.VIDEO_FILE, AssetKind.VIDEO_FILE, AssetKind.AUDIO, AssetKind.ATTACHMENT, AssetKind.VIDEO_FILE).sortedBy { it.name },
            post.assets.map { it.kind }.sortedBy { it.name },
        )
        assertEquals("https://cdn/poster.jpg", post.assets.first { it.name == "piste.mp3" }.thumbnailUrl)
    }

    @Test
    fun zipAttachmentsAndFilesLinkedInTheTextAreFound() {
        val post = PatreonParser.posts(
            document(
                """
                {"data":[{"id":"1","attributes":{
                   "content":"<p><a href=\"https://www.patreon.com/file?h=1&amp;m=55\"><b>pack.zip</b></a> <a href=\"https://www.patreon.com/file?h=1&amp;m=a\">pack a</a> <a href=\"https://www.patreon.com/file?h=1&amp;m=56\">Voir ici.</a> <a href=\"https://example.com/file?h=1&amp;m=57\">x.zip</a></p>"},
                  "relationships":{"attachments_media":{"data":[{"id":"a","type":"media"},{"id":"b","type":"media"}]}}}],
                 "included":[
                  {"id":"a","type":"media","attributes":{"download_url":"https://cdn/1","file_name":"a.ZIP"}},
                  {"id":"b","type":"media","attributes":{"download_url":"https://cdn/2","file_name":"b","mimetype":"application/zip"}}
                 ]}
                """,
            ),
        ).items.single()
        assertEquals(
            listOf("media:a" to AssetKind.ARCHIVE, "media:b" to AssetKind.ARCHIVE, "media:55" to AssetKind.ARCHIVE, "media:56" to AssetKind.ATTACHMENT),
            post.assets.map { it.key to it.kind },
        )
        assertEquals("pack.zip", post.assets[2].name)
        assertEquals("https://www.patreon.com/file?h=1&m=55", post.assets[2].url)
        assertNull(post.assets[3].name)
    }

    @Test
    fun missingViewFlagMeansViewableAndFalseMeansLocked() {
        val page = PatreonParser.posts(
            document("""{"data":[{"id":"1","attributes":{}},{"id":"2","attributes":{"current_user_can_view":false}}]}"""),
        )
        assertTrue(page.items[0].canView)
        assertFalse(page.items[1].canView)
        assertNull(page.next)
    }

    @Test
    fun onlyProductsWithAccessAreAccessible() {
        val page = PatreonParser.products(
            document(
                """
                {"data":[
                  {"id":"p1","type":"product-variant","attributes":{"name":"Pack","access_metadata":[{"access_created_at":"2026-01-01"}]},
                   "relationships":{"content_media":{"data":[{"id":"m","type":"media"}]}}},
                  {"id":"p2","type":"product-variant","attributes":{"name":"Autre","access_metadata":[]}}
                 ],
                 "included":[{"id":"m","type":"media","attributes":{"mimetype":"video/mp4","display":{"url":"https://cdn/v.mp4"},"download_url":"https://404","file_name":"v.mp4"}}]}
                """,
            ),
        )
        assertTrue(page.items[0].accessible)
        assertFalse(page.items[1].accessible)
        assertEquals("https://cdn/v.mp4", page.items[0].assets.single().url)
        assertEquals(AssetKind.VIDEO_FILE, page.items[0].assets.single().kind)
    }

    @Test
    fun tiptapRendersAndEscapes() {
        val html = Tiptap.toHtml(
            """{"type":"doc","content":[{"type":"paragraph","content":[
                {"type":"text","text":"a<b"},{"type":"text","text":"lien","marks":[{"type":"link","attrs":{"href":"https://x"}}]}]},
                {"type":"image","attrs":{"src":"https://cdn/i.png"}}]}""",
        )
        assertEquals("<p>a&lt;b<a href=\"https://x\">lien</a></p><img src=\"https://cdn/i.png\">", html)
        assertNull(Tiptap.toHtml("pas du json {"))
    }

    @Test
    fun fileNamesCannotEscapeTheFolder() {
        assertEquals("etc passwd", FileNames.sanitize("../../etc/passwd").replace("..", "").trim())
        assertFalse(FileNames.sanitize("../../etc/passwd").contains('/'))
        assertEquals("fichier", FileNames.sanitize(".."))
        assertEquals("fichier", FileNames.sanitize(null))
        assertEquals("fichier", FileNames.sanitize("CON.txt"))
        assertEquals("a b.png", FileNames.sanitize("a:\\b.png"))
    }

    @Test
    fun longNamesKeepExtensionAndByteLimit() {
        val name = FileNames.sanitize("é".repeat(200) + ".jpeg")
        assertTrue(name.endsWith(".jpeg"))
        assertTrue(name.toByteArray().size <= 120)
        val folder = FileNames.postFolder("é".repeat(200), "2026-10-14T10:00:00", "123")
        assertTrue(folder.startsWith("2026-10-14 - "))
        assertTrue(folder.endsWith(" (123)"))
        assertTrue(folder.toByteArray().size <= 120)
    }

    @Test
    fun uniqueNamesNumberCollisions() {
        val taken = setOf("x.jpg", "x (2).jpg")
        assertEquals("x (3).jpg", FileNames.unique("x.jpg") { it in taken })
        assertEquals("y.jpg", FileNames.unique("y.jpg") { it in taken })
    }

    @Test
    fun contentDispositionIsDecoded() {
        assertEquals("a b.pdf", FileNames.fromContentDisposition("attachment; filename=\"a b.pdf\""))
        assertEquals("é.pdf", FileNames.fromContentDisposition("attachment; filename*=UTF-8''%C3%A9.pdf"))
        assertNull(FileNames.fromContentDisposition(null))
    }

    @Test
    fun drmIsDetectedFromKeysOnly() {
        assertFalse(HlsManifest.isDrmProtected("#EXTM3U\n#EXTINF:4,\na.ts"))
        assertFalse(HlsManifest.isDrmProtected("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\na.ts"))
        assertFalse(HlsManifest.isDrmProtected("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\",KEYFORMAT=\"identity\"\na.ts"))
        assertTrue(HlsManifest.isDrmProtected("#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://k\"\na.ts"))
        assertTrue(HlsManifest.isDrmProtected("#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-CTR,KEYFORMAT=\"urn:uuid:edef8ba9\",URI=\"d\"\n"))
    }

    @Test
    fun firstVariantIsFound() {
        assertEquals("low/v.m3u8", HlsManifest.firstVariant("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow/v.m3u8\n"))
        assertNull(HlsManifest.firstVariant("#EXTM3U\n#EXTINF:4,\na.ts"))
    }
}
