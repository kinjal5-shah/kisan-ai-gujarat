package com.example.khedut_saathi.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.khedut_saathi.AppViewModel
import com.example.khedut_saathi.ChatMessage
import com.example.khedut_saathi.ai.ThrottleLevel

private val Good = Color(0xFF2E7D32)
private val Warn = Color(0xFFEF6C00)
private val Bad = Color(0xFFC62828)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    val lang = vm.uiLang.value
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(S.get("app", lang), fontWeight = FontWeight.Bold) },
                actions = {
                    OfflineBadge(vm.online.value, lang)
                    Spacer(Modifier.size(8.dp))
                    FilterChip(selected = lang == "gu", onClick = { vm.setLang("gu") }, label = { Text("ગુ") })
                    Spacer(Modifier.size(4.dp))
                    FilterChip(selected = lang == "en", onClick = { vm.setLang("en") }, label = { Text("EN") })
                    Spacer(Modifier.size(8.dp))
                }
            )
        },
        bottomBar = {
            NavigationBar {
                listOf("chat" to "💬", "form" to "📝", "perf" to "⚡", "settings" to "⚙").forEachIndexed { i, (k, icon) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Text(icon, fontSize = 18.sp) }, label = { Text(S.get(k, lang)) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> ChatScreen(vm)
                1 -> FormScreen(vm)
                2 -> PerfScreen(vm)
                else -> SettingsScreen(vm)
            }
        }
    }
}

@Composable
private fun OfflineBadge(online: Boolean, lang: String) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.background(if (online) Good.copy(alpha = .15f) else Warn.copy(alpha = .15f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)) {
        Box(Modifier.size(8.dp).background(if (online) Good else Warn, CircleShape))
        Spacer(Modifier.size(4.dp))
        Text(S.get(if (online) "online" else "offline", lang), fontSize = 12.sp)
    }
}

