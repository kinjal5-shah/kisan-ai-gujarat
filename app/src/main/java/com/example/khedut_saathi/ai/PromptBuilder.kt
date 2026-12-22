package com.example.khedut_saathi.ai

import com.example.khedut_saathi.data.Hit

/** Builds grounded, cited prompts that fit the on-device model's token budget. */
object PromptBuilder {

    /** Tokens kept free for the answer. */
    const val ANSWER_RESERVE = 384
    const val ANSWER_RESERVE_REDUCED = 256

    /**
     * Largest grounded prompt that fits the model's token budget, measured with the model's own tokenizer.
     * Gujarati costs several times more tokens per character than English, so sources are trimmed
     * (shorter passages first, then fewer passages) until prompt + answer reserve fits.
     */
    fun fit(engine: LlmEngine, question: String, answerLang: String, hits: List<Hit>, reduced: Boolean): String {
        val budget = engine.maxTokens - if (reduced) ANSWER_RESERVE_REDUCED else ANSWER_RESERVE
        val lengths = if (reduced) listOf(450, 350, 220) else listOf(700, 500, 350, 220)
        for (n in hits.size downTo 1) {
            for (chars in lengths) {
                val p = PromptTemplate.wrap(engine.spec.family, build(question, answerLang, hits.take(n), chars))
                if (engine.countTokens(p) <= budget) return p
            }
        }
        return PromptTemplate.wrap(engine.spec.family, build(question, answerLang, hits.take(1), 150))
    }

    fun build(question: String, answerLang: String, hits: List<Hit>, maxChars: Int): String {
        val langName = if (answerLang == "gu") "Gujarati (ગુજરાતી)" else "English"
        return buildString {
            appendLine("You are Khedut Saathi, an agriculture assistant for farmers in Gujarat.")
            appendLine("Answer ONLY using the sources below. Cite sources inline like [1] or [2].")
            appendLine("If the sources do not contain the answer, say you do not know.")
            appendLine("Keep the answer short and practical (max 5 sentences). Answer in $langName.")
            appendLine()
            appendLine("Sources:")
            hits.forEachIndexed { i, h -> appendLine("[${i + 1}] ${h.chunk.title}: ${h.chunk.text.take(maxChars)}") }
            appendLine()
            append("Question: ").append(question)
        }
    }
}
