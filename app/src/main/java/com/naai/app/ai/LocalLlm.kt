package com.naai.app.ai

import android.content.Context
import android.net.Uri
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.naai.app.data.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/**
 * NaAi's own engine: an open-source LLM running fully on the phone through Google MediaPipe
 * LLM Inference. No API key, no server, works offline once a model file is on the device.
 */
object LocalLlm {
    val MODEL_EXT = setOf("task", "bin")

    private var llm: LlmInference? = null
    private var loadedPath = ""
    private var loadedCtx = 0
    @Volatile private var onPart: ((String, Boolean) -> Unit)? = null
    @Volatile private var onErr: ((Throwable) -> Unit)? = null
    private val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    fun modelsDir(ctx: Context): File = File(ctx.filesDir, "models").apply { mkdirs() }

    @Synchronized
    fun close() {
        try { llm?.close() } catch (ignored: Throwable) { }
        llm = null
        loadedPath = ""
    }

    suspend fun ensureLoaded(ctx: Context, prefs: Prefs): LlmInference = withContext(Dispatchers.IO) {
        val path = prefs.modelPath.value
        if (path.isBlank() || !File(path).isFile) throw AiException(AiException.Kind.NOMODEL)
        val cur = llm
        if (cur != null && loadedPath == path && loadedCtx == prefs.ctxTokens.value) return@withContext cur
        close()
        try {
            val opts = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(path)
                .setMaxTokens(prefs.ctxTokens.value)
                .setMaxTopK(40)
                .setResultListener { part, done -> onPart?.invoke(part, done) }
                .setErrorListener { e -> onErr?.invoke(e) }
                .build()
            val created = LlmInference.createFromOptions(ctx.applicationContext, opts)
            llm = created
            loadedPath = path
            loadedCtx = prefs.ctxTokens.value
            created
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            throw AiException(AiException.Kind.LOAD, e.message ?: "")
        }
    }

    suspend fun chat(ctx: Context, prefs: Prefs, system: String, msgs: List<ApiMsg>, onDelta: (String) -> Unit): String {
        val engine = ensureLoaded(ctx, prefs)
        val prompt = buildPrompt(system, msgs, prefs.template.value, prefs.ctxTokens.value)
        val out = suspendCancellableCoroutine<String> { cont ->
            val sb = StringBuilder()
            onPart = { part, done ->
                if (part.isNotEmpty()) { sb.append(part); onDelta(part) }
                if (done && cont.isActive) cont.resume(sb.toString())
            }
            onErr = { e -> if (cont.isActive) cont.resumeWithException(AiException(AiException.Kind.GEN, e.message ?: "")) }
            cont.invokeOnCancellation {
                onPart = null
                onErr = null
                try { engine.javaClass.getMethod("cancelGenerateResponseAsync").invoke(engine) } catch (ignored: Throwable) { }
            }
            try {
                engine.generateResponseAsync(prompt)
            } catch (e: Exception) {
                if (cont.isActive) cont.resumeWithException(AiException(AiException.Kind.GEN, e.message ?: ""))
            }
        }
        onPart = null
        onErr = null
        if (out.isBlank()) throw AiException(AiException.Kind.UNKNOWN, "empty answer")
        return out.trim()
    }

    /** Builds a chat-template prompt that fits the context window (newest turns win). */
    fun buildPrompt(system: String, msgs: List<ApiMsg>, template: String, ctxTokens: Int): String {
        val budget = ((ctxTokens - 400).coerceAtLeast(200) * 2.5).toInt()
        var used = system.length
        val turns = ArrayList<Pair<String, String>>()
        for (m in msgs.asReversed()) {
            val room = budget - used
            if (room < 200 && turns.isNotEmpty()) break
            var t = m.text
            if (t.length > room) t = t.take(max(room, 200)) + "\n[…trimmed to fit the model's context]"
            turns.add(0, m.role to t)
            used += t.length
        }
        while (turns.isNotEmpty() && turns.first().first != "user") turns.removeAt(0)
        val sb = StringBuilder()
        if (template == "chatml") {
            if (system.isNotBlank()) sb.append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
            for ((r, t) in turns) sb.append("<|im_start|>").append(if (r == "user") "user" else "assistant").append('\n').append(t).append("<|im_end|>\n")
            sb.append("<|im_start|>assistant\n")
        } else {
            var first = true
            for ((r, t) in turns) {
                if (r == "user") {
                    sb.append("<start_of_turn>user\n")
                    if (first && system.isNotBlank()) sb.append(system).append("\n\n")
                    sb.append(t).append("<end_of_turn>\n")
                } else {
                    sb.append("<start_of_turn>model\n").append(t).append("<end_of_turn>\n")
                }
                first = false
            }
            sb.append("<start_of_turn>model\n")
        }
        return sb.toString()
    }

    private fun copy(ins: InputStream, out: OutputStream, total: Long, onProgress: (Float) -> Unit, chk: () -> Unit) {
        val buf = ByteArray(65536)
        var done = 0L
        var last = -1f
        while (true) {
            chk()
            val k = ins.read(buf)
            if (k < 0) break
            out.write(buf, 0, k)
            done += k
            if (total > 0) {
                val p = done.toFloat() / total
                if (p - last >= 0.01f) { last = p; onProgress(p) }
            }
        }
    }

    private fun safeName(n: String) = n.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "model.task" }

    suspend fun importFile(ctx: Context, uri: Uri, name: String, size: Long, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val safe = safeName(name)
            if (safe.substringAfterLast('.', "").lowercase() !in MODEL_EXT) throw FileError("unsupported")
            val dir = modelsDir(ctx)
            if (size > 0 && size > dir.usableSpace - 300L * 1024 * 1024) throw FileError("space")
            val tmp = File(dir, "import.part")
            try {
                (ctx.contentResolver.openInputStream(uri) ?: throw FileError("read")).use { ins ->
                    tmp.outputStream().use { out -> copy(ins, out, size, onProgress) { ensureActive() } }
                }
                val dest = File(dir, safe)
                dest.delete()
                tmp.renameTo(dest)
                dest
            } catch (e: IOException) {
                ensureActive()
                throw FileError("read")
            } finally {
                tmp.delete()
            }
        }

    suspend fun download(ctx: Context, url: String, token: String, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            if (!url.startsWith("https://")) throw FileError("unsupported")
            val req = try {
                Request.Builder().url(url).apply { if (token.isNotBlank()) header("Authorization", "Bearer " + token.trim()) }.build()
            } catch (e: IllegalArgumentException) {
                throw FileError("unsupported")
            }
            val name = safeName(url.substringBefore('?').substringAfterLast('/'))
            if (name.substringAfterLast('.', "").lowercase() !in MODEL_EXT) throw FileError("unsupported")
            val call = http.newCall(req)
            val handle = coroutineContext[Job]!!.invokeOnCompletion { if (it != null) call.cancel() }
            val dir = modelsDir(ctx)
            val part = File(dir, "download.part")
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw FileError(if (resp.code == 401 || resp.code == 403) "denied" else "read")
                    val body = resp.body ?: throw FileError("read")
                    val total = body.contentLength()
                    if (total > 0 && total > dir.usableSpace - 300L * 1024 * 1024) throw FileError("space")
                    body.byteStream().use { ins -> part.outputStream().use { out -> copy(ins, out, total, onProgress) { ensureActive() } } }
                }
                val dest = File(dir, name)
                dest.delete()
                part.renameTo(dest)
                dest
            } catch (e: IOException) {
                ensureActive()
                throw FileError("read")
            } finally {
                handle.dispose()
                part.delete()
            }
        }
}
