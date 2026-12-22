package com.example.khedut_saathi

import android.app.Application
import android.content.ComponentCallbacks2
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.khedut_saathi.ai.AnswerMetrics
import com.example.khedut_saathi.ai.Assistant
import com.example.khedut_saathi.ai.AssistantEvent
import com.example.khedut_saathi.ai.LlmEngine
import com.example.khedut_saathi.ai.MediaPipeEngine
import com.example.khedut_saathi.ai.ModelGuard
import com.example.khedut_saathi.ai.ModelLocator
import com.example.khedut_saathi.ai.ResourceMonitor
import com.example.khedut_saathi.ai.ResourceSnapshot
import com.example.khedut_saathi.data.Hit
import com.example.khedut_saathi.data.KnowledgePack
import com.example.khedut_saathi.data.PackStore
import com.example.khedut_saathi.form.FormExtractor
import com.example.khedut_saathi.form.FormSchema
import com.example.khedut_saathi.form.FormSchemaLoader
import com.example.khedut_saathi.form.SurveyStore
import com.example.khedut_saathi.sync.Settings
import com.example.khedut_saathi.sync.Telemetry
import com.example.khedut_saathi.sync.UpdateManager
import com.example.khedut_saathi.sync.onlineFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

data class ChatMessage(
    val fromUser: Boolean,
    val text: String,
    val hits: List<Hit> = emptyList(),
    val metrics: AnswerMetrics? = null,
    val refused: Boolean = false,
    val streaming: Boolean = false,
)

