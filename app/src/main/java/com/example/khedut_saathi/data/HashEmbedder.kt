package com.example.khedut_saathi.data

import kotlin.math.sqrt

/**
 * Deterministic, model-free text embedder ("hash-v1") based on hashed character n-grams.
 *
 * Why: Gujarati + English retrieval must work fully offline with zero extra model download and
 * zero training. The Python pack builder (tools/pack_builder/embedder.py) implements the exact same
 * algorithm, so pack vectors and on-device query vectors live in the same space.
 * KEEP BOTH IMPLEMENTATIONS IN SYNC.
 */
object HashEmbedder {
    const val NAME = "hash-v1"
    const val DIM = 1024

    private fun isWordChar(ch: Char): Boolean {
        return when (Character.getType(ch).toByte()) {
            Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
            Character.MODIFIER_LETTER, Character.OTHER_LETTER,
            Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK,
            Character.DECIMAL_DIGIT_NUMBER -> true
            else -> false
        }
    }

    fun words(text: String): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in text.lowercase()) {
            if (isWordChar(ch)) sb.append(ch) else if (sb.isNotEmpty()) {
                out.add(sb.toString()); sb.setLength(0)
            }
        }
        if (sb.isNotEmpty()) out.add(sb.toString())
        return out
    }

    private fun fnv1a(s: String): Long {
        var h = 0x811C9DC5L
        for (b in s.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xFF)
            h = (h * 0x01000193L) and 0xFFFFFFFFL
        }
        return h
    }

    private fun add(v: FloatArray, feature: String) {
        val h = fnv1a(feature)
        val idx = (h % DIM).toInt()
        val sign = if (((h shr 16) and 1L) == 0L) 1f else -1f
        v[idx] += sign
    }

    /** Query embedding: hashed features, weighted by the pack's IDF, L2-normalised. */
    fun embed(text: String, idf: FloatArray? = null): FloatArray {
        val v = FloatArray(DIM)
        for (w in words(text)) {
            add(v, "w:$w")
            val padded = "#$w#"
            for (n in 3..4) {
                var i = 0
                while (i + n <= padded.length) {
                    add(v, "n:" + padded.substring(i, i + n))
                    i++
                }
            }
        }
        if (idf != null) for (i in v.indices) v[i] *= idf[i]
        var norm = 0f
        for (x in v) norm += x * x
        norm = sqrt(norm)
        if (norm > 0f) for (i in v.indices) v[i] /= norm
        return v
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }
}

