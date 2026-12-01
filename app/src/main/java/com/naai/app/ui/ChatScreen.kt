package com.naai.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import android.net.Uri
import com.naai.app.ai.Net
import com.naai.app.ai.Files
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.DisposableEffect
import android.net.ConnectivityManager
import android.net.Network

@Composable
fun rememberOnline(): Boolean {
    val ctx = LocalContext.current
    var online by remember { mutableStateOf(Net.isOnline(ctx)) }
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { online = true }
            override fun onLost(network: Network) { online = false }
        }
        try { cm.registerDefaultNetworkCallback(cb) } catch (ignored: Exception) { }
        onDispose { try { cm.unregisterNetworkCallback(cb) } catch (ignored: Exception) { } }
    }
    return online
}

fun decodeThumb(path: String, target: Int = 400): Bitmap? = try {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > target * 2) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
} catch (e: Exception) { null }

@Composable
fun Thumb(path: String, modifier: Modifier) {
    val bmp = remember(path) { decodeThumb(path) }
    if (bmp != null) Image(bmp.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(Color.White.copy(0.08f)))
}

// ---------- minimal Markdown ----------
private fun splitBlocks(t: String): List<Pair<Boolean, String>> {
    val out = mutableListOf<Pair<Boolean, String>>()
    t.split("```").forEachIndexed { i, p ->
        if (i % 2 == 1) out.add(true to p.substringAfter('\n', p).trimEnd())
        else if (p.isNotBlank()) out.add(false to p.trim('\n'))
    }
    return out
}

private fun inline(s: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < s.length) {
        if (s.startsWith("**", i)) {
            val e = s.indexOf("**", i + 2)
            if (e > 0) { withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s.substring(i + 2, e)) }; i = e + 2 }
            else { append(s[i]); i++ }
        } else if (s[i] == '`') {
            val e = s.indexOf('`', i + 1)
            if (e > 0) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color.White.copy(0.14f))) { append(s.substring(i + 1, e)) }
                i = e + 1
            } else { append(s[i]); i++ }
        } else { append(s[i]); i++ }
    }
}

