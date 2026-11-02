package com.patreondl.app.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Convertit `content_json_string` (format Tiptap) en HTML pour les posts sans champ `content`. */
object Tiptap {
    fun toHtml(source: String): String? {
        val root = runCatching { Json.parseToJsonElement(source) }.getOrNull().asObject() ?: return null
        return StringBuilder().also { render(root, it) }.toString().ifBlank { null }
    }

    private fun render(node: JsonObject, out: StringBuilder) {
        val attrs = node.obj("attrs")
        fun children() {
            node["content"].asArray()?.forEach { child -> child.asObject()?.let { render(it, out) } }
        }
        fun wrap(tag: String) {
            out.append('<').append(tag).append('>')
            children()
            out.append("</").append(tag).append('>')
        }
        when (node.str("type")) {
            "text" -> renderText(node, out)
            "paragraph" -> wrap("p")
            "heading" -> wrap("h" + (attrs?.str("level")?.toIntOrNull()?.coerceIn(1, 6) ?: 2))
            "bulletList" -> wrap("ul")
            "orderedList" -> wrap("ol")
            "listItem" -> wrap("li")
            "blockquote" -> wrap("blockquote")
            "codeBlock" -> wrap("pre")
            "hardBreak" -> out.append("<br>")
            "horizontalRule" -> out.append("<hr>")
            "image" -> attrs?.str("src")?.let { out.append("<img src=\"").append(escape(it)).append("\">") }
            else -> children()
        }
    }

    private fun renderText(node: JsonObject, out: StringBuilder) {
        var text = escape(node.str("text").orEmpty())
        node["marks"].asArray()?.forEach { element ->
            val mark = element.asObject() ?: return@forEach
            text = when (mark.str("type")) {
                "bold" -> "<strong>$text</strong>"
                "italic" -> "<em>$text</em>"
                "underline" -> "<u>$text</u>"
                "strike" -> "<s>$text</s>"
                "code" -> "<code>$text</code>"
                "link" -> mark.obj("attrs")?.str("href")?.let { "<a href=\"${escape(it)}\">$text</a>" } ?: text
                else -> text
            }
        }
        out.append(text)
    }

    fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun unescape(text: String): String = text
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
}
