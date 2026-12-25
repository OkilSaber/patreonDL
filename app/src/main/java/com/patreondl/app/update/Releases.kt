package com.patreondl.app.update

import com.patreondl.app.api.asArray
import com.patreondl.app.api.asObject
import com.patreondl.app.api.str
import kotlinx.serialization.json.Json

data class Release(val version: String, val apkUrl: String, val size: Long?, val sha256: String?)

object Releases {
    /** Lit la réponse de `releases/latest` ; `null` si la release n'a pas d'APK. */
    fun parse(body: String): Release? {
        val root = Json.parseToJsonElement(body).asObject() ?: return null
        val version = root.str("tag_name")?.removePrefix("v") ?: return null
        val apk = root["assets"].asArray()?.mapNotNull { it.asObject() }
            ?.firstOrNull { it.str("name")?.endsWith(".apk", ignoreCase = true) == true }
            ?: return null
        return Release(
            version = version,
            apkUrl = apk.str("browser_download_url") ?: return null,
            size = apk.str("size")?.toLongOrNull(),
            sha256 = apk.str("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase(),
        )
    }

    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (index in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(index) { 0 } - b.getOrElse(index) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun numbers(version: String): List<Int> =
        version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
}
