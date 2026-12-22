package com.example.khedut_saathi.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.khedut_saathi.data.KnowledgePack
import com.example.khedut_saathi.data.PackStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Emits true while a validated internet connection exists (drives the offline indicator). */
fun onlineFlow(context: Context): Flow<Boolean> = callbackFlow {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    fun current() = cm.getNetworkCapabilities(cm.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    val cb = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { trySend(current()) }
        override fun onLost(network: Network) { trySend(current()) }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(current()) }
    }
    trySend(current())
    cm.registerDefaultNetworkCallback(cb)
    awaitClose { cm.unregisterNetworkCallback(cb) }
}.distinctUntilChanged()

class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var serverUrl: String
        get() = p.getString("serverUrl", "") ?: ""
        set(v) = p.edit().putString("serverUrl", v.trim().trimEnd('/')).apply()
    var telemetryConsent: Boolean
        get() = p.getBoolean("consent", false)
        set(v) = p.edit().putBoolean("consent", v).apply()
    var uiLang: String
        get() = p.getString("uiLang", "gu") ?: "gu"
        set(v) = p.edit().putString("uiLang", v).apply()
}

private fun httpGet(url: String, dest: File? = null): String {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 10_000; c.readTimeout = 60_000
    try {
        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode} for $url")
        return if (dest != null) {
            c.inputStream.use { i -> dest.outputStream().use { i.copyTo(it) } }; ""
        } else c.inputStream.bufferedReader().use { it.readText() }
    } finally { c.disconnect() }
}

/**
 * OTA pack updates (DOM-05). Server layout:  <serverUrl>/latest.json  → {"version": 2, "pack": "pack-v2.pack"}
 * The downloaded pack is signature-verified by [PackStore.install] before it replaces the active one;
 * the previous pack is kept for rollback.
 */
class UpdateManager(private val context: Context, private val store: PackStore) {
    suspend fun checkAndInstall(serverUrl: String, currentVersion: Int): KnowledgePack? = withContext(Dispatchers.IO) {
        require(serverUrl.isNotBlank()) { "Server URL not set" }
        val latest = JSONObject(httpGet("$serverUrl/latest.json"))
        if (latest.getInt("version") <= currentVersion) return@withContext null
        val tmp = File(context.cacheDir, "download.pack")
        httpGet("$serverUrl/${latest.getString("pack")}", tmp)
        try { store.install(tmp) } finally { tmp.delete() }
    }
}

/**
 * Anonymised, consent-based usage metrics (DOM-06). Only counters and timings are kept —
 * never question text, names or locations.
 */
class Telemetry(context: Context, private val settings: Settings) {
    private val p = context.getSharedPreferences("telemetry", Context.MODE_PRIVATE)

    fun record(lang: String, offline: Boolean, grounded: Boolean, tokensPerSec: Double) {
        if (!settings.telemetryConsent) return
        p.edit()
            .putInt("queries", p.getInt("queries", 0) + 1)
            .putInt("q_$lang", p.getInt("q_$lang", 0) + 1)
            .putInt("offline", p.getInt("offline", 0) + if (offline) 1 else 0)
            .putInt("refused", p.getInt("refused", 0) + if (grounded) 0 else 1)
            .putFloat("tpsSum", p.getFloat("tpsSum", 0f) + tokensPerSec.toFloat())
            .apply()
    }

    fun snapshot(): JSONObject = JSONObject().apply {
        for (k in listOf("queries", "q_en", "q_gu", "offline", "refused")) put(k, p.getInt(k, 0))
        val q = p.getInt("queries", 0)
        put("avgTokensPerSec", if (q > 0) p.getFloat("tpsSum", 0f) / q else 0)
    }

    /** POSTs pending counters and resets them on success. */
    suspend fun sync(serverUrl: String): Boolean = withContext(Dispatchers.IO) {
        if (!settings.telemetryConsent || serverUrl.isBlank()) return@withContext false
        val body = snapshot().toString().toByteArray()
        val c = URL("$serverUrl/telemetry").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body) }
            val ok = c.responseCode in 200..299
            if (ok) p.edit().clear().apply()
            ok
        } catch (e: Exception) { false } finally { c.disconnect() }
    }
}
