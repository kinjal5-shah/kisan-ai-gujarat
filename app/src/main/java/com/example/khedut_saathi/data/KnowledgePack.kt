package com.example.khedut_saathi.data

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.zip.ZipFile

data class Chunk(
    val id: String,
    val title: String,
    val source: String,
    val lang: String,
    val text: String,
    val vec: FloatArray,
)

data class PackInfo(val name: String, val version: Int, val createdAt: String, val chunkCount: Int)

data class Hit(val chunk: Chunk, val score: Float)

class KnowledgePack(val info: PackInfo, val chunks: List<Chunk>, private val idf: FloatArray, val loadMillis: Long) {
    /** Brute-force cosine search; the pack is small (hundreds-low thousands of chunks) so this is ms-level. */
    fun search(query: String, k: Int = 4): List<Hit> {
        val q = HashEmbedder.embed(query, idf)
        return chunks.asSequence()
            .map { Hit(it, HashEmbedder.dot(q, it.vec)) }
            .sortedByDescending { it.score }
            .take(k)
            .toList()
    }
}

class PackVerificationException(msg: String) : Exception(msg)

/** Pack format: zip { manifest.json, chunks.jsonl, signature.sig } — see tools/pack_builder. */
object PackIO {
    private fun readEntry(zip: ZipFile, name: String): ByteArray {
        val e = zip.getEntry(name) ?: throw PackVerificationException("Missing $name")
        return zip.getInputStream(e).use { s ->
            val bos = ByteArrayOutputStream()
            s.copyTo(bos); bos.toByteArray()
        }
    }

    private fun floats(b64: String): FloatArray {
        val fb = ByteBuffer.wrap(Base64.decode(b64, Base64.NO_WRAP)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val v = FloatArray(fb.remaining()).also { fb.get(it) }
        if (v.size != HashEmbedder.DIM) throw PackVerificationException("Bad vector size ${v.size}")
        return v
    }

    private fun publicKey(context: Context) = KeyFactory.getInstance("EC").generatePublic(
        X509EncodedKeySpec(context.assets.open("pack_pub.der").use { it.readBytes() })
    )

    /** Verifies the ECDSA(P-256, SHA-256) signature and parses the pack. Throws on any tampering. */
    fun loadVerified(context: Context, file: File): KnowledgePack {
        val t0 = System.nanoTime()
        ZipFile(file).use { zip ->
            val manifestBytes = readEntry(zip, "manifest.json")
            val chunkBytes = readEntry(zip, "chunks.jsonl")
            val sig = readEntry(zip, "signature.sig")
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey(context))
            verifier.update(manifestBytes)
            verifier.update(chunkBytes)
            if (!verifier.verify(sig)) throw PackVerificationException("Signature invalid")

            val m = JSONObject(String(manifestBytes, Charsets.UTF_8))
            if (m.getString("embedder") != HashEmbedder.NAME || m.getInt("dim") != HashEmbedder.DIM) {
                throw PackVerificationException("Embedder mismatch")
            }
            val chunks = ArrayList<Chunk>()
            String(chunkBytes, Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }.forEach { line ->
                val o = JSONObject(line)
                chunks.add(Chunk(o.getString("id"), o.getString("title"), o.getString("source"),
                    o.getString("lang"), o.getString("text"), floats(o.getString("vec"))))
            }
            val info = PackInfo(m.getString("name"), m.getInt("version"), m.getString("createdAt"), chunks.size)
            return KnowledgePack(info, chunks, floats(m.getString("idf")), (System.nanoTime() - t0) / 1_000_000)
        }
    }
}

/** Owns active/previous pack files: atomic install and rollback (DOM-05). */
class PackStore(private val context: Context) {
    private val dir = File(context.filesDir, "packs").apply { mkdirs() }
    private val active = File(dir, "active.pack")
    private val previous = File(dir, "previous.pack")

    fun ensureBundledInstalled() {
        if (active.exists()) return
        context.assets.open("packs/bundled.pack").use { input ->
            File(dir, "active.tmp").outputStream().use { input.copyTo(it) }
        }
        File(dir, "active.tmp").renameTo(active)
    }

    fun load(): KnowledgePack = PackIO.loadVerified(context, active)

    fun canRollback() = previous.exists()

    /** Verifies [candidate] first; only then swaps it in, keeping the old one for rollback. */
    fun install(candidate: File): KnowledgePack {
        val newPack = PackIO.loadVerified(context, candidate)
        val current = runCatching { load() }.getOrNull()
        if (current != null && newPack.info.version <= current.info.version) {
            throw PackVerificationException("Not newer (have v${current.info.version}, got v${newPack.info.version})")
        }
        if (active.exists()) { previous.delete(); active.renameTo(previous) }
        candidate.copyTo(active, overwrite = true)
        return newPack
    }

    fun rollback(): KnowledgePack {
        if (!previous.exists()) throw PackVerificationException("No previous pack")
        PackIO.loadVerified(context, previous) // make sure it is still valid
        val tmp = File(dir, "swap.tmp")
        active.renameTo(tmp); previous.renameTo(active); tmp.renameTo(previous)
        return load()
    }
}

