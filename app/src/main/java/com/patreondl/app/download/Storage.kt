package com.patreondl.app.download

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Le dossier de destination est illisible ou plein : inutile d'insister sur les fichiers suivants. */
class StorageException(message: String, cause: Throwable? = null) : IOException(message, cause)

interface OutputDir {
    fun child(name: String): OutputDir
    fun exists(name: String): Boolean
    fun openOutput(name: String): OutputStream
    fun openInput(name: String): InputStream
    fun rename(from: String, to: String)
    fun delete(name: String)
}

fun OutputDir.writeText(name: String, text: String) {
    openOutput(name).use { it.write(text.toByteArray()) }
}

/** Dossier choisi par l'utilisateur, via le Storage Access Framework. */
class SafDir(private val context: Context, private val document: DocumentFile) : OutputDir {
    private val entries: MutableMap<String, DocumentFile> by lazy {
        document.listFiles().mapNotNull { file -> file.name?.let { it to file } }.toMap(HashMap())
    }

    override fun child(name: String): OutputDir = synchronized(this) {
        val existing = entries[name]
        val directory = if (existing?.isDirectory == true) existing else document.createDirectory(name)
            ?: throw StorageException("Impossible de créer le dossier $name")
        entries[name] = directory
        SafDir(context, directory)
    }

    override fun exists(name: String): Boolean = synchronized(this) { name in entries }

    override fun openOutput(name: String): OutputStream {
        val file = synchronized(this) {
            entries[name] ?: (document.createFile("application/octet-stream", name)
                ?: throw StorageException("Impossible de créer le fichier $name"))
                .also { entries[name] = it }
        }
        return context.contentResolver.openOutputStream(file.uri, "wt")
            ?: throw StorageException("Impossible d'écrire le fichier $name")
    }

    override fun openInput(name: String): InputStream {
        val file = synchronized(this) { entries[name] } ?: throw IOException("Fichier introuvable : $name")
        return context.contentResolver.openInputStream(file.uri) ?: throw IOException("Fichier illisible : $name")
    }

    override fun rename(from: String, to: String) = synchronized(this) {
        val file = entries.remove(from) ?: throw StorageException("Fichier introuvable : $from")
        if (!file.renameTo(to)) throw StorageException("Impossible de renommer $from")
        entries[file.name ?: to] = file
    }

    override fun delete(name: String) = synchronized(this) {
        entries.remove(name)?.delete()
        Unit
    }

    companion object {
        fun open(context: Context, treeUri: Uri): SafDir {
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root == null || !root.canWrite()) throw StorageException("Le dossier choisi n'est plus accessible")
            return SafDir(context, root)
        }
    }
}

/** Dossier ordinaire : sert aux tests, sans dépendance à Android. */
class PlainDir(private val directory: File) : OutputDir {
    init {
        directory.mkdirs()
    }

    override fun child(name: String): OutputDir = PlainDir(File(directory, name))
    override fun exists(name: String): Boolean = File(directory, name).exists()
    override fun openOutput(name: String): OutputStream = File(directory, name).outputStream()
    override fun openInput(name: String): InputStream = File(directory, name).inputStream()
    override fun rename(from: String, to: String) {
        if (!File(directory, from).renameTo(File(directory, to))) throw StorageException("Impossible de renommer $from")
    }
    override fun delete(name: String) {
        File(directory, name).delete()
    }
}
