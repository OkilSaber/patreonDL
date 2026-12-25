package com.patreondl.app.download

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CharsetDecoder
import java.nio.charset.CharsetEncoder
import java.nio.charset.CoderResult
import java.nio.charset.CodingErrorAction

/**
 * Un ZIP ne dit pas toujours dans quel encodage sont ses noms : UTF-8 sur macOS, Shift-JIS sur un Windows japonais.
 * Chaque nom est lu dans le premier encodage qui l'accepte sans erreur.
 */
object ZipNames : Charset("x-patreondl-zip", null) {
    private val candidates = listOf("UTF-8", "windows-31j", "Shift_JIS")
        .filter { runCatching { isSupported(it) }.getOrDefault(false) }
        .map { forName(it) }

    override fun contains(other: Charset): Boolean = false

    override fun newEncoder(): CharsetEncoder = Charsets.UTF_8.newEncoder()

    override fun newDecoder(): CharsetDecoder = object : CharsetDecoder(this, 1f, 1f) {
        override fun decodeLoop(input: ByteBuffer, output: CharBuffer): CoderResult {
            if (!input.hasRemaining()) return CoderResult.UNDERFLOW
            val bytes = ByteArray(input.remaining())
            input.duplicate().get(bytes)
            val text = decodeName(bytes)
            if (output.remaining() < text.length) return CoderResult.OVERFLOW
            output.put(text)
            input.position(input.limit())
            return CoderResult.UNDERFLOW
        }
    }

    fun decodeName(bytes: ByteArray): String {
        for (charset in candidates) {
            try {
                return charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                continue
            }
        }
        return String(bytes, Charsets.ISO_8859_1)
    }
}

/** Ordre naturel : `2.png` avant `10.png`. */
object NaturalOrder : Comparator<String> {
    private val CHUNK = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val left = CHUNK.findAll(a.lowercase()).map { it.value }.iterator()
        val right = CHUNK.findAll(b.lowercase()).map { it.value }.iterator()
        while (left.hasNext() && right.hasNext()) {
            val x = left.next()
            val y = right.next()
            val order = if (x[0].isDigit() && y[0].isDigit()) {
                val m = x.trimStart('0')
                val n = y.trimStart('0')
                if (m.length != n.length) m.length - n.length else m.compareTo(n)
            } else {
                x.compareTo(y)
            }
            if (order != 0) return order
        }
        return when {
            left.hasNext() -> 1
            right.hasNext() -> -1
            else -> a.compareTo(b)
        }
    }
}
