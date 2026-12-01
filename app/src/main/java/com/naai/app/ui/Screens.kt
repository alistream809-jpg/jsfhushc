package com.naai.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.naai.app.BuildConfig
import com.naai.app.data.Prefs
import com.naai.app.overlay.FloatingService
import com.naai.app.overlay.OrbView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

fun safeStart(ctx: Context, i: Intent) {
    try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(ctx, Str.t(Locale.getDefault().language.let { l -> if (Str.langs.any { it.first == l }) l else "en" }, "err_open"), Toast.LENGTH_SHORT).show()
    }
}

// ---------------- floating button switch (permission flow) ----------------
@Composable
fun FloatingSwitchRow(prefs: Prefs) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf(false) }
    var showPerm by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun enable() {
        prefs.floatOn.value = true
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        FloatingService.start(ctx)
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME && pending && android.provider.Settings.canDrawOverlays(ctx)) {
                pending = false
                enable()
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    ToggleRow(s("float_on"), s("float_desc"), prefs.floatOn.value) { on ->
        if (on) {
            if (android.provider.Settings.canDrawOverlays(ctx)) enable() else showPerm = true
        } else {
            prefs.floatOn.value = false
            FloatingService.stop(ctx)
        }
    }
    if (showPerm) {
        AlertDialog(
            onDismissRequest = { showPerm = false },
            title = { Text(s("perm_title")) },
            text = { Text(s("perm_body")) },
            confirmButton = {
                TextButton(onClick = {
                    showPerm = false
                    pending = true
                    safeStart(ctx, Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)))
                }) { Text(s("open_settings")) }
            },
            dismissButton = { TextButton(onClick = { showPerm = false }) { Text(s("cancel")) } }
        )
    }
}

// ---------------- history ----------------
@Composable
fun HistoryScreen(vm: ChatVM, onOpen: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var confirmAll by remember { mutableStateOf(false) }
    val list by remember(q) { vm.conversations(q) }.collectAsState(emptyList())
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            GradText(s("hist"), 24)
            Spacer(Modifier.weight(1f))
            if (list.isNotEmpty() && q.isBlank()) TextButton(onClick = { confirmAll = true }) { Text(s("delete_all")) }
        }
        OutlinedTextField(
            q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            placeholder = { Text(s("history_search")) }, leadingIcon = { Icon(Icons.Default.Search, null) }
        )
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(s("history_empty"), color = Color.White.copy(0.6f)) }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.id }) { c ->
                    Glass(Modifier.fillMaxWidth().clickable { vm.openConversation(c.id); onOpen() }, radius = 16.dp) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = 15.sp)
                                Text(fmt.format(Date(c.updatedAt)), fontSize = 11.sp, color = Color.White.copy(0.55f))
                            }
                            IconButton(onClick = { vm.deleteConversation(c.id) }) { Icon(Icons.Default.Delete, s("delete")) }
                        }
                    }
                }
            }
        }
    }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false }, text = { Text(s("delete_all_q")) },
        confirmButton = { TextButton(onClick = { confirmAll = false; vm.clearHistory() }) { Text(s("delete_all")) } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text(s("cancel")) } }
    )
}

// ---------------- phone tools ----------------
private data class AppItem(val label: String, val pkg: String)

private fun gb(b: Long) = String.format(Locale.US, "%.1f GB", b / 1073741824.0)

