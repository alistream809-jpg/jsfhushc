package com.naai.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.naai.app.overlay.FloatingService
import com.naai.app.ui.*

enum class Screen { Chat, History, Tools, Ios, Settings, About }

class MainActivity : ComponentActivity() {
    private val nav = mutableStateOf(Screen.Chat)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val prefs = (application as NaAiApp).prefs
        if (prefs.floatOn.value && android.provider.Settings.canDrawOverlays(this)) FloatingService.start(this)
        handle(intent)
        setContent {
            val vm: ChatVM = viewModel()
            NaAiTheme(prefs) { Root(vm, nav, prefs) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.getBooleanExtra("from_overlay", false) == true || i?.action == Intent.ACTION_ASSIST) nav.value = Screen.Chat
    }
}

@Composable
private fun Root(vm: ChatVM, nav: MutableState<Screen>, prefs: com.naai.app.data.Prefs) {
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BackHandler(enabled = nav.value != Screen.Chat) {
        nav.value = if (nav.value == Screen.About) Screen.Settings else Screen.Chat
    }
    AuroraBg(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            val speed = prefs.animSpeed.value
            val d = if (speed <= 0f) 0 else (320 / speed).toInt()
            val kind = prefs.transition.value
            AnimatedContent(
                targetState = nav.value, modifier = Modifier.weight(1f), label = "nav",
                transitionSpec = {
                    when (kind) {
                        "slide" -> (slideInHorizontally(tween(d)) { it / 6 } + fadeIn(tween(d))) togetherWith
                            (slideOutHorizontally(tween(d)) { -it / 6 } + fadeOut(tween(d)))
                        "scale" -> (scaleIn(tween(d), 0.92f) + fadeIn(tween(d))) togetherWith
                            (scaleOut(tween(d), 0.92f) + fadeOut(tween(d)))
                        else -> fadeIn(tween(d)) togetherWith fadeOut(tween(d))
                    }
                }
            ) { sc ->
                when (sc) {
                    Screen.Chat -> ChatScreen(vm)
                    Screen.History -> HistoryScreen(vm) { nav.value = Screen.Chat }
                    Screen.Tools -> ToolsScreen()
                    Screen.Ios -> IosScreen(prefs)
                    Screen.Settings -> SettingsScreen(vm) { nav.value = Screen.About }
                    Screen.About -> AboutScreen()
                }
            }
            if (!imeVisible) NavBar(nav.value) { nav.value = it }
        }
    }
}

@Composable
private fun NavBar(current: Screen, onSelect: (Screen) -> Unit) {
    val look = LocalLook.current
    val items = listOf<Triple<Screen, ImageVector, String>>(
        Triple(Screen.Chat, Icons.Default.AutoAwesome, s("chat")),
        Triple(Screen.History, Icons.Default.History, s("hist")),
        Triple(Screen.Tools, Icons.Default.PhoneAndroid, s("phone")),
        Triple(Screen.Ios, Icons.Default.Palette, s("ios_short")),
        Triple(Screen.Settings, Icons.Default.Settings, s("settings"))
    )
    Glass(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), radius = 26.dp, strong = true) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceAround) {
            items.forEach { (sc, icon, label) ->
                val on = current == sc || (sc == Screen.Settings && current == Screen.About)
                Column(
                    Modifier.clickable { onSelect(sc) }.padding(horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(icon, label, tint = if (on) look.a else Color.White.copy(0.6f))
                    Text(label, fontSize = 10.sp, maxLines = 1, color = if (on) look.a else Color.White.copy(0.6f))
                }
            }
        }
    }
}