@Composable
fun Md(text: String) {
    val blocks = remember(text) { splitBlocks(text) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { (code, body) ->
            if (code) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(0.55f)).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                    Text(body, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Color(0xFF9CF5C8))
                }
            } else {
                body.split("\n").forEach { line ->
                    val h = line.trimStart()
                    when {
                        h.startsWith("#") -> Text(inline(h.trimStart('#').trim()), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        h.startsWith("- ") || h.startsWith("* ") ->
                            Row { Text("•  ", fontSize = 15.sp); Text(inline(h.drop(2)), fontSize = 15.sp, lineHeight = 21.sp) }
                        h.isBlank() -> Spacer(Modifier.height(2.dp))
                        else -> Text(inline(line), fontSize = 15.sp, lineHeight = 21.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun Bubble(m: UiMsg, vm: ChatVM, onImage: (String) -> Unit) {
    val look = LocalLook.current
    val lang = LocalLang.current
    val clip = LocalClipboardManager.current
    val isUser = m.role == "user"
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
        val shape = RoundedCornerShape(look.radius)
        val mod = Modifier.widthIn(max = 330.dp).clip(shape).let {
            if (isUser) it.background(Brush.linearGradient(listOf(look.a.copy(0.30f), look.b.copy(0.30f)))).border(1.dp, look.a.copy(0.4f), shape)
            else it.background(Color.White.copy(0.08f)).border(1.dp, Color.White.copy(0.14f), shape)
        }
        Column(mod.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (m.images.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.images.forEach { p -> Thumb(p, Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)).clickable { onImage(p) }) }
                }
            }
            m.files.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AttachFile, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(f, fontSize = 13.sp)
                }
            }
            if (isUser) {
                if (m.text.isNotBlank()) SelectionContainer { Text(m.text, fontSize = 15.sp, lineHeight = 21.sp) }
            } else {
                if (m.text.isBlank() && m.errKind.isEmpty()) TypingDots()
                else if (m.text.isNotBlank()) SelectionContainer { Md(m.text) }
                if (m.errKind.isNotEmpty()) {
                    Text(aiErrorText(lang, m.errKind, m.errDetail), color = Color(0xFFFF8A80), fontSize = 13.sp)
                    TextButton(onClick = { vm.retry() }) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(s("retry")) }
                }
            }
        }
        if (m.text.isNotBlank()) {
            Row {
                if (!isUser) TextButton(onClick = { clip.setText(AnnotatedString(m.text)) }) { Text(s("copy"), fontSize = 12.sp) }
                if (isUser) TextButton(onClick = { vm.remember(m) }, enabled = !m.remembered) {
                    Text(if (m.remembered) s("saved") else s("remember"), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun AttachChip(a: Attachment, vm: ChatVM, onImage: (String) -> Unit, onText: (Attachment) -> Unit) {
    val look = LocalLook.current
    val lang = LocalLang.current
    Glass(Modifier.width(150.dp), radius = 14.dp) {
        Column(Modifier.padding(8.dp)) {
            if (a.isImage && a.state == 1) {
                Thumb(a.imagePath, Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(10.dp)).clickable { onImage(a.imagePath) })
            } else {
                Row(Modifier.clickable(enabled = a.state == 1 && !a.isImage) { onText(a) }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (a.isImage) Icons.Default.Image else Icons.Default.Description, null, Modifier.size(18.dp), tint = look.a)
                    Spacer(Modifier.width(4.dp))
                    Text(a.name, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(4.dp))
            val sizeTxt = if (a.size >= 0) String.format(java.util.Locale.US, "%.1f MB", a.size / 1048576.0) else ""
            when (a.state) {
                0 -> {
                    LinearProgressIndicator(progress = { a.progress }, Modifier.fillMaxWidth())
                    Text("${Str.t(lang, "processing")} ${(a.progress * 100).toInt()}%  $sizeTxt", fontSize = 10.sp, color = Color.White.copy(0.7f))
                }
                1 -> {
                    Text(sizeTxt + if (a.truncated) "  ·  " + Str.t(lang, "truncated") else "", fontSize = 10.sp, color = Color.White.copy(0.7f))
                }
                else -> Text(Str.t(lang, "fe_" + a.error), fontSize = 10.sp, color = Color(0xFFFF8A80))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Icon(Icons.Default.Close, "remove", Modifier.size(20.dp).clickable { vm.removeAttachment(a) })
            }
        }
    }
}

@Composable
fun ChatScreen(vm: ChatVM) {
    val look = LocalLook.current
    val ctx = LocalContext.current
    val ready = vm.prefs.modelPath.value.isNotBlank()
    val listState = rememberLazyListState()
    var bigImage by remember { mutableStateOf<String?>(null) }
    var textPreview by remember { mutableStateOf<Attachment?>(null) }

    val imgPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { vm.add(it, true) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.add(it, false) }

    LaunchedEffect(vm.messages.size, vm.messages.lastOrNull()?.text?.length) {
        if (vm.messages.isNotEmpty()) listState.scrollToItem(vm.messages.size - 1)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(if (ready) look.a else Color(0xFFFF5252), CircleShape))
            Spacer(Modifier.width(8.dp))
            GradText("NaAi", 24)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { vm.newChat() }) { Icon(Icons.Default.Add, s("new_chat")) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (vm.messages.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(84.dp).background(Brush.linearGradient(listOf(look.a, look.b)), CircleShape).padding(3.dp)) {
                        Box(Modifier.fillMaxSize().background(Bg, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.AutoAwesome, null, Modifier.size(38.dp), tint = look.a)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    GradText(s("welcome"), 22)
                    Spacer(Modifier.height(6.dp))
                    Text(s("welcome_sub"), color = Color.White.copy(0.65f), fontSize = 14.sp)
                    if (!ready) {
                        Spacer(Modifier.height(10.dp))
                        Text(s("err_nomodel"), color = Color(0xFFFFB74D), fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(18.dp))
                    Glass(Modifier.fillMaxWidth()) { Box(Modifier.padding(14.dp)) { FloatingSwitchRow(vm.prefs) } }
                }
            } else {
                LazyColumn(state = listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(vm.messages, key = { it.id }) { Bubble(it, vm) { p -> bigImage = p } }
                }
            }
        }
        // input area
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (vm.attachments.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    vm.attachments.forEach { AttachChip(it, vm, { p -> bigImage = p }, { a -> textPreview = a }) }
                }
            }
            Glass(Modifier.fillMaxWidth(), radius = 28.dp, strong = true) {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
                    IconButton(onClick = { imgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Default.Image, s("image"))
                    }
                    IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }) { Icon(Icons.Default.AttachFile, s("file")) }
                    TextField(
                        vm.input, { vm.input = it }, Modifier.weight(1f),
                        placeholder = { Text(s("hint")) }, maxLines = 5,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                    val canSend = vm.input.isNotBlank() || vm.attachments.any { it.state == 1 }
                    Box(
                        Modifier.padding(4.dp).size(44.dp)
                            .background(Brush.linearGradient(listOf(look.a, look.b)), CircleShape)
                            .clip(CircleShape)
                            .clickable(enabled = vm.sending || (canSend && vm.attachments.none { it.state == 0 })) {
                                if (vm.sending) vm.stop()
                                else vm.send()
                            },
                        contentAlignment = Alignment.Center
                    ) { Icon(if (vm.sending) Icons.Default.Stop else Icons.Default.Send, s("send"), tint = Color.Black) }
                }
            }
        }
    }

    bigImage?.let { p ->
        Dialog(onDismissRequest = { bigImage = null }) {
            val bmp = remember(p) { decodeThumb(p, 1200) }
            if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { bigImage = null }, contentScale = ContentScale.Fit)
        }
    }
    textPreview?.let { a ->
        AlertDialog(
            onDismissRequest = { textPreview = null },
            title = { Text(a.name, maxLines = 1) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(a.text.take(3000), fontSize = 12.sp, fontFamily = FontFamily.Monospace) } },
            confirmButton = { TextButton(onClick = { textPreview = null }) { Text(s("close")) } }
        )
    }
}
