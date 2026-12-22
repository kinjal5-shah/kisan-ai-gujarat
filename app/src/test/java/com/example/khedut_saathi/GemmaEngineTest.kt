package com.example.khedut_saathi

import com.example.khedut_saathi.ai.ComputeBackend
import com.example.khedut_saathi.ai.LlmEngine
import com.example.khedut_saathi.ai.ModelGuard
import com.example.khedut_saathi.ai.ModelLocator
import com.example.khedut_saathi.ai.ModelSpec
import com.example.khedut_saathi.ai.PromptBuilder
import com.example.khedut_saathi.data.Chunk
import com.example.khedut_saathi.data.Hit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelLocatorTest {
    @Test
    fun recognisesGemma3AndOtherModels() {
        assertEquals("Gemma 3 1B-it int4 (CPU)", ModelLocator.describe(File("gemma3-1b-it-int4.task")).label)
        assertEquals("qwen", ModelLocator.describe(File("Qwen2.5-1.5B-Instruct_q8.task")).family)
    }
}

class ModelGuardTest {
    @Test
    fun explainsIncompatibleModelInOneSentence() {
        val raw = "Failed to initialize engine: %sFAILED_PRECONDITION: CalculatorGraph::Run() failed: Calculator::Open() " +
            "for node \"odml.infra.LiteRTResourceCalculator\" failed: Unsupported model signature.\n=== Source Location Trace: ==="
        val msg = ModelGuard.friendly(IllegalStateException(raw))
        assertTrue(msg.startsWith("This model file was converted for a different MediaPipe version"))
        assertFalse("no native trace in the UI", "Source Location" in msg)
    }

    @Test
    fun unknownErrorsAreShortened() {
        val msg = ModelGuard.friendly(RuntimeException("first line\n" + "x".repeat(500)))
        assertEquals("first line", msg)
    }
}

class PromptBuilderTest {
    /** Pessimistic tokenizer stand-in: Gujarati ≈ 1 token per char, other text ≈ 1 token per 4 chars. */
    private class FakeGemma(override val maxTokens: Int) : LlmEngine {
        override val spec = ModelSpec(File("gemma3-1b-it-int4.task"), "gemma", ComputeBackend.CPU)
        override fun countTokens(text: String) =
            text.count { it in '\u0A80'..'\u0AFF' } + text.count { it !in '\u0A80'..'\u0AFF' } / 4
        override fun generate(prompt: String): Flow<String> = emptyFlow()
        override fun close() {}
    }

    private fun hit(id: String, text: String) = Hit(Chunk("$id#gu", "શીર્ષક $id", "src", "gu", text, FloatArray(0)), 0.5f)

    private val longGujarati = "મગફળીની વાવણી ચોમાસું બેસે ત્યારે કરવી. ".repeat(40)

    @Test
    fun gujaratiPromptStaysWithinTokenBudget() {
        val engine = FakeGemma(1280)
        val hits = listOf(hit("a", longGujarati), hit("b", longGujarati), hit("c", longGujarati))
        val p = PromptBuilder.fit(engine, "મગફળી ક્યારે વાવવી?", "gu", hits, reduced = false)
        assertTrue(engine.countTokens(p) <= 1280 - PromptBuilder.ANSWER_RESERVE)
        assertTrue("keeps at least one citation", p.contains("[1]"))
    }

    @Test
    fun usesGemmaTurnFormatWithoutIndentation() {
        val p = PromptBuilder.fit(FakeGemma(1280), "When to sow?", "en", listOf(hit("a", "Sow in June.")), reduced = false)
        assertTrue(p.startsWith("<start_of_turn>user\nYou are Khedut Saathi"))
        assertTrue(p.endsWith("<end_of_turn>\n<start_of_turn>model\n"))
        assertFalse("no leftover indentation", p.lines().any { it.startsWith("    ") })
    }
}
