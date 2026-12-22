package com.example.khedut_saathi.ai

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.io.File
import java.util.concurrent.Executors

/** On-device SLM runtime abstraction (DOM-01). */
interface LlmEngine {
    val spec: ModelSpec
    /** Total KV-cache budget (prompt + answer), in tokens. */
    val maxTokens: Int
    fun countTokens(text: String): Int
    fun generate(prompt: String): Flow<String>
    fun close()
}

enum class ComputeBackend { CPU, GPU }

/** A model file found on the device plus what we infer from its (official) file name. */
data class ModelSpec(val file: File, val family: String, val backend: ComputeBackend) {
    val sizeMb get() = file.length() / 1_048_576
    /** Weight quantisation read from the official file name (int4 / int8), if present. */
    val quant: String? get() = Regex("int[48]").find(file.name.lowercase())?.value

    val label: String get() {
        val n = file.name.lowercase()
        val q = quant?.let { " $it" } ?: ""
        return when {
            n.startsWith("gemma3") && "1b" in n -> "Gemma 3 1B-it$q ($backend)"
            family == "gemma" && "1b" in n -> "Gemma 1B-it$q ($backend)"
            else -> "${file.nameWithoutExtension} ($backend)"
        }
    }
}

/**
 * Locates a supported quantised model for MediaPipe LiteRT.
 *
 * Install either via Settings → "Import model file", or:
 *   adb push gemma3-1b-it-int4.task /sdcard/Android/data/com.example.khedut_saathi/files/models/
 */
object ModelLocator {
    private const val MIN_BYTES = 100L * 1024 * 1024
    private val EXT = setOf("task", "bin")

    fun modelDir(context: Context): File =
        (context.getExternalFilesDir("models") ?: File(context.filesDir, "models")).apply { mkdirs() }

    fun find(context: Context): ModelSpec? = candidates(context).firstOrNull()

    /** All installed models, newest first within a family rank. */
    fun candidates(context: Context): List<ModelSpec> {
        val dirs = listOfNotNull(context.getExternalFilesDir("models"), File(context.filesDir, "models"))
        return dirs.flatMap { it.listFiles()?.toList() ?: emptyList() }
            .filter { it.isFile && it.extension.lowercase() in EXT && it.length() >= MIN_BYTES }
            .sortedWith(compareBy<File>({ rank(it.name.lowercase()) }, { -it.lastModified() }))
            .map(::describe)
    }

    fun describe(f: File): ModelSpec {
        val n = f.name.lowercase()
        val family = when { "gemma" in n -> "gemma"; "qwen" in n -> "qwen"; "llama" in n -> "llama"; else -> "gemma" }
        return ModelSpec(f, family, if ("gpu" in n) ComputeBackend.GPU else ComputeBackend.CPU)
    }

    private fun rank(n: String) = when {
        "gemma3" in n && "1b" in n && "int4" in n -> 0
        "gemma" in n -> 1
        else -> 2
    }
}

/**
 * MediaPipe LLM Inference engine. One engine (weights + KV cache) is kept loaded; each question gets a fresh
 * session so answers never leak context between questions, and sampling is tuned for grounded answers.
 */
class MediaPipeEngine private constructor(
    private val llm: LlmInference,
    override val spec: ModelSpec,
    override val maxTokens: Int,
) : LlmEngine {

    companion object {
        /** Keeps KV-cache memory modest on mid-range phones. */
        const val DEFAULT_MAX_TOKENS = 1280

        /** Heavy (seconds): call off the main thread. GPU models must run on the GPU backend. */
        fun create(context: Context, spec: ModelSpec, maxTokens: Int = DEFAULT_MAX_TOKENS): MediaPipeEngine {
            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(spec.file.absolutePath)
                .setMaxTokens(maxTokens)
                .setMaxTopK(40)
                .setPreferredBackend(if (spec.backend == ComputeBackend.GPU) LlmInference.Backend.GPU else LlmInference.Backend.CPU)
                .build()
            return MediaPipeEngine(LlmInference.createFromOptions(context, options), spec, maxTokens)
        }
    }

    private val closer = Executors.newSingleThreadExecutor()

    override fun countTokens(text: String): Int = llm.sizeInTokens(text)

    /** Streams partial results (≈ one token each). Cancelling the flow cancels generation. */
    override fun generate(prompt: String): Flow<String> = callbackFlow {
        val session = LlmInferenceSession.createFromOptions(llm,
            LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(0.2f)   // low: stay close to the sources
                .setTopK(20)
                .setTopP(0.9f)
                .setRandomSeed(7)       // reproducible eval runs
                .build())
        session.addQueryChunk(prompt)
        var finished = false
        val future = session.generateResponseAsync { partial, done ->
            if (!partial.isNullOrEmpty()) trySend(partial.replace("<end_of_turn>", ""))
            if (done) { finished = true; close() }
        }
        // Close the session only after native generation has fully stopped.
        future.addListener({ runCatching { session.close() } }, closer)
        awaitClose { if (!finished) runCatching { session.cancelGenerateResponseAsync() } }
    }

    override fun close() {
        llm.close()
        closer.shutdown()
    }
}

/** Prompt templates differ per model family. */
object PromptTemplate {
    fun wrap(family: String, user: String): String = when (family) {
        "qwen" -> "<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n"
        "llama" -> "<|start_header_id|>user<|end_header_id|>\n\n$user<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n"
        else -> "<start_of_turn>user\n$user<end_of_turn>\n<start_of_turn>model\n" // Gemma
    }
}
