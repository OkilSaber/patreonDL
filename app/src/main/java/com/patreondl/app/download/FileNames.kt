package com.patreondl.app.download

object FileNames {
    private val FORBIDDEN = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val SPACES = Regex("\\s+")
    private const val MAX_BYTES = 120
    private val RESERVED = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    /** Rend sûr un nom venu du serveur : aucun séparateur de chemin, pas de `..`, longueur bornée. */
    fun sanitize(raw: String?, fallback: String = "fichier"): String {
        val cleaned = raw.orEmpty()
            .replace(FORBIDDEN, " ")
            .replace(SPACES, " ")
            .trim()
            .trim('.', ' ')
        if (cleaned.isEmpty() || cleaned.substringBefore('.').uppercase() in RESERVED) return fallback
        val dot = cleaned.lastIndexOf('.')
        val extension = if (dot > 0 && cleaned.length - dot <= 10) cleaned.substring(dot) else ""
        val stem = cleaned.removeSuffix(extension)
        return truncate(stem, MAX_BYTES - extension.toByteArray().size).trimEnd('.', ' ') + extension
    }

    private fun truncate(text: String, maxBytes: Int): String {
        if (text.toByteArray().size <= maxBytes) return text
        val out = StringBuilder()
        var used = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val chars = String(Character.toChars(codePoint))
            used += chars.toByteArray().size
            if (used > maxBytes) break
            out.append(chars)
            index += chars.length
        }
        return out.toString()
    }

    fun postFolder(title: String, publishedAt: String?, id: String): String {
        val date = publishedAt?.take(10)?.takeIf { it.length == 10 }
        val suffix = " ($id)"
        val prefix = date?.let { "$it - " }.orEmpty()
        val room = MAX_BYTES - (prefix + suffix).toByteArray().size
        val safeTitle = truncate(sanitize(title, "Sans titre").replace('.', ' ').trim(), room).trim()
        return prefix + safeTitle + suffix
    }

    /** `x.jpg`, puis `x (2).jpg` si [taken] répond oui. */
    fun unique(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var index = 2
        while (taken("$stem ($index)$extension")) index++
        return "$stem ($index)$extension"
    }

    fun extensionForMime(mime: String?): String = when (mime?.substringBefore(';')?.trim()?.lowercase()) {
        "image/jpeg" -> ".jpg"
        "image/png" -> ".png"
        "image/gif" -> ".gif"
        "image/webp" -> ".webp"
        "audio/mpeg" -> ".mp3"
        "audio/mp4" -> ".m4a"
        "video/mp4" -> ".mp4"
        "application/pdf" -> ".pdf"
        "application/zip" -> ".zip"
        else -> ""
    }

    private val DISPOSITION = Regex("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)

    fun fromContentDisposition(header: String?): String? {
        val value = header?.let { DISPOSITION.find(it)?.groupValues?.get(1) } ?: return null
        return runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }
}
