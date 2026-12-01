package com.naai.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.min

class FileError(val code: String) : Exception(code)
class Extracted(val text: String, val truncated: Boolean)

object Files {
    const val MAX_BYTES = 100L * 1024 * 1024
    val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp")
    val DOC_EXT = setOf("pdf", "txt", "docx", "xlsx", "pptx", "csv", "json", "xml", "zip")
    val IMAGE_MIME = setOf("image/jpeg", "image/png", "image/webp")

    class Info(val name: String, val size: Long, val mime: String?)

    fun info(ctx: Context, uri: Uri): Info {
        var name = "file"
        var size = -1L
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) c.getString(ni)?.let { name = it }
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (ignored: Exception) { }
        return Info(name.substringAfterLast('/'), size, ctx.contentResolver.getType(uri))
    }

    fun dataUrl(path: String): String? = try {
        "data:image/jpeg;base64," + Base64.encodeToString(File(path).readBytes(), Base64.NO_WRAP)
    } catch (e: Exception) { null }

    /** Decodes, rotates (EXIF), downsizes (max 1600px) and stores a JPEG copy in app-private storage. */
    suspend fun prepareImage(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        (cr.openInputStream(uri) ?: throw FileError("read")).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw FileError("corrupt")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = (cr.openInputStream(uri) ?: throw FileError("read")).use { BitmapFactory.decodeStream(it, null, o2) }
            ?: throw FileError("corrupt")
        ensureActive()
        val rot = try {
            cr.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } ?: 1
        } catch (e: Exception) { 1 }
        val m = Matrix()
        when (rot) { 6 -> m.postRotate(90f); 3 -> m.postRotate(180f); 8 -> m.postRotate(270f) }
        val scale = min(1f, 1600f / max(bmp.width, bmp.height))
        m.postScale(scale, scale)
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        val dir = File(ctx.filesDir, "images").apply { mkdirs() }
        val f = File(dir, UUID.randomUUID().toString() + ".jpg")
        FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (out !== bmp) bmp.recycle()
        out.recycle()
        f.absolutePath
    }

    suspend fun extractText(
        ctx: Context, uri: Uri, ext: String, size: Long, maxChars: Int, onProgress: (Float) -> Unit
    ): Extracted = withContext(Dispatchers.IO) {
        val chk: () -> Unit = { ensureActive() }
        val r = try {
            when (ext) {
                "pdf" -> pdf(ctx, uri, size, maxChars, onProgress, chk)
                "docx", "xlsx", "pptx" -> office(ctx, uri, ext, size, maxChars, onProgress, chk)
                "zip" -> zip(ctx, uri, size, maxChars, onProgress, chk)
                else -> plain(ctx, uri, size, maxChars, onProgress, chk)
            }
        } catch (e: OutOfMemoryError) {
            throw FileError("memory")
        } catch (e: InvalidPasswordException) {
            throw FileError("encrypted")
        } catch (e: IOException) {
            throw FileError("corrupt")
        }
        if (r.text.isBlank()) throw FileError("empty")
        r
    }

    // ---- helpers ----
    private class PStream(
        src: InputStream, val total: Long, val cb: (Float) -> Unit, val chk: () -> Unit
    ) : FilterInputStream(src) {
        var n = 0L
        private var last = -1f
        private fun tick(k: Int) {
            if (k <= 0) return
            n += k
            if (n > MAX_BYTES) throw FileError("too_large")
            chk()
            if (total > 0) {
                val p = (n.toFloat() / total).coerceAtMost(1f)
                if (p - last >= 0.01f) { last = p; cb(p) }
            }
        }
        override fun read(): Int { val r = super.read(); if (r >= 0) tick(1); return r }
        override fun read(b: ByteArray, off: Int, len: Int): Int { val r = super.read(b, off, len); tick(r); return r }
    }

    private fun open(ctx: Context, uri: Uri, total: Long, cb: (Float) -> Unit, chk: () -> Unit): InputStream =
        PStream(ctx.contentResolver.openInputStream(uri) ?: throw FileError("read"), total, cb, chk)

    private fun readLimited(i: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var left = limit
        while (left > 0) {
            val k = i.read(buf, 0, min(buf.size, left))
            if (k < 0) break
            out.write(buf, 0, k)
            left -= k
        }
        return out.toByteArray()
    }

    private fun decode(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")

    private fun xmlText(xml: String, para: String, tag: String): String {
        val sb = StringBuilder()
        val re = Regex("<" + tag + "(?:\\s[^>]*)?>([^<]*)</" + tag + ">|</" + para + ">")
        for (m in re.findAll(xml)) {
            if (m.value.startsWith("</")) sb.append('\n') else sb.append(decode(m.groupValues[1]))
        }
        return sb.toString()
    }

    private fun plain(ctx: Context, uri: Uri, size: Long, maxChars: Int, cb: (Float) -> Unit, chk: () -> Unit): Extracted =
        open(ctx, uri, size, cb, chk).use { ins ->
            val r = InputStreamReader(ins, Charsets.UTF_8)
            val sb = StringBuilder()
            val buf = CharArray(8192)
            var trunc = false
            while (true) {
                val k = r.read(buf)
                if (k < 0) break
                sb.append(buf, 0, k)
                if (sb.length >= maxChars) { sb.setLength(maxChars); trunc = true; break }
            }
            cb(1f)
            Extracted(sb.toString().removePrefix("\uFEFF"), trunc)
        }

    private fun office(
        ctx: Context, uri: Uri, ext: String, size: Long, maxChars: Int, cb: (Float) -> Unit, chk: () -> Unit
    ): Extracted {
        val wanted: (String) -> Boolean = when (ext) {
            "docx" -> { n -> n == "word/document.xml" }
            "pptx" -> { n -> n.startsWith("ppt/slides/slide") && n.endsWith(".xml") }
            else -> { n -> n == "xl/sharedStrings.xml" || (n.startsWith("xl/worksheets/sheet") && n.endsWith(".xml")) }
        }
        val parts = linkedMapOf<String, String>()
        ZipInputStream(open(ctx, uri, size, cb, chk)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (!e.isDirectory && wanted(e.name)) parts[e.name] = String(readLimited(z, 12_000_000), Charsets.UTF_8)
                chk()
                e = z.nextEntry
            }
        }
        fun num(n: String) = Regex("(\\d+)").find(n.substringAfterLast('/'))?.value?.toIntOrNull() ?: 0
        val sb = StringBuilder()
        when (ext) {
            "docx" -> parts["word/document.xml"]?.let { sb.append(xmlText(it, "w:p", "w:t")) }
            "pptx" -> parts.keys.sortedBy { num(it) }.forEachIndexed { i, k ->
                if (sb.length <= maxChars) sb.append("## Slide ${i + 1}\n").append(xmlText(parts[k]!!, "a:p", "a:t")).append('\n')
            }
            else -> {
                val shared = ArrayList<String>()
                parts["xl/sharedStrings.xml"]?.let { x ->
                    Regex("<si>(.*?)</si>", RegexOption.DOT_MATCHES_ALL).findAll(x)
                        .forEach { shared.add(xmlText(it.groupValues[1], "zzz", "t").trim()) }
                }
                val rowRe = Regex("<row\\b[^>]*[^/]>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
                val cellRe = Regex("<c\\b([^>]*?)(?:/>|>(.*?)</c>)", RegexOption.DOT_MATCHES_ALL)
                val vRe = Regex("<v>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
                val tRe = Regex("\\bt=\"(\\w+)\"")
                val sheets = parts.keys.filter { it.startsWith("xl/worksheets/") }.sortedBy { num(it) }
                outer@ for ((i, name) in sheets.withIndex()) {
                    sb.append("## Sheet ${i + 1}\n")
                    for (row in rowRe.findAll(parts[name]!!)) {
                        val cells = cellRe.findAll(row.groupValues[1]).map { c ->
                            val t = tRe.find(c.groupValues[1])?.groupValues?.get(1)
                            val inner = c.groupValues[2]
                            val v = vRe.find(inner)?.groupValues?.get(1)
                            when (t) {
                                "s" -> v?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                                "inlineStr" -> xmlText(inner, "zzz", "t")
                                else -> decode(v ?: "")
                            }
                        }.toList()
                        sb.append(cells.joinToString("\t")).append('\n')
                        if (sb.length > maxChars) break@outer
                    }
                }
            }
        }
        var trunc = false
        if (sb.length > maxChars) { sb.setLength(maxChars); trunc = true }
        cb(1f)
        return Extracted(sb.toString(), trunc)
    }

    private fun zip(ctx: Context, uri: Uri, size: Long, maxChars: Int, cb: (Float) -> Unit, chk: () -> Unit): Extracted {
        val sb = StringBuilder("ZIP archive contents:\n")
        var total = 0L
        var entries = 0
        var trunc = false
        val textExt = setOf("txt", "csv", "json", "xml", "md", "html", "htm", "log", "yml", "yaml", "ini", "kt", "java", "py", "js", "css", "sql")
        ZipInputStream(open(ctx, uri, size, cb, chk)).use { z ->
            var e = z.nextEntry
            while (e != null && entries < 5000) {
                chk()
                entries++
                if (entries <= 300) sb.append("- ").append(e.name).append(if (e.isDirectory) "/" else "").append('\n') else trunc = true
                val ex = e.name.substringAfterLast('.', "").lowercase()
                if (!e.isDirectory && ex in textExt && total < 2_000_000 && sb.length < maxChars) {
                    val b = readLimited(z, 200_000)
                    total += b.size
                    sb.append("\n### ").append(e.name).append('\n').append(String(b, Charsets.UTF_8)).append('\n')
                }
                e = z.nextEntry
            }
        }
        if (sb.length > maxChars) { sb.setLength(maxChars); trunc = true }
        cb(1f)
        return Extracted(sb.toString(), trunc)
    }

    private fun pdf(ctx: Context, uri: Uri, size: Long, maxChars: Int, cb: (Float) -> Unit, chk: () -> Unit): Extracted {
        val tmp = File.createTempFile("naai", ".pdf", ctx.cacheDir)
        return try {
            open(ctx, uri, size, { cb(it * 0.5f) }, chk).use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
            PDDocument.load(tmp).use { doc ->
                val n = doc.numberOfPages
                val st = PDFTextStripper()
                val sb = StringBuilder()
                var trunc = false
                for (p in 1..n) {
                    chk()
                    st.startPage = p
                    st.endPage = p
                    sb.append(st.getText(doc)).append('\n')
                    cb(0.5f + 0.5f * p / n)
                    if (sb.length >= maxChars) {
                        trunc = p < n || sb.length > maxChars
                        sb.setLength(min(sb.length, maxChars))
                        break
                    }
                }
                Extracted(sb.toString(), trunc)
            }
        } finally {
            tmp.delete()
        }
    }
}
