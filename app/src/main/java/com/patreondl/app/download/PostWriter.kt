package com.patreondl.app.download

object PostWriter {
    fun report(creator: String, stats: RunStats, issues: List<String>, finishedAt: String): String = buildString {
        appendLine("PatreonDL : $creator")
        appendLine("Terminé le $finishedAt")
        appendLine()
        appendLine("Posts parcourus : ${stats.posts}")
        appendLine("Fichiers récupérés : ${stats.files}")
        appendLine("Éléments ignorés : ${stats.skipped}")
        appendLine("Échecs : ${stats.failed}")
        if (issues.isNotEmpty()) {
            appendLine()
            appendLine("Détail :")
            issues.forEach { appendLine("- $it") }
        }
    }
}
