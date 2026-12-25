package com.patreondl.app

import com.patreondl.app.api.AssetKind
import com.patreondl.app.api.RemoteAsset
import com.patreondl.app.data.ArchiveDisplay
import com.patreondl.app.data.SavedFileEntity
import com.patreondl.app.download.ArchiveException
import com.patreondl.app.download.ArchiveExtractor
import com.patreondl.app.download.NaturalOrder
import com.patreondl.app.download.PlainDir
import com.patreondl.app.download.SelectedMedia
import com.patreondl.app.download.ZipNames
import com.patreondl.app.ui.galleryItems
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun zip(name: String, charset: Charset = Charsets.UTF_8, vararg entries: String): File {
        val file = File(temp.root, "attachments/$name").apply { parentFile!!.mkdirs() }
        ZipOutputStream(file.outputStream(), charset).use { zip ->
            entries.forEach { entry ->
                zip.putNextEntry(ZipEntry(entry))
                if (!entry.endsWith("/")) zip.write("contenu de $entry".toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    private fun extract(name: String) = runBlocking { ArchiveExtractor.extract(PlainDir(temp.root), "attachments/$name") }

    @Test
    fun extractsNextToTheArchiveInNaturalOrder() {
        zip("pack.zip", Charsets.UTF_8, "10.png", "2.png", "sous/", "sous/1.png", "__MACOSX/2.png", ".DS_Store")
        assertEquals(
            listOf("attachments/pack/2.png", "attachments/pack/10.png", "attachments/pack/sous/1.png"),
            extract("pack.zip"),
        )
        assertEquals("contenu de sous/1.png", File(temp.root, "attachments/pack/sous/1.png").readText())
        assertTrue(File(temp.root, "attachments/pack.zip").exists())
    }

    @Test
    fun japaneseNamesAreReadInShiftJisAndUtf8() {
        zip("sjis.zip", Charset.forName("windows-31j"), "画像/絵01.png")
        assertEquals(listOf("attachments/sjis/画像/絵01.png"), extract("sjis.zip"))
        zip("utf8.zip", Charsets.UTF_8, "画像/絵01.png", "été.png")
        assertEquals(setOf("attachments/utf8/画像/絵01.png", "attachments/utf8/été.png"), extract("utf8.zip").toSet())
        assertEquals("été", ZipNames.decodeName("été".toByteArray()))
        assertEquals("画像", ZipNames.decodeName("画像".toByteArray(Charset.forName("windows-31j"))))
    }

    @Test
    fun entriesCannotEscapeTheFolder() {
        zip("piege.zip", Charsets.UTF_8, "../../dehors.txt", "/racine.txt", "a\\b.txt")
        extract("piege.zip")
        assertFalse(File(temp.root.parentFile, "dehors.txt").exists())
        assertFalse(File(temp.root, "dehors.txt").exists())
        assertTrue(File(temp.root, "attachments/piege/dehors.txt").exists())
        assertTrue(File(temp.root, "attachments/piege/a/b.txt").exists())
    }

    @Test
    fun namesThatDifferOnlyByCaseDoNotOverwriteEachOther() {
        zip("casse.zip", Charsets.UTF_8, "A.png", "a.png")
        assertEquals(setOf("attachments/casse/A.png", "attachments/casse/a (2).png"), extract("casse.zip").toSet())
    }

    @Test
    fun unreadableArchiveIsReportedAndKept() {
        val file = File(temp.root, "attachments/faux.zip").apply { parentFile!!.mkdirs(); writeText("pas un zip") }
        assertThrows(ArchiveException::class.java) { extract("faux.zip") }
        assertTrue(file.exists())

        val whole = zip("coupe.zip", Charsets.UTF_8, "grand.bin")
        whole.writeBytes(whole.readBytes().copyOf(40))
        assertThrows(ArchiveException::class.java) { extract("coupe.zip") }
    }

    @Test
    fun naturalOrderComparesNumbers() {
        assertEquals(listOf("a1", "a2", "a10", "b"), listOf("b", "a10", "a2", "a1").sortedWith(NaturalOrder))
    }

    private val image = SelectedMedia("1", "T", "2026-10-14T00:00", RemoteAsset(listOf("media:i"), "https://cdn/i.png", "i.png", AssetKind.IMAGE))
    private val archive = SelectedMedia("1", "T", "2026-10-14T00:00", RemoteAsset(listOf("media:z"), "https://cdn/p.zip", "p.zip", AssetKind.ARCHIVE))
    private val saved = mapOf("1/media:z" to SavedFileEntity("1", "media:z", "attachments/p.zip", "C/posts/X"))
    private val contents = mapOf("1/media:z" to listOf("attachments/p/1.png", "attachments/p/film.mp4"))

    @Test
    fun archiveIsAFolderOrMixedWithTheOtherMedia() {
        val folder = galleryItems(listOf(image, archive), saved, contents, ArchiveDisplay.FOLDER, "C")
        assertEquals(listOf("1/media:i", "1/media:z"), folder.map { it.id })
        assertEquals(2, folder[1].contents!!.size)

        val flat = galleryItems(listOf(image, archive), saved, contents, ArchiveDisplay.FLAT, "C")
        assertEquals(listOf("i.png", "1.png", "film.mp4"), flat.map { it.name })
        assertEquals(listOf(AssetKind.IMAGE, AssetKind.IMAGE, AssetKind.VIDEO_FILE), flat.map { it.media.asset.kind })
        assertEquals("C/posts/X/attachments/p/1.png", flat[1].localPath)
        assertTrue(flat[1].saved)
        assertEquals("C/posts/X/attachments/p/1.png", flat[1].thumb!!.localPath)
    }

    @Test
    fun archiveNotYetDownloadedOrExtractedStaysASingleItem() {
        val remote = galleryItems(listOf(archive), emptyMap(), emptyMap(), ArchiveDisplay.FLAT, "C").single()
        assertTrue(remote.isArchive)
        assertFalse(remote.saved)
        val unextracted = galleryItems(listOf(archive), saved, emptyMap(), ArchiveDisplay.FLAT, "C").single()
        assertTrue(unextracted.saved)
        assertNull(unextracted.contents)
    }

    @Test
    fun oldDownloadsWithoutFolderAreLocatedFromThePost() {
        val old = mapOf("1/media:i" to SavedFileEntity("1", "media:i", "images/i.png"))
        val item = galleryItems(listOf(image), old, emptyMap(), ArchiveDisplay.FOLDER, "Créateur").single()
        assertEquals("Créateur/posts/2026-10-14 - T (1)/images/i.png", item.localPath)
        assertEquals("1/media:i", item.thumb!!.key)
    }
}
