package com.naai.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.naai.app.NaAiApp
import com.naai.app.ai.*
import com.naai.app.data.ChatMessage
import com.naai.app.data.Conversation
import com.naai.app.data.Memory
import com.naai.app.data.Prefs
import com.naai.app.overlay.FloatingService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import java.io.File

class UiMsg(
    val id: Long, val role: String, initial: String,
    val images: List<String>, val files: List<String>, val fileCtx: String
) {
    var text by mutableStateOf(initial)
    var errKind by mutableStateOf("")
    var errDetail by mutableStateOf("")
    var remembered by mutableStateOf(false)
}

class Attachment(val id: Long, val name: String, val size: Long, val isImage: Boolean) {
    var progress by mutableFloatStateOf(0f)
    var state by mutableIntStateOf(0) // 0 processing, 1 ready, 2 error
    var error by mutableStateOf("")
    var truncated by mutableStateOf(false)
    var text: String = ""
    var imagePath: String = ""
    var job: Job? = null
}

fun aiErrorKey(k: String) = when (k) {
    "NOMODEL" -> "err_nomodel"
    "NOVISION" -> "err_novision"
    "LOAD" -> "err_load"
    "GEN" -> "err_gen"
    else -> "err_unknown"
}

fun aiErrorText(lang: String, kind: String, detail: String): String {
    val base = Str.t(lang, aiErrorKey(kind))
    return if (detail.isNotBlank() && kind in setOf("LOAD", "GEN", "UNKNOWN")) "$base\n($detail)" else base
}

class ChatVM(app: Application) : AndroidViewModel(app) {
    private val na = app as NaAiApp
    val prefs: Prefs get() = na.prefs
    private val dao = na.db.dao()

    val messages = mutableStateListOf<UiMsg>()
    val attachments = mutableStateListOf<Attachment>()
    var input by mutableStateOf("")
    var sending by mutableStateOf(false)
    var convId by mutableLongStateOf(0L)
    private var job: Job? = null
    private var uid = 1L
    private var aid = 1L

    fun conversations(q: String): Flow<List<Conversation>> = if (q.isBlank()) dao.conversations() else dao.search(q.trim())
    val memories: Flow<List<Memory>> get() = dao.memories()

    // ---------- conversations ----------
    fun newChat() {
        job?.cancel()
        attachments.toList().forEach { discard(it) }
        attachments.clear()
        messages.clear()
        convId = 0L
        sending = false
        input = ""
    }

