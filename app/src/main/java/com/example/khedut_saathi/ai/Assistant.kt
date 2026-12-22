package com.example.khedut_saathi.ai

import com.example.khedut_saathi.data.Hit
import com.example.khedut_saathi.data.KnowledgePack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class AnswerMetrics(
    val engine: String,
    val retrievalMs: Long,
    val ttftMs: Long,
    val tokens: Int,
    val genMs: Long,
    val throttle: ThrottleLevel,
) {
    val tokensPerSec: Double get() = if (genMs > 0) tokens * 1000.0 / genMs else 0.0
}

sealed interface AssistantEvent {
    data class Sources(val hits: List<Hit>) : AssistantEvent
    data class Token(val text: String) : AssistantEvent
    data class Done(val metrics: AnswerMetrics) : AssistantEvent
    data class Refused(val reason: String) : AssistantEvent
}

object Lang {
    fun isGujarati(text: String) = text.any { it in '\u0A80'..'\u0AFF' }
    fun detect(text: String) = if (isGujarati(text)) "gu" else "en"
}

/**
 * Offline RAG: retrieve from the signed pack → guardrail → grounded prompt → stream from on-device SLM.
 * Without a model on the device it falls back to extractive answers (still grounded and cited).
 */
class Assistant(private val monitor: ResourceMonitor) {

    companion object {
        /** Below this similarity the question is treated as outside the pack (groundedness guardrail). */
        const val MIN_SCORE = 0.12f
    }

    fun ask(question: String, answerLang: String, pack: KnowledgePack, engine: LlmEngine?): Flow<AssistantEvent> = flow {
        val res = monitor.snapshot()
        if (res.level == ThrottleLevel.PAUSED) {
            emit(AssistantEvent.Refused(res.reason)); return@flow
        }
        val reduced = res.level == ThrottleLevel.REDUCED

        val t0 = System.currentTimeMillis()
        val hits = pack.search(question, k = if (reduced) 2 else 3).filter { it.score >= MIN_SCORE }
        val retrievalMs = System.currentTimeMillis() - t0

        if (hits.isEmpty()) {
            emit(AssistantEvent.Refused(
                if (answerLang == "gu") "માફ કરશો, આ માહિતી ઑફલાઇન જ્ઞાન-પેકમાં નથી."
                else "Sorry, this is not covered by the offline knowledge pack."
            ))
            return@flow
        }
        emit(AssistantEvent.Sources(hits))

        val genStart = System.currentTimeMillis()
        var first = -1L
        var tokens = 0
        if (engine == null) {
            // Extractive fallback: best passage, in the requested language, word-streamed.
            val best = pack.sibling(hits.first().chunk, answerLang)
            for (w in best.text.split(" ")) {
                if (first < 0) first = System.currentTimeMillis()
                emit(AssistantEvent.Token("$w ")); tokens++
                delay(8)
            }
            emit(AssistantEvent.Token(" [1]"))
        } else {
            engine.generate(PromptBuilder.fit(engine, question, answerLang, hits, reduced))
                .collect { piece ->
                    if (first < 0) first = System.currentTimeMillis()
                    tokens++
                    emit(AssistantEvent.Token(piece))
                }
        }
        val end = System.currentTimeMillis()
        val firstAt = if (first < 0) end else first
        emit(AssistantEvent.Done(AnswerMetrics(
            engine = engine?.spec?.label ?: "extractive",
            retrievalMs = retrievalMs,
            ttftMs = firstAt - genStart,
            tokens = tokens,
            genMs = end - firstAt,
            throttle = res.level,
        )))
    }
}

/** The pack stores each topic in en and gu with ids "<topic>#en" / "<topic>#gu". */
fun KnowledgePack.sibling(chunk: com.example.khedut_saathi.data.Chunk, lang: String) =
    if (chunk.lang == lang) chunk
    else chunks.firstOrNull { it.id == chunk.id.substringBefore('#') + "#" + lang } ?: chunk
