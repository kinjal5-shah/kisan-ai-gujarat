package com.example.khedut_saathi.form

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FormField(
    val id: String,
    val labelEn: String,
    val labelGu: String,
    val type: String,          // text | number | date | choice
    val required: Boolean,
    val options: List<String>,
)

data class FormSchema(val id: String, val titleEn: String, val titleGu: String, val fields: List<FormField>)

object FormSchemaLoader {
    fun load(context: Context): FormSchema {
        val o = JSONObject(context.assets.open("croptrack_form.json").bufferedReader().use { it.readText() })
        val arr = o.getJSONArray("fields")
        val fields = (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            val opts = f.optJSONArray("options") ?: JSONArray()
            FormField(f.getString("id"), f.getString("label_en"), f.getString("label_gu"), f.getString("type"),
                f.optBoolean("required"), (0 until opts.length()).map { opts.getString(it) })
        }
        return FormSchema(o.getString("id"), o.getString("title_en"), o.getString("title_gu"), fields)
    }
}

/**
 * Conversation-to-form filling for the CropTrack crop survey form (DOM-04).
 * Deterministic bilingual (en/gu) slot extraction: runs instantly, offline, and never invents values.
 */
object FormExtractor {

    private val crops = mapOf(
        "groundnut" to listOf("groundnut", "peanut", "મગફળી", "સીંગ"),
        "cotton" to listOf("cotton", "કપાસ"),
        "wheat" to listOf("wheat", "ઘઉં"),
        "castor" to listOf("castor", "એરંડા", "દિવેલા"),
        "cumin" to listOf("cumin", "jeera", "જીરું", "જીરુ"),
        "bajra" to listOf("bajra", "pearl millet", "બાજરી", "બાજરો"),
        "paddy" to listOf("paddy", "rice", "ડાંગર"),
        "sesame" to listOf("sesame", "til", "તલ"),
    )
    private val seasons = mapOf(
        "kharif" to listOf("kharif", "monsoon", "ખરીફ", "ચોમાસુ", "ચોમાસું"),
        "rabi" to listOf("rabi", "winter", "રવી", "શિયાળુ"),
        "summer" to listOf("summer", "zaid", "ઉનાળુ", "ઉનાળું"),
    )
    private val soils = mapOf(
        "black" to listOf("black soil", "black", "કાળી"),
        "sandy" to listOf("sandy", "રેતાળ"),
        "loamy" to listOf("loamy", "loam", "ગોરાડુ"),
        "clay" to listOf("clay", "ચીકણી"),
    )
    private val irrigation = mapOf(
        "drip" to listOf("drip", "ટપક"),
        "sprinkler" to listOf("sprinkler", "ફુવારા"),
        "canal" to listOf("canal", "નહેર"),
        "borewell" to listOf("borewell", "tubewell", "bore", "બોર", "કૂવ"),
        "rainfed" to listOf("rainfed", "rain-fed", "unirrigated", "વરસાદ", "બિનપિયત"),
    )

    private fun normaliseDigits(s: String) = buildString {
        for (c in s) append(if (c in '૦'..'૯') '0' + (c - '૦') else c)
    }

    /** ASCII keywords need word boundaries ("rice" must not match "price"); Gujarati uses substring match. */
    private fun matches(text: String, word: String) =
        if (word.all { it.code < 128 }) Regex("\\b${Regex.escape(word)}\\b").containsMatchIn(text) else text.contains(word)

    private fun lookup(text: String, dict: Map<String, List<String>>) =
        dict.entries.firstOrNull { (_, words) -> words.any { matches(text, it) } }?.key

    /** Returns only the fields it is confident about; the caller merges them into the form. */
    fun extract(input: String, today: Date = Date()): Map<String, String> {
        val t = normaliseDigits(input).lowercase()
        val out = LinkedHashMap<String, String>()

        Regex("(?:my name is|name[:\\s]+)\\s*([a-z][a-z ]{1,30}?)(?=[,.]| from| in| village|$)").find(t)
            ?.let { out["farmer_name"] = it.groupValues[1].trim().split(" ").joinToString(" ") { w -> w.replaceFirstChar(Char::uppercase) } }
        Regex("(?:મારું|મારુ)\\s+નામ\\s+([\\p{L}\\p{M}]+(?:\\s+[\\p{L}\\p{M}]+)?)").find(t)
            ?.let { out["farmer_name"] = it.groupValues[1].removeSuffix(" છે").trim() }

        Regex("(?:village|from)\\s+([a-z]+)").find(t)
            ?.let { out["village"] = it.groupValues[1].replaceFirstChar(Char::uppercase) }
        Regex("ગામ\\s+([\\p{L}\\p{M}]+)").find(t)?.let { out["village"] = it.groupValues[1] }
        Regex("([\\p{L}\\p{M}]+)\\s+ગામ").find(t)?.let { m ->
            if (m.groupValues[1] !in listOf("મારું", "મારુ", "અમારું")) out["village"] = m.groupValues[1]
        }

        lookup(t, crops)?.let { out["crop"] = it }
        lookup(t, seasons)?.let { out["season"] = it }
        lookup(t, soils)?.let { out["soil_type"] = it }
        lookup(t, irrigation)?.let { out["irrigation"] = it }

        Regex("(\\d+(?:\\.\\d+)?)\\s*(acres?|એકર|vigha|bigha|વીઘા|વિઘા|hectares?|ha\\b|હેક્ટર)").find(t)?.let { m ->
            val n = m.groupValues[1].toDouble()
            val unit = m.groupValues[2]
            val acres = when {
                unit.startsWith("hect") || unit == "ha" || unit == "હેક્ટર" -> n * 2.471
                unit in listOf("vigha", "bigha", "વીઘા", "વિઘા") -> n * 0.395 // Gujarat vigha ≈ 0.395 acre
                else -> n
            }
            out["area_acres"] = "%.2f".format(Locale.US, acres)
        }

        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        Regex("(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4})").find(t)?.let { m ->
            out["sowing_date"] = "%s-%02d-%02d".format(m.groupValues[3], m.groupValues[2].toInt(), m.groupValues[1].toInt())
        } ?: run {
            if (t.contains("today") || t.contains("આજે")) out["sowing_date"] = fmt.format(today)
            if (t.contains("yesterday") || t.contains("ગઈકાલે")) out["sowing_date"] = fmt.format(Date(today.time - 86_400_000))
        }
        return out
    }
}

/** Saved surveys wait locally and are synced later (offline-first). */
class SurveyStore(context: Context) {
    private val file = File(context.filesDir, "surveys.jsonl")

    fun save(formId: String, values: Map<String, String>) {
        val o = JSONObject().put("form", formId).put("savedAt", System.currentTimeMillis())
            .put("values", JSONObject(values as Map<*, *>)).put("synced", false)
        file.appendText(o.toString() + "\n")
    }

    fun count(): Int = if (file.exists()) file.readLines().count { it.isNotBlank() } else 0
}
