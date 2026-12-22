package com.example.khedut_saathi.ai

import android.app.ActivityManager
import android.content.Context
import java.io.File

/**
 * Protects app start-up from model files that crash or fail to load (FR-005).
 *
 * MediaPipe prepares an XNNPack weight cache (`cacheDir/<model>.xnnpack_cache`) on first load. If that first load
 * is interrupted (process killed, out of memory), the half-written cache makes every later load abort natively,
 * which crashes the app on every launch. A native abort can't be caught, so the guard records "loading" before the
 * call and clears it after; finding it still set on the next start means the previous attempt killed the process.
 */
class ModelGuard(private val context: Context) {
    private val p = context.getSharedPreferences("model_guard", Context.MODE_PRIVATE)

    private fun key(spec: ModelSpec) = "${spec.file.name}:${spec.file.length()}"

    private fun cacheFiles(): List<File> =
        context.cacheDir.listFiles()?.filter { it.name.endsWith(".xnnpack_cache") } ?: emptyList()

    private fun hasCache(spec: ModelSpec) = File(context.cacheDir, spec.file.name + ".xnnpack_cache").exists()

    /** True if this exact file already failed to load with an error (e.g. incompatible format). */
    fun isFailed(spec: ModelSpec) = p.getString("failed", null) == key(spec)

    /** Returns why the model must not be loaded now, or null to go ahead. */
    fun blockReason(spec: ModelSpec): String? {
        val k = key(spec)
        if (p.getString("failed", null) == k) {
            return p.getString("failedReason", null) ?: "This model failed to load before."
        }
        if (p.getString("loading", null) == k) {
            // The previous load attempt never finished: the process died during it. Its cache can't be trusted.
            clearCache()
            val crashes = p.getInt("crashes", 0) + 1
            p.edit().putInt("crashes", crashes).remove("loading").commit()
            if (crashes >= 2) {
                return "Loading ${spec.file.name} closed the app $crashes times. Free up RAM/storage or import a smaller model, then tap Retry."
            }
        }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val totalMb = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem / 1_048_576
        val needMb = spec.sizeMb + 1536
        if (totalMb < needMb) {
            return "Not enough RAM for ${spec.label}: device has $totalMb MB, needs about $needMb MB. Use a smaller model (e.g. gemma3-1b-it-int4.task)."
        }
        if (!hasCache(spec) && context.cacheDir.usableSpace < spec.file.length()) {
            val needGb = spec.file.length() / 1_073_741_824.0
            return "Not enough free storage to prepare the model: free at least %.1f GB and tap Retry.".format(needGb)
        }
        return null
    }

    /** Must be persisted synchronously: a native abort right after this leaves no chance to write. */
    fun beforeLoad(spec: ModelSpec) { p.edit().putString("loading", key(spec)).commit() }

    fun loaded() { p.edit().remove("loading").remove("failed").remove("failedReason").putInt("crashes", 0).commit() }

    /** A load that failed with an error (not a crash): remember it so start-up doesn't retry it every time. */
    fun failed(spec: ModelSpec, reason: String) {
        p.edit().remove("loading").putString("failed", key(spec)).putString("failedReason", reason).commit()
        clearCache() // a cache for an unusable model only wastes gigabytes of storage
    }

    fun reset() { p.edit().clear().commit() }

    fun clearCache() { cacheFiles().forEach { it.delete() } }

    companion object {
        /** Turns MediaPipe's long native error dumps into one actionable sentence. */
        fun friendly(t: Throwable): String {
            val m = t.message.orEmpty()
            return when {
                "Unsupported model signature" in m ->
                    "This model file was converted for a different MediaPipe version and can't run here. " +
                        "Use a current LiteRT/MediaPipe .task model, e.g. gemma3-1b-it-int4.task (Hugging Face litert-community)."
                "No such file" in m || "NOT_FOUND" in m -> "Model file not found or unreadable."
                "memory" in m.lowercase() -> "Not enough memory to load the model."
                else -> m.lineSequence().firstOrNull { it.isNotBlank() }?.take(160) ?: t.javaClass.simpleName
            }
        }
    }
}
