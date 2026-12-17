package com.example.galeria

import android.content.SharedPreferences
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Preferências do app, salvas no aparelho. */
class AppSettings(private val prefs: SharedPreferences) {
    var neon by mutableStateOf(prefs.getBoolean("neon", true)); private set
    var color1 by mutableIntStateOf(prefs.getInt("c1", DEFAULT_C1)); private set
    var color2 by mutableIntStateOf(prefs.getInt("c2", DEFAULT_C2)); private set
    var shuffle by mutableStateOf(prefs.getBoolean("shuffle", true)); private set
    var animate by mutableStateOf(prefs.getBoolean("animate", true)); private set

    fun updateNeon(v: Boolean) { neon = v; save() }
    fun updateShuffle(v: Boolean) { shuffle = v; save() }
    fun updateAnimate(v: Boolean) { animate = v; save() }
    fun updateColors(a: Int, b: Int, persist: Boolean = true) {
        color1 = a; color2 = b
        if (persist) save()
    }

    fun save() {
        prefs.edit()
            .putBoolean("neon", neon)
            .putInt("c1", color1)
            .putInt("c2", color2)
            .putBoolean("shuffle", shuffle)
            .putBoolean("animate", animate)
            .apply()
    }

    companion object {
        val DEFAULT_C1 = 0xFFFF2BD6.toInt()   // rosa neon
        val DEFAULT_C2 = 0xFF00E5FF.toInt()   // ciano neon
    }
}

/** Fundo escuro com brilhos de neon se movendo devagar. Desligado = cinza escuro liso. */
@Composable
fun AppBackground(s: AppSettings, modifier: Modifier = Modifier) {
    if (!s.neon) {
        Box(modifier.background(Color(0xFF111111)))
        return
    }
    // Sem animação o fundo fica parado (não redesenha a cada frame, economiza bateria).
    val anim: State<Float>? = if (s.animate) {
        rememberInfiniteTransition(label = "neon").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
            label = "t",
        )
    } else null
    val c1 = Color(s.color1)
    val c2 = Color(s.color2)
    Box(
        modifier
            .background(Color(0xFF07070F))
            .drawBehind {
                val a = (anim?.value ?: 0.12f) * 2f * PI.toFloat()
                val r = size.maxDimension * 0.7f
                val p1 = Offset(size.width * (0.5f + 0.4f * cos(a)), size.height * (0.30f + 0.25f * sin(a)))
                val p2 = Offset(size.width * (0.5f - 0.4f * cos(a)), size.height * (0.75f - 0.25f * sin(a)))
                drawRect(Brush.radialGradient(listOf(c1.copy(alpha = 0.55f), Color.Transparent), center = p1, radius = r))
                drawRect(Brush.radialGradient(listOf(c2.copy(alpha = 0.50f), Color.Transparent), center = p2, radius = r))
            }
    )
}

private data class Preset(val name: String, val c1: Long, val c2: Long)

private val presets = listOf(
    Preset("Neon Nights", 0xFFFF2BD6, 0xFF00E5FF),
    Preset("Synthwave", 0xFFB14CFF, 0xFFFF6A00),
    Preset("Matrix", 0xFF00FF6A, 0xFF00B3FF),
    Preset("Fogo", 0xFFFF3B30, 0xFFFFB300),
    Preset("Oceano", 0xFF2979FF, 0xFF00E5FF),
)

@Composable
fun SettingsDialog(s: AppSettings, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
        title = { Text("Ajustes") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SwitchRow("Fundo neon animado", s.neon) { s.updateNeon(it) }

                if (s.neon) {
                    SwitchRow("Animar o fundo (gasta mais bateria)", s.animate) { s.updateAnimate(it) }
                    Spacer(Modifier.height(8.dp))
                    Text("Temas prontos", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        presets.forEach { p ->
                            val selected = s.color1 == p.c1.toInt() && s.color2 == p.c2.toInt()
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(Brush.horizontalGradient(listOf(Color(p.c1), Color(p.c2))))
                                        .border(
                                            if (selected) 3.dp else 1.dp,
                                            if (selected) Color.White else Color.Gray,
                                            CircleShape,
                                        )
                                        .clickable { s.updateColors(p.c1.toInt(), p.c2.toInt()) }
                                )
                                Text(p.name, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Escolher cores", style = MaterialTheme.typography.labelLarge)
                    HueSlider("Cor 1", s.color1,
                        onColor = { s.updateColors(it, s.color2, persist = false) },
                        onDone = { s.save() })
                    HueSlider("Cor 2", s.color2,
                        onColor = { s.updateColors(s.color1, it, persist = false) },
                        onDone = { s.save() })
                    TextButton(onClick = { s.updateColors(AppSettings.DEFAULT_C1, AppSettings.DEFAULT_C2) }) {
                        Text("Restaurar cores padrão")
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                SwitchRow("Ordem aleatória ao abrir o app", s.shuffle) { s.updateShuffle(it) }
            }
        },
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun HueSlider(label: String, color: Int, onColor: (Int) -> Unit, onDone: () -> Unit) {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color, hsv)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(Color(color)))
        Spacer(Modifier.width(8.dp))
        Text(label, modifier = Modifier.width(52.dp))
        Slider(
            value = hsv[0],
            onValueChange = { h ->
                onColor(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, 1f)))
            },
            onValueChangeFinished = onDone,
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(
                thumbColor = Color(color),
                activeTrackColor = Color(color),
            ),
            modifier = Modifier.weight(1f),
        )
    }
}