// ------------------------------------------------------------------ Chat
@Composable
fun ChatScreen(vm: AppViewModel) {
    val lang = vm.uiLang.value
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text?.length) {
        if (vm.messages.isNotEmpty()) listState.animateScrollToItem(vm.messages.size)
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Text(vm.status.value, fontSize = 11.sp, color = MaterialTheme.colorScheme.outline,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
            item {
                Text(S.get("welcome", lang), modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                vm.pack.value?.let { Text("📦 ${it.info.name} v${it.info.version} · ${it.info.chunkCount} passages · loaded in ${it.loadMillis} ms", fontSize = 11.sp) }
            }
            items(vm.messages) { MessageBubble(it, lang) }
            item { Spacer(Modifier.height(8.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text(S.get("ask_hint", lang)) }, maxLines = 4)
            Spacer(Modifier.size(8.dp))
            if (vm.busy.value) OutlinedButton(onClick = vm::stop) { Text(S.get("stop", lang)) }
            else Button(onClick = { vm.ask(input.trim()); input = "" }, enabled = input.isNotBlank()) { Text(S.get("send", lang)) }
        }
    }
}

@Composable
private fun MessageBubble(m: ChatMessage, lang: String) {
    val bg = when {
        m.fromUser -> MaterialTheme.colorScheme.primaryContainer
        m.refused -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = if (m.fromUser) Alignment.End else Alignment.Start) {
        Column(Modifier.widthIn(max = 320.dp).background(bg, RoundedCornerShape(14.dp)).padding(10.dp)) {
            Text(if (m.text.isEmpty() && m.streaming) "…" else m.text)
            if (m.hits.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(S.get("sources", lang), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                m.hits.forEachIndexed { i, h -> Citation(i + 1, h.chunk.title, h.chunk.source, h.chunk.text, h.score) }
            }
            m.metrics?.let {
                val throttle = if (it.throttle != ThrottleLevel.NORMAL) " · ${it.throttle}" else ""
                // Extractive mode streams words, not model tokens: showing tok/s there would misstate FR-001.
                val line = if (it.engine == "extractive") "extractive (no model) · retrieval %d ms%s".format(it.retrievalMs, throttle)
                    else "%s · %.1f tok/s · TTFT %d ms · retrieval %d ms%s".format(it.engine, it.tokensPerSec, it.ttftMs, it.retrievalMs, throttle)
                Text(line, fontSize = 10.sp, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun Citation(n: Int, title: String, source: String, text: String, score: Float) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 2.dp)) {
        Text("[$n] $title — $source", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
        if (open) Text("${text.take(500)}\n(similarity %.2f)".format(score), fontSize = 11.sp)
    }
}

// ------------------------------------------------------------------ Form assist
@Composable
fun FormScreen(vm: AppViewModel) {
    val lang = vm.uiLang.value
    var convo by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp).imePadding()) {
        Text(if (lang == "gu") vm.form.titleGu else vm.form.titleEn, style = MaterialTheme.typography.titleLarge)
        Text("CropTrack · ${vm.savedSurveys.value} saved offline", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(convo, { convo = it }, Modifier.fillMaxWidth(), label = { Text(S.get("describe", lang)) }, minLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            Button(onClick = {
                val n = vm.fillFromConversation(convo)
                msg = if (lang == "gu") "$n વિગતો ભરાઈ" else "$n fields pre-filled"
            }, enabled = convo.isNotBlank()) { Text(S.get("fill", lang)) }
            OutlinedButton(onClick = { vm.formValues.clear(); convo = ""; msg = "" }) { Text(S.get("clear", lang)) }
        }
        if (msg.isNotEmpty()) Text(msg, color = Good)
        vm.form.fields.forEach { f ->
            val value = vm.formValues[f.id] ?: ""
            val label = (if (lang == "gu") f.labelGu else f.labelEn) + if (f.required) " *" else ""
            OutlinedTextField(value, { vm.formValues[f.id] = it }, Modifier.fillMaxWidth().padding(vertical = 3.dp),
                label = { Text(label) }, singleLine = true,
                isError = f.required && value.isBlank(),
                supportingText = if (f.options.isNotEmpty()) ({ Text(f.options.joinToString(" / "), fontSize = 10.sp) }) else null)
        }
        Button(onClick = { msg = S.get(if (vm.saveSurvey()) "saved" else "missing", lang) },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(S.get("save", lang)) }
    }
}

// ------------------------------------------------------------------ Performance (FR-001, FR-003, FR-005)
@Composable
fun PerfScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.refreshResources() }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val runs = vm.perf.filter { it.engine != "extractive" }
            val avg = if (runs.isEmpty()) 0.0 else runs.map { it.tokensPerSec }.average()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("Tokens/s (target ≥ 8)", if (runs.isEmpty()) "—" else "%.1f".format(avg),
                    if (runs.isEmpty()) null else avg >= 8, Modifier.weight(1f))
                val ev = vm.eval.value
                Metric("Groundedness (≥ 85%)", ev?.let { "%.0f%%".format(it.groundedPct) } ?: "—",
                    ev?.let { it.groundedPct >= 85 }, Modifier.weight(1f))
            }
        }
        item {
            val p = vm.pack.value
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("Pack load (≤ 10 s)", p?.let { "${it.loadMillis} ms" } ?: "—", p?.let { it.loadMillis <= 10_000 }, Modifier.weight(1f))
                Metric("Data cost / query", "0 bytes", true, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("Model", vm.engineName.value ?: "extractive", null, Modifier.weight(1f))
                Metric("Model load", vm.modelLoadMs.value?.let { "%.1f s".format(it / 1000.0) } ?: "—", null, Modifier.weight(1f))
            }
        }
        item {
            vm.resources.value?.let { r ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Resources · ${r.level}", fontWeight = FontWeight.SemiBold,
                            color = when (r.level) { ThrottleLevel.NORMAL -> Good; ThrottleLevel.REDUCED -> Warn; else -> Bad })
                        Text("Battery ${r.batteryPct}%${if (r.charging) " (charging)" else ""} · ${r.batteryTempC}°C")
                        Text("App memory ${r.appPssMb} MB · free RAM ${r.availMemMb} MB")
                        Text("Status: ${r.reason}", fontSize = 12.sp)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::runEval, enabled = !vm.evalRunning.value) {
                    Text(if (vm.evalRunning.value) "Running…" else "Run evaluation")
                }
                OutlinedButton(onClick = vm::refreshResources) { Text("Refresh") }
            }
        }
        vm.eval.value?.let { ev ->
            item {
                Text("Eval: ${ev.correct}/${ev.total} grounded retrievals · ${ev.genRuns} generation runs · avg %.1f tok/s".format(ev.avgTokensPerSec),
                    fontWeight = FontWeight.SemiBold)
            }
            items(ev.details) { Text(it, fontSize = 12.sp) }
        }
        item { Text("Recent answers", fontWeight = FontWeight.SemiBold) }
        itemsIndexed(vm.perf) { _, m ->
            Text("%s · %d tok · %.1f tok/s · TTFT %d ms · %s".format(m.engine, m.tokens, m.tokensPerSec, m.ttftMs, m.throttle), fontSize = 12.sp)
        }
    }
}