data class EvalResult(
    val total: Int, val correct: Int, val genRuns: Int, val avgTokensPerSec: Double, val details: List<String>,
) { val groundedPct get() = if (total > 0) correct * 100.0 / total else 0.0 }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app.applicationContext
    val settings = Settings(ctx)
    private val store = PackStore(ctx)
    private val monitor = ResourceMonitor(ctx)
    private val assistant = Assistant(monitor)
    private val telemetry = Telemetry(ctx, settings)
    private val updates = UpdateManager(ctx, store)
    private val surveys = SurveyStore(ctx)
    private val guard = ModelGuard(ctx)
    private val engineLock = Mutex()
    private var engine: LlmEngine? = null
    private var askJob: Job? = null

    val uiLang = mutableStateOf(settings.uiLang)
    val online = mutableStateOf(false)
    val pack = mutableStateOf<KnowledgePack?>(null)
    val status = mutableStateOf("Starting…")
    val engineName = mutableStateOf<String?>(null)
    val messages = mutableStateListOf<ChatMessage>()
    val busy = mutableStateOf(false)
    val perf = mutableStateListOf<AnswerMetrics>()
    val resources = mutableStateOf<ResourceSnapshot?>(null)
    val eval = mutableStateOf<EvalResult?>(null)
    val evalRunning = mutableStateOf(false)
    val form: FormSchema = FormSchemaLoader.load(ctx)
    val formValues = mutableStateMapOf<String, String>()
    val savedSurveys = mutableStateOf(surveys.count())
    val syncStatus = mutableStateOf("")
    val consent = mutableStateOf(settings.telemetryConsent)
    val serverUrl = mutableStateOf(settings.serverUrl)
    val canRollback = mutableStateOf(store.canRollback())
    val modelLoadMs = mutableStateOf<Long?>(null)
    val importProgress = mutableStateOf<Float?>(null)
    val modelStatus = mutableStateOf("")
    /** Why the installed model isn't loaded (shown in Settings with a Retry button), or null. */
    val modelProblem = mutableStateOf<String?>(null)

    init {
        viewModelScope.launch { onlineFlow(ctx).collect { online.value = it } }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { store.ensureBundledInstalled() }
                pack.value = withContext(Dispatchers.IO) { store.load() }
            } catch (e: Exception) {
                status.value = "Pack error: ${e.message}"; return@launch
            }
            waitForStableModelFile()
            ensureEngine()
            resources.value = monitor.snapshot()
        }
    }

    /** An `adb push` / copy may still be writing the model: loading a half-copied file corrupts the cache. */
    private suspend fun waitForStableModelFile() {
        var spec = ModelLocator.find(ctx) ?: return
        while (true) {
            val before = spec.file.length()
            delay(1500)
            spec = ModelLocator.find(ctx) ?: return
            if (spec.file.length() == before) return
            status.value = "Model file is still being copied (${spec.sizeMb} MB so far)…"
        }
    }

    private suspend fun ensureEngine(): LlmEngine? = engineLock.withLock {
        engine?.let { return it }
        // Skip a model already known to be unusable, so a newly added model gets its chance.
        val all = ModelLocator.candidates(ctx)
        val spec = all.firstOrNull { !guard.isFailed(it) } ?: all.firstOrNull()
        if (spec == null) {
            modelProblem.value = null
            status.value = "No SLM found – extractive mode. Import a model in Settings."
            return null
        }
        guard.blockReason(spec)?.let { reason ->
            modelProblem.value = reason
            status.value = "Model not loaded – extractive mode. $reason"
            return null
        }
        status.value = "Loading ${spec.label}, ${spec.sizeMb} MB… (first load prepares a cache and can take a few minutes)"
        return try {
            val t0 = System.currentTimeMillis()
            guard.beforeLoad(spec)
            val e = withContext(Dispatchers.IO) { MediaPipeEngine.create(ctx, spec) }
            guard.loaded()
            engine = e; engineName.value = e.spec.label; modelProblem.value = null
            modelLoadMs.value = System.currentTimeMillis() - t0
            status.value = "SLM ready: ${e.spec.label} · loaded in ${modelLoadMs.value} ms · offline"
            e
        } catch (t: Throwable) {
            val reason = ModelGuard.friendly(t)
            guard.failed(spec, reason)
            modelProblem.value = reason
            status.value = "Model failed to load – extractive mode. $reason"; null
        }
    }

    /** Settings → Retry: forget earlier failures and caches, then try the model again. */
    fun retryModel() {
        if (busy.value || evalRunning.value || importProgress.value != null) return
        viewModelScope.launch {
            guard.reset(); guard.clearCache()
            reloadEngine()
            modelStatus.value = engineName.value?.let { "Loaded $it in ${modelLoadMs.value} ms" } ?: status.value
        }
    }

    private suspend fun reloadEngine() {
        engineLock.withLock { engine?.close(); engine = null; engineName.value = null }
        ensureEngine()
    }

    /** Copies a model picked with the system file picker into app storage, then loads it (no adb needed). */
    fun importModel(uri: Uri) {
        if (busy.value || evalRunning.value || importProgress.value != null) return
        viewModelScope.launch {
            val cr = ctx.contentResolver
            var name = "model.bin"; var size = -1L
            cr.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("task", "bin")) { modelStatus.value = "Not a MediaPipe model (.task / .bin): $name"; return@launch }
            val dir = ModelLocator.modelDir(ctx)
            val tmp = File(dir, "$name.part")
            importProgress.value = 0f
            modelStatus.value = "Importing $name…"
            try {
                engineLock.withLock { engine?.close(); engine = null; engineName.value = null }
                guard.reset(); guard.clearCache() // a new model gets a fresh start and frees the old cache
                withContext(Dispatchers.IO) {
                    cr.openInputStream(uri)!!.use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(1 shl 20); var copied = 0L
                            while (true) {
                                val r = input.read(buf); if (r < 0) break
                                out.write(buf, 0, r); copied += r
                                if (size > 0) importProgress.value = copied.toFloat() / size
                            }
                        }
                    }
                    // Keep exactly one model on the device: storage is precious on mid-range phones.
                    dir.listFiles()?.filter { it != tmp && it.extension.lowercase() in setOf("task", "bin") }?.forEach { it.delete() }
                    val dest = File(dir, name)
                    if (!tmp.renameTo(dest)) error("Could not move model into place")
                }
                modelStatus.value = "Imported $name"
            } catch (t: Throwable) {
                tmp.delete(); modelStatus.value = "Import failed: ${t.message}"
            } finally {
                importProgress.value = null
            }
            reloadEngine()
            modelStatus.value = engineName.value?.let { "Loaded $it in ${modelLoadMs.value} ms" } ?: status.value
        }
    }

    fun setLang(l: String) { uiLang.value = l; settings.uiLang = l }

    fun ask(question: String) {
        val p = pack.value ?: return
        if (question.isBlank() || busy.value || evalRunning.value || importProgress.value != null) return
        messages.add(ChatMessage(fromUser = true, text = question))
        busy.value = true
        askJob = viewModelScope.launch {
            val e = ensureEngine()
            val idx = messages.size
            messages.add(ChatMessage(false, "", streaming = true))
            val sb = StringBuilder()
            var hits = emptyList<Hit>()
            try {
                assistant.ask(question, uiLang.value, p, e).flowOn(Dispatchers.Default).collect { ev ->
                    when (ev) {
                        is AssistantEvent.Sources -> hits = ev.hits
                        is AssistantEvent.Token -> { sb.append(ev.text); messages[idx] = messages[idx].copy(text = sb.toString(), hits = hits) }
                        is AssistantEvent.Refused -> {
                            messages[idx] = ChatMessage(false, ev.reason, refused = true)
                            telemetry.record(uiLang.value, !online.value, false, 0.0)
                        }
                        is AssistantEvent.Done -> {
                            messages[idx] = ChatMessage(false, sb.toString().trim(), hits, ev.metrics)
                            perf.add(0, ev.metrics); if (perf.size > 50) perf.removeAt(perf.lastIndex)
                            telemetry.record(uiLang.value, !online.value, true, ev.metrics.tokensPerSec)
                        }
                    }
                }
            } catch (t: Throwable) {
                messages[idx] = ChatMessage(false, "Error: ${t.message}", refused = true)
            } finally {
                busy.value = false
                resources.value = monitor.snapshot()
            }
        }
    }

    fun stop() { askJob?.cancel() }

    /** Called from the Activity: free the model under memory pressure; reloaded on next question. */
    fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && !busy.value) {
            engine?.close(); engine = null; engineName.value = null
            status.value = "SLM unloaded to save memory – will reload on next question"
        }
    }

    fun refreshResources() { resources.value = monitor.snapshot() }

    /** FR-003 / FR-001 benchmark: retrieval groundedness over the eval set + generation speed on a sample. */
    fun runEval() {
        val p = pack.value ?: return
        if (evalRunning.value || busy.value || importProgress.value != null) return
        evalRunning.value = true
        viewModelScope.launch {
            try {
                val arr = withContext(Dispatchers.IO) { JSONArray(ctx.assets.open("eval.json").bufferedReader().use { it.readText() }) }
                var correct = 0
                val details = ArrayList<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val q = o.getString("q")
                    val expect = o.getJSONArray("expect").let { a -> (0 until a.length()).map { a.getString(it) } }
                    val hits = p.search(q, 3).filter { it.score >= Assistant.MIN_SCORE }
                    val ok = if (expect.isEmpty()) hits.isEmpty()
                             else hits.any { it.chunk.id.substringBefore('#') in expect }
                    if (ok) correct++
                    details.add((if (ok) "✓ " else "✗ ") + q.take(60))
                }
                val e = ensureEngine()
                val tps = ArrayList<Double>()
                if (e != null) {
                    for (i in 0 until minOf(3, arr.length())) {
                        val o = arr.getJSONObject(i)
                        assistant.ask(o.getString("q"), o.optString("lang", "en"), p, e).flowOn(Dispatchers.Default)
                            .collect { ev -> if (ev is AssistantEvent.Done) { tps.add(ev.metrics.tokensPerSec); perf.add(0, ev.metrics) } }
                    }
                }
                eval.value = EvalResult(arr.length(), correct, tps.size, if (tps.isEmpty()) 0.0 else tps.average(), details)
            } catch (t: Throwable) {
                syncStatus.value = "Eval failed: ${t.message}"
            } finally { evalRunning.value = false; resources.value = monitor.snapshot() }
        }
    }

    // ---- Form assist ----
    fun fillFromConversation(text: String): Int {
        val found = FormExtractor.extract(text)
        formValues.putAll(found)
        return found.size
    }

    fun saveSurvey(): Boolean {
        val missing = form.fields.filter { it.required && formValues[it.id].isNullOrBlank() }
        if (missing.isNotEmpty()) return false
        surveys.save(form.id, formValues.toMap())
        savedSurveys.value = surveys.count()
        formValues.clear()
        return true
    }

    // ---- Settings / OTA / telemetry ----
    fun setServerUrl(v: String) { serverUrl.value = v; settings.serverUrl = v }
    fun setConsent(v: Boolean) { consent.value = v; settings.telemetryConsent = v }

    fun checkUpdate() {
        val current = pack.value?.info?.version ?: 0
        syncStatus.value = "Checking for pack update…"
        viewModelScope.launch {
            syncStatus.value = try {
                val newPack = updates.checkAndInstall(settings.serverUrl, current)
                if (newPack == null) "Pack is up to date (v$current)"
                else { pack.value = newPack; canRollback.value = true; "Installed signed pack v${newPack.info.version} (${newPack.info.chunkCount} passages)" }
            } catch (t: Throwable) { "Update failed: ${t.message}" }
            if (online.value) telemetry.sync(settings.serverUrl)
        }
    }

    fun rollback() {
        viewModelScope.launch {
            syncStatus.value = try {
                val p = withContext(Dispatchers.IO) { store.rollback() }
                pack.value = p; "Rolled back to pack v${p.info.version}"
            } catch (t: Throwable) { "Rollback failed: ${t.message}" }
        }
    }

    fun telemetryPreview(): String = telemetry.snapshot().toString(2)

    override fun onCleared() { engine?.close() }
}
