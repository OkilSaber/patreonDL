package com.patreondl.app.media

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.patreondl.app.download.OutputDir
import com.patreondl.app.download.SafDir
import kotlinx.coroutines.flow.StateFlow

/** Retrouve sur le téléphone un média déjà téléchargé, à partir de son chemin dans le dossier choisi. */
class LocalMedia(private val context: Context, private val folder: StateFlow<String?>) {

    /**
     * Adresse directe, sans lister les dossiers : c'est ce qui rend l'affichage rapide.
     * Seul le stockage du téléphone (et la carte SD) a des identifiants prévisibles ; ailleurs, on passe par le réseau.
     */
    fun uri(path: String): Uri? {
        val tree = folder.value?.let(Uri::parse) ?: return null
        if (tree.authority != "com.android.externalstorage.documents") return null
        val root = DocumentsContract.getTreeDocumentId(tree)
        return DocumentsContract.buildDocumentUriUsingTree(tree, if (root.endsWith(":")) root + path else "$root/$path")
    }

    /** Dossier existant à [path], ou `null` : contrairement à [OutputDir.child], ne crée rien. */
    fun existingDir(path: String): OutputDir? {
        val tree = folder.value?.let(Uri::parse) ?: return null
        var dir: OutputDir = SafDir.open(context, tree)
        for (segment in path.split('/').filter { it.isNotEmpty() }) {
            if (!dir.exists(segment)) return null
            dir = dir.child(segment)
        }
        return dir
    }
}