@Composable
fun ToolsScreen() {
    val ctx = LocalContext.current
    val look = LocalLook.current
    var tick by remember { mutableIntStateOf(0) }
    var apps by remember { mutableStateOf(emptyList<AppItem>()) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { AppItem(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
                .distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
        }
    }
    val shown = remember(apps, q) { if (q.isBlank()) apps else apps.filter { it.label.contains(q, true) } }
    val dev = remember(tick) {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val fs = StatFs(Environment.getDataDirectory().path)
        listOf(
            "${Build.MANUFACTURER} ${Build.MODEL}  ·  Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "${if (lvl >= 0) lvl * 100 / scale else 0}%" + (if (st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL) " ⚡" else "") + "  ·  $temp °C",
            "${gb(fs.availableBlocksLong * fs.blockSizeLong)} / ${gb(fs.blockCountLong * fs.blockSizeLong)}"
        )
    }
    val pages = listOf(
        "Wi‑Fi" to android.provider.Settings.ACTION_WIFI_SETTINGS,
        "Bluetooth" to android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,
        s("display") to android.provider.Settings.ACTION_DISPLAY_SETTINGS,
        s("sound") to android.provider.Settings.ACTION_SOUND_SETTINGS,
        s("battery") to android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS,
        s("storage") to android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
        s("apps") to android.provider.Settings.ACTION_APPLICATION_SETTINGS,
        s("language") to android.provider.Settings.ACTION_LOCALE_SETTINGS
    )
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Box(Modifier.padding(16.dp, 10.dp)) { GradText(s("phone"), 24) } }
        item {
            Section(s("t_device")) {
                Text("📱 ${dev[0]}", fontSize = 14.sp)
                Text("🔋 ${s("battery")}: ${dev[1]}", fontSize = 14.sp)
                Text("💾 ${s("storage")}: ${dev[2]} ${s("free")}", fontSize = 14.sp)
                TextButton(onClick = { tick++ }) { Icon(Icons.Default.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("↻") }
            }
        }
        item {
            Section(s("t_pages")) {
                pages.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, action) -> GlassButton(label, Modifier.weight(1f)) { safeStart(ctx, Intent(action)) } }
                    }
                }
                GlassButton(s("assistant"), Modifier.fillMaxWidth()) { safeStart(ctx, Intent(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS)) }
                Text(s("assist_note"), fontSize = 12.sp, color = Color.White.copy(0.6f))
            }
        }
        item {
            Column(Modifier.padding(16.dp, 7.dp)) {
                GradText(s("t_apps"), 16)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text(s("search_apps")) }, leadingIcon = { Icon(Icons.Default.Search, null) })
            }
        }
        items(shown, key = { it.pkg }) { a ->
            val icon = remember(a.pkg) { runCatching { ctx.packageManager.getApplicationIcon(a.pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
            Row(
                Modifier.fillMaxWidth().clickable {
                    val li = ctx.packageManager.getLaunchIntentForPackage(a.pkg)
                    if (li != null) safeStart(ctx, li)
                }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) Image(icon, null, Modifier.size(38.dp)) else Box(Modifier.size(38.dp).background(look.a.copy(0.2f), RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(14.dp))
                Text(a.label, fontSize = 15.sp)
            }
        }
    }
}

// ---------------- iOS transformation ----------------
@Composable
fun IosScreen(prefs: Prefs) {
    val ctx = LocalContext.current
    val packs = listOf("orb" to "Orb", "ring" to "Ring", "spark" to "Spark", "ios" to "iOS")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Box(Modifier.padding(16.dp, 10.dp)) { GradText(s("ios_title"), 24) }
        Section(s("ios_title")) {
            ToggleRow(s("ios_style"), null, prefs.ios.value) { prefs.ios.value = it }
            ToggleRow(s("ios_glass"), null, prefs.glass.value) { prefs.glass.value = it }
            ToggleRow(s("ios_panels"), null, prefs.panels.value) { prefs.panels.value = it }
            Text(s("theme"), fontSize = 14.sp)
            Chips(listOf("neon" to "Neon", "ocean" to "Ocean", "aurora" to "Aurora", "mono" to "Mono"), prefs.theme.value) { prefs.theme.value = it }
        }
        Section(s("icon_pack")) {
            Chips(packs, prefs.iconPack.value) { prefs.iconPack.value = it; FloatingService.refresh() }
            AndroidView(
                factory = { c -> OrbView(c) },
                update = { it.pack = prefs.iconPack.value; it.speed = prefs.animSpeed.value },
                modifier = Modifier.size(90.dp).align(Alignment.CenterHorizontally)
            )
        }
        Section(s("transition")) {
            Chips(listOf("fade" to s("tr_fade"), "slide" to s("tr_slide"), "scale" to s("tr_scale")), prefs.transition.value) { prefs.transition.value = it }
            SliderRow(s("anim_speed"), prefs.animSpeed.value, 0f..2f, String.format(Locale.US, "%.1fx", prefs.animSpeed.value)) {
                prefs.animSpeed.value = it; FloatingService.refresh()
            }
            SliderRow(s("blur"), prefs.blur.value.toFloat(), 0f..60f, prefs.blur.value.toString()) { prefs.blur.value = it.toInt() }
        }
        Section(s("ios_actions")) {
            GlassButton(s("wallpaper"), Modifier.fillMaxWidth()) {
                safeStart(ctx, Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), s("wallpaper")))
            }
            GlassButton(s("display"), Modifier.fillMaxWidth()) { safeStart(ctx, Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)) }
            GlassButton(s("goodlock"), Modifier.fillMaxWidth()) {
                val gl = ctx.packageManager.getLaunchIntentForPackage("com.samsung.android.goodlock")
                safeStart(ctx, gl ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=Good%20Lock&c=apps")))
            }
            GlassButton(s("devopts"), Modifier.fillMaxWidth()) { safeStart(ctx, Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
        }
        Section(s("about")) { Text(s("ios_limits"), fontSize = 13.sp, color = Color.White.copy(0.75f)) }
    }
}

