package com.example.khedut_saathi

import com.example.khedut_saathi.data.HashEmbedder
import com.example.khedut_saathi.form.FormExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

class HashEmbedderTest {
    @Test
    fun tokenizesGujaratiWithCombiningMarks() {
        assertEquals(listOf("મગફળીની", "વાવણી", "ક્યારે", "કરવી", "sow", "groundnut", "12"),
            HashEmbedder.words("મગફળીની વાવણી ક્યારે કરવી? Sow-groundnut 12"))
    }

    /** Golden values produced by tools/pack_builder/embedder.py — guarantees pack vectors and query vectors match. */
    @Test
    fun matchesPythonPackBuilder() {
        val golden = "16:1,17:1,42:-1,56:1,78:1,88:1,93:1,115:-1,161:1,172:-1,180:1,183:-1,184:-1,203:-1,209:1,214:-1,215:-1,220:1,277:1,285:1,286:-1,288:1,294:1,351:1,364:-1,373:1,392:1,402:-1,429:-1,437:1,465:1,489:1,490:-1,500:1,506:1,549:1,602:1,612:-1,674:1,675:1,680:-1,681:-1,687:-1,689:-1,725:1,730:-1,745:-1,786:1,795:1,804:1,807:1,809:-1,813:-1,826:-1,839:1,850:-1,882:1,904:1,932:-1,976:1,1001:-1,1012:1"
            .split(",").associate { it.substringBefore(':').toInt() to it.substringAfter(':').toFloat() }
        val v = HashEmbedder.embed("મગફળીની વાવણી ક્યારે કરવી? sow groundnut")
        val scale = 1f / sqrt(golden.size.toFloat())
        for (i in v.indices) assertTrue("dim $i", abs(v[i] - (golden[i] ?: 0f) * scale) < 1e-5f)
    }
}

class FormExtractorTest {
    private val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse("2026-12-18")!!

    @Test
    fun english() {
        val r = FormExtractor.extract("My name is Ramesh Patel, village Jetpur, groundnut on 3 acres, kharif, black soil, drip, sown today", today)
        assertEquals("Ramesh Patel", r["farmer_name"])
        assertEquals("Jetpur", r["village"])
        assertEquals("groundnut", r["crop"])
        assertEquals("3.00", r["area_acres"])
        assertEquals("kharif", r["season"])
        assertEquals("black", r["soil_type"])
        assertEquals("drip", r["irrigation"])
        assertEquals("2026-12-18", r["sowing_date"])
    }

    @Test
    fun gujarati() {
        val r = FormExtractor.extract("મારું નામ રમેશ છે, ગામ જેતપુર, ૧૦ વીઘામાં મગફળી, ખરીફ, ટપક પિયત, ૧૫/૦૬/૨૦૨૬ વાવણી", today)
        assertEquals("રમેશ", r["farmer_name"])
        assertEquals("જેતપુર", r["village"])
        assertEquals("groundnut", r["crop"])
        assertEquals("3.95", r["area_acres"])
        assertEquals("kharif", r["season"])
        assertEquals("drip", r["irrigation"])
        assertEquals("2026-06-15", r["sowing_date"])
    }

    @Test
    fun noFalseCropFromSubstring() {
        assertEquals(null, FormExtractor.extract("the price is high")["crop"])
    }
}
