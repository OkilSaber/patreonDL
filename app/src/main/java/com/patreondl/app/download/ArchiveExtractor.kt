package com.patreondl.app.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/** Archive illisible, chiffrée ou vide : le fichier ZIP reste disponible, seul son contenu manque. */
class ArchiveException(message: String, cause: Throwable? = null) : Exception(message, cause)

object ArchiveExtractor {
    private const val MAX_ENTRIES = 20_000
    private const val MAX_BYTES = 20L * 1024 * 1024 * 1024
    private val JUNK = setOf("__macosx", ".ds_store", "thumbs.db", "desktop.ini")

    fun isArchive(name: String?): Boolean = name?.endsWith(".zip", ignoreCase = true) == true

    /**
     * Extrait [path] (relatif à [itemDir]) dans un dossier du même nom, à côté de l'archive.
     * Rend les chemins extraits, relatifs à [itemDir], dans l'ordre naturel.
     */
    suspend fun extract(itemDir: OutputDir, path: String, checkpoint: suspend () -> Unit = {}): List<String> =
        withContext(Dispatchers.IO) {
            val parentPath = path.substringBeforeLast('/', "")
            val name = path.substringAfterLast('/')
            val parent = parentPath.split('/').filter { it.isNotEmpty() }.fold(itemDir) { dir, segment -> dir.child(segment) }
            val stem = name.substringBeforeLast('.').trimEnd('.', ' ').ifEmpty { "archive" }
            val target = parent.child(stem)
            val prefix = if (parentPath.isEmpty()) stem else "$parentPath/$stem"
            val extracted = ArrayList<String>()
            try {
                ZipInputStream(parent.openInput(name).buffered(), ZipNames).use { zip ->
                    val folders = HashMap<String, OutputDir>().apply { put("", target) }
                    val used = HashSet<String>()
                    var total = 0L
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        ensureActive()
                        checkpoint()
                        val segments = segments(entry) ?: continue
                        if (extracted.size >= MAX_ENTRIES) throw ArchiveException("trop de fichiers")
                        val folder = segments.dropLast(1).joinToString("/")
                        val fileName = FileNames.unique(segments.last()) { "$folder/$it".lowercase() in used }
                        used += "$folder/$fileName".lowercase()
                        val dir = folder(folder, folders)
                        total += write(zip, dir, fileName, MAX_BYTES - total)
                        extracted += listOf(prefix, folder, fileName).filter { it.isNotEmpty() }.joinToString("/")
                    }
                }
            } catch (error: StorageException) {
                throw error
            } catch (error: IOException) {
                throw ArchiveException("illisible ou protégée par mot de passe", error)
            } catch (error: IllegalArgumentException) {
                throw ArchiveException("illisible", error)
            }
            if (extracted.isEmpty()) throw ArchiveException("vide ou illisible")
            extracted.sortedWith(NaturalOrder)
        }

    /** Chemin nettoyé, sans `..` ni racine ; `null` pour un dossier ou un fichier système. */
    private fun segments(entry: ZipEntry): List<String>? {
        if (entry.isDirectory) return null
        val raw = entry.name.replace('\\', '/').split('/').filter { it.isNotBlank() && it != "." && it != ".." }
        if (raw.isEmpty() || raw.any { it.lowercase() in JUNK }) return null
        return raw.map { FileNames.sanitize(it) }
    }

    private fun folder(path: String, known: MutableMap<String, OutputDir>): OutputDir = known.getOrPut(path) {
        folder(path.substringBeforeLast('/', ""), known).child(path.substringAfterLast('/'))
    }

    private fun write(input: InputStream, dir: OutputDir, name: String, limit: Long): Long {
        val output = try {
            dir.openOutput(name)
        } catch (error: StorageException) {
            throw error
        } catch (error: Exception) {
            throw StorageException("Écriture impossible dans le dossier choisi", error)
        }
        var written = 0L
        output.use {
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                written += read
                if (written > limit) throw ArchiveException("trop volumineuse")
                try {
                    it.write(buffer, 0, read)
                } catch (error: IOException) {
                    throw StorageException("Écriture impossible dans le dossier choisi", error)
                }
            }
        }
        return written
    }
}
