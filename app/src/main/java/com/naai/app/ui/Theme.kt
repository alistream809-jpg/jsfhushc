package com.naai.app.ui

import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import com.naai.app.data.Prefs

val LocalLang = compositionLocalOf { "en" }

class Look(
    val a: Color, val b: Color, val radius: Dp, val blur: Int,
    val speed: Float, val glass: Boolean, val panels: Boolean
)

val LocalLook = compositionLocalOf { Look(Color(0xFF39FF9C), Color(0xFF3AA0FF), 18.dp, 24, 1f, true, true) }
val Bg = Color(0xFF04060A)

@Composable
fun s(key: String): String = Str.t(LocalLang.current, key)

fun palette(theme: String, ios: Boolean): Pair<Color, Color> {
    if (ios) return Color(0xFF30D158) to Color(0xFF0A84FF)
    return when (theme) {
        "ocean" -> Color(0xFF22D3EE) to Color(0xFF3B82F6)
        "aurora" -> Color(0xFFA78BFA) to Color(0xFF38BDF8)
        "mono" -> Color(0xFFF1F5F9) to Color(0xFF94A3B8)
        else -> Color(0xFF39FF9C) to Color(0xFF3AA0FF)
    }
}

@Composable
fun NaAiTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val (a, b) = palette(prefs.theme.value, prefs.ios.value)
    val look = Look(
        a, b, if (prefs.ios.value) 26.dp else 18.dp, prefs.blur.value,
        prefs.animSpeed.value, prefs.glass.value, prefs.panels.value
    )
    val lang = prefs.lang.value
    val dir = if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLang provides lang, LocalLook provides look, LocalLayoutDirection provides dir) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = a, secondary = b, onPrimary = Color.Black, background = Bg,
                surface = Color(0xFF0B0F14), onSurface = Color(0xFFE8EEF5), onBackground = Color(0xFFE8EEF5)
            ),
            content = content
        )
    }
}

@Composable
fun AuroraBg(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val look = LocalLook.current
    val t: Float = if (look.speed > 0f) {
        val tr = rememberInfiniteTransition(label = "bg")
        tr.animateFloat(
            0f, 1f,
            infiniteRepeatable(tween((26000 / look.speed).toInt(), easing = LinearEasing), RepeatMode.Reverse),
            label = "bgp"
        ).value
    } else 0.5f
    Box(modifier.background(Bg)) {
        val blurMod = if (Build.VERSION.SDK_INT >= 31 && look.blur > 0) Modifier.blur(look.blur.dp) else Modifier
        Box(
            Modifier.fillMaxSize().then(blurMod).drawBehind {
                val r = size.minDimension * 0.75f
                drawCircle(
                    Brush.radialGradient(listOf(look.a.copy(0.28f), Color.Transparent), Offset(size.width * (0.1f + 0.5f * t), size.height * 0.12f), r),
                    r, Offset(size.width * (0.1f + 0.5f * t), size.height * 0.12f)
                )
                drawCircle(
                    Brush.radialGradient(listOf(look.b.copy(0.26f), Color.Transparent), Offset(size.width * (0.9f - 0.5f * t), size.height * 0.85f), r),
                    r, Offset(size.width * (0.9f - 0.5f * t), size.height * 0.85f)
                )
            }
        )
        content()
    }
}

@Composable
fun Glass(
    modifier: Modifier = Modifier, radius: Dp = LocalLook.current.radius,
    strong: Boolean = false, content: @Composable BoxScope.() -> Unit
) {
    val look = LocalLook.current
    val shape = RoundedCornerShape(radius)
    val fill = Color.White.copy(alpha = (if (look.glass) 0.09f else 0.05f) + if (strong) 0.04f else 0f)
    val edge = if (look.panels) look.a.copy(alpha = 0.45f) else Color.White.copy(alpha = if (look.glass) 0.35f else 0.18f)
    Box(
        modifier.clip(shape).background(fill)
            .border(1.dp, Brush.linearGradient(listOf(edge, Color.White.copy(0.04f))), shape),
        content = content
    )
}

@Composable
fun GradText(text: String, size: Int = 22, weight: FontWeight = FontWeight.Bold) {
    val look = LocalLook.current
    Text(text, style = TextStyle(brush = Brush.linearGradient(listOf(look.a, look.b)), fontSize = size.sp, fontWeight = weight, letterSpacing = 1.sp))
}

@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Glass(modifier.clickable(onClick = onClick), radius = 14.dp) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), fontSize = 14.sp, color = Color(0xFFE8EEF5))
    }
}

@Composable
fun TypingDots() {
    val look = LocalLook.current
    val tr = rememberInfiniteTransition(label = "dots")
    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { i ->
            val y by tr.animateFloat(
                0.3f, 1f,
                infiniteRepeatable(tween(600, delayMillis = i * 160), RepeatMode.Reverse), label = "d$i"
            )
            Box(
                Modifier.size(9.dp).graphicsLayer { alpha = y; scaleX = y; scaleY = y }
                    .background(Brush.linearGradient(listOf(look.a, look.b)), CircleShape)
            )
        }
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Glass(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GradText(title, 16)
            content()
        }
    }
}

@Composable
fun ToggleRow(label: String, desc: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (desc != null) Text(desc, fontSize = 12.sp, color = Color.White.copy(0.6f))
        }
        Switch(checked, onChange)
    }
}

@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 14.sp)
            Text(shown, fontSize = 14.sp, color = Color.White.copy(0.6f))
        }
        Slider(value, onChange, valueRange = range)
    }
}

@Composable
fun Chips(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    val look = LocalLook.current
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            val on = id == selected
            Box(
                Modifier.clip(RoundedCornerShape(50)).clickable { onSelect(id) }
                    .background(if (on) look.a.copy(0.18f) else Color.White.copy(0.06f))
                    .border(1.dp, if (on) look.a else Color.White.copy(0.12f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) { Text(label, fontSize = 13.sp, color = if (on) look.a else Color.White.copy(0.85f)) }
        }
    }
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, password: Boolean = false, singleLine: Boolean = true) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine,
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None
    )
}