    fun openConversation(id: Long) {
        job?.cancel()
        sending = false
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { dao.messages(id) }
            messages.clear()
            list.forEach {
                messages.add(
                    UiMsg(
                        uid++, it.role, it.text,
                        it.imagePaths.split("|").filter { p -> p.isNotEmpty() },
                        it.fileNames.split("|").filter { p -> p.isNotEmpty() }, it.fileContext
                    )
                )
            }
            convId = id
        }
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.imagePathsOf(id).forEach { deleteImages(it) }
            dao.deleteConversation(id)
        }
        if (convId == id) newChat()
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            dao.allImagePaths().forEach { deleteImages(it) }
            dao.clearAll()
        }
        newChat()
    }

    private fun deleteImages(joined: String) {
        joined.split("|").filter { it.isNotEmpty() }.forEach { runCatching { File(it).delete() } }
    }

    fun wipeEverything() {
        job?.cancel()
        FloatingService.stop(na)
        viewModelScope.launch(Dispatchers.IO) {
            LocalLlm.close()
            na.db.clearAllTables()
            File(na.filesDir, "images").deleteRecursively()
            File(na.filesDir, "models").deleteRecursively()
            prefs.clearAll()
        }
        messages.clear(); attachments.clear(); convId = 0L; sending = false; input = ""
    }

    // ---------- memory ----------
    fun addMemory(t: String) {
        if (t.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) { dao.insertMemory(Memory(text = t.trim().take(400), createdAt = System.currentTimeMillis())) }
    }
    fun deleteMemory(id: Long) { viewModelScope.launch(Dispatchers.IO) { dao.deleteMemory(id) } }
    fun clearMemories() { viewModelScope.launch(Dispatchers.IO) { dao.clearMemories() } }
    fun remember(m: UiMsg) { addMemory(m.text); m.remembered = true }

    // ---------- attachments ----------
    private fun discard(a: Attachment) {
        a.job?.cancel()
        if (a.imagePath.isNotEmpty()) runCatching { File(a.imagePath).delete() }
    }

    fun removeAttachment(a: Attachment) { discard(a); attachments.remove(a) }

    fun add(uris: List<Uri>, image: Boolean) {
        val ctx = na.applicationContext
        uris.forEach { uri ->
            val info = Files.info(ctx, uri)
            val a = Attachment(aid++, info.name, info.size, image)
            attachments.add(a)
            a.job = viewModelScope.launch {
                try {
                    val ext = info.name.substringAfterLast('.', "").lowercase()
                    if (info.size > Files.MAX_BYTES) throw FileError("too_large")
                    if (image) {
                        if (ext !in Files.IMAGE_EXT && info.mime !in Files.IMAGE_MIME) throw FileError("unsupported")
                        a.imagePath = Files.prepareImage(ctx, uri)
                    } else {
                        if (ext !in Files.DOC_EXT) throw FileError("unsupported")
                        val r = Files.extractText(ctx, uri, ext, info.size, prefs.maxChars.value) { a.progress = it }
                        a.text = r.text
                        a.truncated = r.truncated
                    }
                    a.progress = 1f
                    a.state = 1
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FileError) {
                    a.state = 2; a.error = e.code
                } catch (e: OutOfMemoryError) {
                    a.state = 2; a.error = "memory"
                } catch (e: Exception) {
                    a.state = 2; a.error = "read"
                }
            }
        }
    }

    // ---------- sending ----------
    fun send() {
        val txt = input.trim()
        val ready = attachments.filter { it.state == 1 }
        if (sending || (txt.isEmpty() && ready.isEmpty())) return
        if (attachments.any { it.state == 0 }) return
        val images = ready.filter { it.isImage }.map { it.imagePath }
        val docs = ready.filter { !it.isImage }
        val fileCtx = docs.joinToString("\n\n") {
            "[Attached file: ${it.name}${if (it.truncated) " (truncated)" else ""}]\n${it.text}"
        }
        // failed attachments are dropped (never pretended to be analyzed)
        attachments.filter { it.state == 2 }.forEach { discard(it) }
        attachments.clear()
        input = ""
        val m = UiMsg(uid++, "user", txt, images, ready.map { it.name }, fileCtx)
        messages.add(m)
        runReply(m)
    }

    fun retry() {
        if (sending) return
        val last = messages.lastOrNull() ?: return
        if (last.role == "assistant" && last.errKind.isNotEmpty()) messages.remove(last)
        runReply(null)
    }

    fun stop() { job?.cancel() }

    private fun titleOf(m: UiMsg) = m.text.take(48).ifBlank { m.files.firstOrNull() ?: "Image" }

    private suspend fun save(m: UiMsg) {
        if (!prefs.saveHist.value) return
        val now = System.currentTimeMillis()
        if (convId == 0L) convId = dao.insertConversation(Conversation(title = titleOf(m), updatedAt = now))
        dao.insertMessage(
            ChatMessage(
                conversationId = convId, role = m.role, text = m.text, imagePaths = m.images.joinToString("|"),
                fileNames = m.files.joinToString("|"), fileContext = m.fileCtx, createdAt = now
            )
        )
        dao.touch(convId, now)
    }

    private suspend fun systemPrompt(): String {
        val sb = StringBuilder(
            "You are NaAi, a smart and honest assistant running fully on the user's phone (offline, no cloud). " +
                "Answer in the language the user writes in (app language: ${Str.name(prefs.lang.value)}). " +
                "Be accurate, clear and concise. Help with any lawful request: science, maths, code, writing, daily questions. " +
                "Never invent facts, numbers, quotes, sources or abilities. If you are unsure or do not know, say so plainly. " +
                "You cannot browse the web, know recent events, or see anything except the text the user typed and file text provided. " +
                "For maths and code, work step by step and double-check. Politely refuse only requests that cause serious harm. " +
                "Use Markdown sparingly."
        )
        if (prefs.memOn.value) {
            val mem = withContext(Dispatchers.IO) { dao.memoryTexts() }
            if (mem.isNotEmpty()) sb.append("\n\nFacts the user asked you to remember:\n").append(mem.joinToString("\n") { "- $it" })
        }
        prefs.instr.value.takeIf { it.isNotBlank() }?.let { sb.append("\n\nUser's custom instructions:\n").append(it) }
        return sb.toString()
    }

    private fun runReply(newUser: UiMsg?) {
        val reply = UiMsg(uid++, "assistant", "", emptyList(), emptyList(), "")
        job = viewModelScope.launch {
            sending = true
            try {
                if (newUser != null) save(newUser)
                val hist = messages.filter { it.errKind.isEmpty() }.takeLast(14)
                messages.add(reply)
                // The on-device text model cannot see images: say so honestly instead of pretending.
                if (hist.lastOrNull { it.role == "user" }?.images?.isNotEmpty() == true) throw AiException(AiException.Kind.NOVISION)
                val api = hist.map { m ->
                    var t = m.text
                    if (m.fileCtx.isNotBlank()) t += "\n\n" + m.fileCtx
                    if (m.images.isNotEmpty()) t += "\n[an image was attached earlier - not visible to you]"
                    ApiMsg(m.role, t)
                }
                val full = LocalLlm.chat(na, prefs, systemPrompt(), api) { reply.text += it }
                reply.text = full
                save(reply)
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    if (reply.text.isBlank()) messages.remove(reply) else save(reply)
                }
                throw e
            } catch (e: AiException) {
                reply.errKind = e.kind.name
                reply.errDetail = e.detail
            } catch (e: Exception) {
                reply.errKind = "UNKNOWN"
                reply.errDetail = e.message ?: ""
            } finally {
                sending = false
            }
        }
    }

    // ---------- on-device model management ----------
    var modelBusy by mutableStateOf(false)
    var modelProgress by mutableFloatStateOf(0f)
    var modelMsg by mutableStateOf("")
    private var modelJob: Job? = null
    private fun L(k: String) = Str.t(prefs.lang.value, k)

    private suspend fun adopt(f: File) = withContext(Dispatchers.IO) {
        val old = prefs.modelPath.value
        if (old.isNotBlank() && old != f.absolutePath) runCatching { File(old).delete() }
        prefs.modelPath.value = f.absolutePath
    }

    private fun runModelJob(block: suspend () -> Unit) {
        if (modelBusy) return
        modelBusy = true
        modelProgress = 0f
        modelMsg = ""
        modelJob = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                modelMsg = ""
                throw e
            } catch (e: FileError) {
                modelMsg = "⚠️ " + L("fe_" + e.code)
            } catch (e: AiException) {
                modelMsg = "⚠️ " + aiErrorText(prefs.lang.value, e.kind.name, e.detail)
            } catch (e: Exception) {
                modelMsg = "⚠️ " + (e.message ?: "")
            } finally {
                modelBusy = false
            }
        }
    }

    fun importModel(uri: Uri) = runModelJob {
        val ctx = na.applicationContext
        val info = Files.info(ctx, uri)
        withContext(Dispatchers.IO) { LocalLlm.close() }
        val f = LocalLlm.importFile(ctx, uri, info.name, info.size) { modelProgress = it }
        adopt(f)
        modelMsg = "✅ " + f.name
    }

    fun downloadModel(url: String, token: String) = runModelJob {
        withContext(Dispatchers.IO) { LocalLlm.close() }
        val f = LocalLlm.download(na.applicationContext, url.trim(), token) { modelProgress = it }
        adopt(f)
        modelMsg = "✅ " + f.name
    }

    fun loadModelNow() = runModelJob {
        modelMsg = L("local_loading")
        LocalLlm.chat(na, prefs, "", listOf(ApiMsg("user", "Reply with the single word OK."))) { }
        modelMsg = "✅ " + L("local_ready")
    }

    fun cancelModelJob() { modelJob?.cancel() }

    fun deleteModel() {
        viewModelScope.launch(Dispatchers.IO) {
            LocalLlm.close()
            runCatching { File(prefs.modelPath.value).delete() }
            prefs.modelPath.value = ""
        }
        modelMsg = ""
    }
}
