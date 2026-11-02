package com.patreondl.app.download

object HlsManifest {
    private val KEY_LINE = Regex("^#EXT-X-(SESSION-)?KEY:(.*)$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

    /** Une clé `SAMPLE-AES` ou un format de clé dédié (Widevine, FairPlay...) signale du DRM. L'AES-128 simple n'en est pas. */
    fun isDrmProtected(manifest: String): Boolean = KEY_LINE.findAll(manifest).any { match ->
        val attributes = match.groupValues[2].uppercase()
        "METHOD=SAMPLE-AES" in attributes || ("KEYFORMAT=" in attributes && "KEYFORMAT=\"IDENTITY\"" !in attributes)
    }

    /** Première variante d'un manifeste maître, pour y chercher aussi les clés. */
    fun firstVariant(manifest: String): String? {
        val lines = manifest.lineSequence().map { it.trim() }.toList()
        val index = lines.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) }
        if (index < 0) return null
        return lines.drop(index + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
    }
}