// ---------------- settings ----------------
@Composable
fun SettingsScreen(vm: ChatVM, onAbout: () -> Unit) {
    val prefs = vm.prefs
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var langMenu by remember { mutableStateOf(false) }
    var newFact by remember { mutableStateOf("") }
    var confirmWipe by remember { mutableStateOf(false) }
    val mems by vm.memories.collectAsState(emptyList())
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf(prefs.hfToken) }
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importModel(uri) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Box(Modifier.padding(16.dp, 10.dp)) { GradText(s("settings"), 24) }

        Section(s("g_general")) {
            Text(s("language"), fontSize = 14.sp)
            Box {
                GlassButton(Str.name(prefs.lang.value) + "  ▾") { langMenu = true }
                DropdownMenu(langMenu, { langMenu = false }) {
                    Str.langs.forEach { (code, name) ->
                        DropdownMenuItem(text = { Text(name) }, onClick = { prefs.lang.value = code; langMenu = false })
                    }
                }
            }
            Text(s("theme"), fontSize = 14.sp)
            Chips(listOf("neon" to "Neon", "ocean" to "Ocean", "aurora" to "Aurora", "mono" to "Mono"), prefs.theme.value) { prefs.theme.value = it }
            SliderRow(s("anim_speed"), prefs.animSpeed.value, 0f..2f, String.format(Locale.US, "%.1fx", prefs.animSpeed.value)) {
                prefs.animSpeed.value = it; FloatingService.refresh()
            }
            SliderRow(s("blur"), prefs.blur.value.toFloat(), 0f..60f, prefs.blur.value.toString()) { prefs.blur.value = it.toInt() }
        }

        Section(s("g_float")) {
            FloatingSwitchRow(prefs)
            SliderRow(s("float_size"), prefs.floatSize.value.toFloat(), 40f..96f, "${prefs.floatSize.value} dp") {
                prefs.floatSize.value = it.toInt(); FloatingService.refresh()
            }
            SliderRow(s("float_opacity"), prefs.floatOpacity.value, 0.3f..1f, "${(prefs.floatOpacity.value * 100).toInt()}%") {
                prefs.floatOpacity.value = it; FloatingService.refresh()
            }
            GlassButton(s("float_reset")) { prefs.floatX.value = -1; prefs.floatY.value = -1; FloatingService.refresh() }
        }

        Section(s("g_ai")) {
            val mf = File(prefs.modelPath.value)
            val hasModel = prefs.modelPath.value.isNotBlank() && mf.isFile
            Text(if (hasModel) "✅ " + mf.name + "  (" + gb(mf.length()) + ")" else "⚠️ " + s("err_nomodel"), fontSize = 13.sp)
            Text(s("local_note"), fontSize = 12.sp, color = Color.White.copy(0.65f))
            if (vm.modelBusy) {
                if (vm.modelProgress > 0f) LinearProgressIndicator(progress = { vm.modelProgress }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                GlassButton(s("cancel")) { vm.cancelModelJob() }
            } else {
                GlassButton(s("local_import"), Modifier.fillMaxWidth()) { modelPicker.launch(arrayOf("*/*")) }
                Field(s("local_url"), url, { url = it })
                Field(s("local_token"), token, { token = it; prefs.hfToken = it }, password = true)
                GlassButton(s("local_download"), Modifier.fillMaxWidth()) { vm.downloadModel(url, token) }
                GlassButton(s("local_models"), Modifier.fillMaxWidth()) {
                    safeStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://huggingface.co/litert-community")))
                }
            }
            if (vm.modelMsg.isNotEmpty()) Text(vm.modelMsg, fontSize = 13.sp)
            Text(s("local_template"), fontSize = 14.sp)
            Chips(listOf("gemma" to "Gemma", "chatml" to "Qwen / ChatML"), prefs.template.value) { prefs.template.value = it }
            SliderRow(s("local_ctx"), prefs.ctxTokens.value.toFloat(), 512f..4096f, prefs.ctxTokens.value.toString()) {
                prefs.ctxTokens.value = (it / 256).toInt() * 256
            }
            SliderRow(s("max_chars"), prefs.maxChars.value.toFloat(), 1000f..20000f, prefs.maxChars.value.toString()) {
                prefs.maxChars.value = (it / 500).toInt() * 500
            }
            Field(s("custom_instr"), prefs.instr.value, { prefs.instr.value = it }, singleLine = false)
            if (!vm.modelBusy) GlassButton(s("local_load")) { vm.loadModelNow() }
            if (hasModel && !vm.modelBusy) TextButton(onClick = { vm.deleteModel() }) { Text(s("delete")) }
        }

        Section(s("g_mem")) {
            ToggleRow(s("mem_use"), s("mem_note"), prefs.memOn.value) { prefs.memOn.value = it }
            ToggleRow(s("save_hist"), null, prefs.saveHist.value) { prefs.saveHist.value = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newFact, { newFact = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text(s("mem_add")) })
                IconButton(onClick = { vm.addMemory(newFact); newFact = "" }) { Icon(Icons.Default.Add, s("mem_add")) }
            }
            mems.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.text, Modifier.weight(1f), fontSize = 13.sp)
                    IconButton(onClick = { vm.deleteMemory(m.id) }) { Icon(Icons.Default.Delete, s("delete")) }
                }
            }
            if (mems.isNotEmpty()) TextButton(onClick = { vm.clearMemories() }) { Text(s("delete_all")) }
        }

        Section(s("g_priv")) {
            Text(s("priv_text"), fontSize = 13.sp, color = Color.White.copy(0.8f))
            GlassButton(s("del_data")) { confirmWipe = true }
        }

        Section(s("g_notif")) {
            Text(s("notif_note"), fontSize = 13.sp, color = Color.White.copy(0.8f))
            GlassButton(s("notif_open")) {
                safeStart(ctx, Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }
        }

        Section(s("about")) { GlassButton("NaAi ${BuildConfig.VERSION_NAME}", Modifier.fillMaxWidth()) { onAbout() } }
    }

    if (confirmWipe) AlertDialog(
        onDismissRequest = { confirmWipe = false }, text = { Text(s("del_data_q")) },
        confirmButton = { TextButton(onClick = { confirmWipe = false; vm.wipeEverything(); token = "" }) { Text(s("delete")) } },
        dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text(s("cancel")) } }
    )
}

// ---------------- about ----------------
@Composable
fun AboutScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Box(Modifier.padding(16.dp, 10.dp)) { GradText("NaAi", 28) }
        Section(s("about")) {
            Text(s("about_desc"), fontSize = 14.sp)
            Text("${s("version")}: ${BuildConfig.VERSION_NAME}", fontSize = 14.sp)
            Text("${s("developer")}: ${s("dev_val")}", fontSize = 14.sp)
        }
        Section(s("engine")) { Text(s("engine_val"), fontSize = 14.sp) }
        Section(s("g_priv")) { Text(s("priv_text"), fontSize = 14.sp) }
        Section(s("licenses")) { Text(s("lic_text"), fontSize = 13.sp) }
        Section("Samsung") { Text(s("not_samsung"), fontSize = 14.sp) }
    }
}