@Composable
private fun Metric(label: String, value: String, pass: Boolean?, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(12.dp)) {
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                color = when (pass) { true -> Good; false -> Bad; null -> MaterialTheme.colorScheme.onSurface })
        }
    }
}

// ------------------------------------------------------------------ Settings (DOM-05, DOM-06)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.importModel(uri)
        }
        Text("On-device model", style = MaterialTheme.typography.titleMedium)
        Text(vm.engineName.value?.let { "✓ $it · loaded in ${vm.modelLoadMs.value} ms · runs fully offline" }
            ?: "No model loaded – answers use extractive mode", fontSize = 13.sp)
        Text("Use a model converted for current MediaPipe/LiteRT, e.g. gemma3-1b-it-int4.task from Hugging Face " +
            "\"litert-community\" (accept the Gemma terms first). Copy it to the phone, then import.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
        OutlinedButton(onClick = vm::retryModel,
            enabled = !vm.busy.value && !vm.evalRunning.value && vm.importProgress.value == null) {
            Text("Scan for models again")
        }
        Button(onClick = { picker.launch(arrayOf("*/*")) },
            enabled = vm.importProgress.value == null && !vm.busy.value && !vm.evalRunning.value) {
            Text("Import model file (.bin / .task)")
        }
        vm.modelProblem.value?.let { problem ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Model not loaded", fontWeight = FontWeight.SemiBold)
                    Text(problem, fontSize = 12.sp)
                    OutlinedButton(onClick = vm::retryModel, modifier = Modifier.padding(top = 6.dp),
                        enabled = vm.importProgress.value == null && !vm.busy.value && !vm.evalRunning.value) { Text("Retry") }
                }
            }
        }
        vm.importProgress.value?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        if (vm.modelStatus.value.isNotEmpty()) Text(vm.modelStatus.value, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)

        Text("Knowledge pack", style = MaterialTheme.typography.titleMedium)
        vm.pack.value?.let { Text("${it.info.name} · v${it.info.version} · ${it.info.chunkCount} passages · built ${it.info.createdAt} · signature verified ✓") }

        Text("Update server", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(vm.serverUrl.value, vm::setServerUrl, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("https://server/packs") })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = vm::checkUpdate, enabled = vm.online.value && vm.serverUrl.value.isNotBlank()) { Text("Check for update") }
            OutlinedButton(onClick = vm::rollback, enabled = vm.canRollback.value) { Text("Rollback") }
        }
        if (vm.syncStatus.value.isNotEmpty()) Text(vm.syncStatus.value, color = MaterialTheme.colorScheme.primary)

        Text("Anonymised telemetry", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(vm.consent.value, vm::setConsent)
            Spacer(Modifier.size(8.dp))
            Text("Share usage counters (no questions, names or locations) when online")
        }
        if (vm.consent.value) Text(vm.telemetryPreview(), fontSize = 11.sp)
    }
}
