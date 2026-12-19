package com.infiniteloopinc.specidex.ui

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infiniteloopinc.specidex.Rarity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.launch

/** How grand a reveal is: escalates with rarity; repeats and group-level answers stay quiet. */
enum class RevealTier(val chargeMs: Long, val sparks: Int) {
    QUIET(300, 0),
    COMMON(700, 0),
    UNCOMMON(800, 0),
    RARE(1000, 8),
    EPIC(1400, 14),
    LEGENDARY(1800, 18),
    SECRET(1500, 12);

    val shakes: Boolean get() = this == EPIC || this == LEGENDARY

    companion object {
        fun of(rarity: Rarity, exact: Boolean, owned: Boolean): RevealTier = when {
            rarity == Rarity.SECRET -> if (owned) QUIET else SECRET
            !exact || owned -> QUIET
            else -> when (rarity) {
                Rarity.COMMON -> COMMON
                Rarity.UNCOMMON -> UNCOMMON
                Rarity.RARE -> RARE
                Rarity.EPIC -> EPIC
                Rarity.LEGENDARY -> LEGENDARY
                Rarity.SECRET -> SECRET
            }
        }
    }
}

private val Gold = Color(0xFFFFB703)
private val ScanGreen = Color(0xFF74C69D)
private val SecretColors = listOf(Color(0xFFFF7EDB), Color(0xFF7DF9FF), Color(0xFFFFF3B0), Color(0xFFB36BFF))
const val MIN_SCAN_MS = 1800L
val SCAN_LINES = listOf("Counting legs…", "Checking wing patterns…", "Consulting the field guide…", "Comparing markings…")

/** True when the person turned animations off in Android's settings (accessibility). */
fun animationsOff(context: Context): Boolean = try {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
} catch (e: Exception) {
    false
}

/** A buzz that grows with rarity. */
fun revealHaptic(context: Context, tier: RevealTier) {
    val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
    if (vibrator == null || !vibrator.hasVibrator()) return
    val effect = when (tier) {
        RevealTier.QUIET -> VibrationEffect.createOneShot(15, 50)
        RevealTier.COMMON -> VibrationEffect.createOneShot(25, 80)
        RevealTier.UNCOMMON -> VibrationEffect.createOneShot(35, 120)
        RevealTier.RARE -> VibrationEffect.createWaveform(longArrayOf(0, 30, 60, 40), intArrayOf(0, 140, 0, 180), -1)
        RevealTier.EPIC -> VibrationEffect.createWaveform(longArrayOf(0, 40, 50, 40, 50, 80), intArrayOf(0, 160, 0, 200, 0, 230), -1)
        RevealTier.LEGENDARY -> VibrationEffect.createWaveform(
            longArrayOf(0, 60, 40, 60, 40, 220), intArrayOf(0, 180, 0, 220, 0, 255), -1)
        RevealTier.SECRET -> VibrationEffect.createWaveform(
            longArrayOf(0, 20, 30, 20, 30, 20, 30, 120), intArrayOf(0, 200, 0, 120, 0, 220, 0, 255), -1)
    }
    try {
        vibrator.vibrate(effect)
    } catch (e: Exception) {
        // Vibration is a nice-to-have.
    }
}

/** The photo being scanned: grid, sweeping light and playful status lines. */
@Composable
fun ScanStage(bitmap: Bitmap?, line: String) {
    val transition = rememberInfiniteTransition(label = "scan")
    val sweep by transition.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sweep",
    )
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(340.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
        ) {
            if (bitmap != null) {
                Image(bitmap.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            }
            Canvas(Modifier.matchParentSize()) {
                val step = 30.dp.toPx()
                var x = 0f
                while (x < size.width) { drawLine(ScanGreen.copy(alpha = 0.22f), Offset(x, 0f), Offset(x, size.height)); x += step }
                var y = 0f
                while (y < size.height) { drawLine(ScanGreen.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y)); y += step }
                val ly = sweep * size.height
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, ScanGreen.copy(alpha = 0.45f), Color.Transparent),
                        startY = ly - 28.dp.toPx(), endY = ly + 28.dp.toPx(),
                    ),
                    topLeft = Offset(0f, ly - 28.dp.toPx()), size = Size(size.width, 56.dp.toPx()),
                )
                drawRect(ScanGreen, topLeft = Offset(0f, ly - 1.5.dp.toPx()), size = Size(size.width, 3.dp.toPx()))
            }
        }
        Spacer(Modifier.height(18.dp))
        AnimatedContent(targetState = line, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }, label = "line") {
            Text(it, color = ScanGreen, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
        Text("Tap to skip", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Face-down card, glowing from grey towards the rarity colour; big ones shake, secrets glitch. */
@Composable
fun ChargeStage(tier: RevealTier, color: Color) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(tier.chargeMs.toInt(), easing = LinearEasing)) }
    val transition = rememberInfiniteTransition(label = "charge")
    val wobble by transition.animateFloat(
        -1f, 1f, infiniteRepeatable(tween(70, easing = LinearEasing), RepeatMode.Reverse), label = "wobble",
    )
    var glitch by remember { mutableIntStateOf(0) }
    if (tier == RevealTier.SECRET) {
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(80); glitch++ } }
    }
    val glow = lerp(Color(0xFF9AA5A1), if (tier == RevealTier.SECRET) SecretColors[glitch % 4] else color, progress.value)
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.fillMaxWidth().height(420.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .offset {
                    if (tier == RevealTier.SECRET) {
                        val r = Random(glitch)
                        IntOffset((r.nextInt(-8, 9) * density).roundToInt(), (r.nextInt(-4, 5) * density).roundToInt())
                    } else IntOffset.Zero
                }
                .graphicsLayer {
                    if (tier.shakes) {
                        rotationZ = wobble * 3f * progress.value
                        scaleX = 1f + 0.03f * progress.value
                        scaleY = scaleX
                    }
                }
                .drawBehind {
                    val strength = 0.35f + 0.65f * progress.value
                    for (i in 1..12) {
                        val grow = i * 3.dp.toPx()
                        drawRoundRect(
                            glow.copy(alpha = 0.07f * strength),
                            topLeft = Offset(-grow, -grow),
                            size = Size(size.width + grow * 2, size.height + grow * 2),
                            cornerRadius = CornerRadius(20.dp.toPx() + grow),
                        )
                    }
                }
                .size(240.dp, 336.dp)
                .clip(shape)
                .background(CardBg)
                .border(3.dp, glow.copy(alpha = 0.6f + 0.4f * progress.value), shape),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("🌿", fontSize = 54.sp)
            Spacer(Modifier.height(10.dp))
            Text("SPECIDEX", color = ScanGreen, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
        }
    }
}

/** Bursts, sparkles, rays and confetti around [content], which enters in the tier's own way. */
@Composable
fun RevealStage(tier: RevealTier, color: Color, content: @Composable () -> Unit) {
    val t = remember { Animatable(0f) } // effects clock, 0..1 over ~2.8 s
    val enter = remember { Animatable(0f) } // card entrance, 0..1
    var glitch by remember { mutableIntStateOf(0) }
    var glitching by remember { mutableFloatStateOf(if (tier == RevealTier.SECRET) 1f else 0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.coroutineScope {
            launch { t.animateTo(1f, tween(2800, easing = LinearEasing)) }
            if (tier == RevealTier.SECRET) {
                repeat(11) { kotlinx.coroutines.delay(80); glitch++ }
                glitching = 0f
            }
            enter.animateTo(1f, tween(if (tier == RevealTier.LEGENDARY) 1100 else if (tier == RevealTier.QUIET) 400 else 500))
        }
    }
    val transition = rememberInfiniteTransition(label = "rays")
    val spin by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "spin")
    val confettiSeeds = remember { List(22) { Random(it * 7919) } .map { r -> floatArrayOf(r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat()) } }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Canvas(Modifier.matchParentSize()) {
            val c = Offset(size.width / 2, size.height * 0.42f)
            val time = t.value * 2800f // ms
            if (tier == RevealTier.LEGENDARY) {
                drawRect(Color.Black.copy(alpha = 0.55f * (time / 500f).coerceAtMost(1f)), topLeft = Offset(0f, -2000f), size = Size(size.width, size.height + 4000f))
                val r = size.width * 1.1f
                val a = 0.5f * (time / 1200f).coerceAtMost(1f)
                rotate(spin, c) {
                    for (i in 0 until 18) drawArc(Gold.copy(alpha = a), i * 20f, 7f, true, Offset(c.x - r, c.y - r), Size(r * 2, r * 2))
                }
            }
            if (tier == RevealTier.RARE || tier == RevealTier.EPIC || tier == RevealTier.LEGENDARY) {
                val p = (time / 900f).coerceIn(0f, 1f)
                if (p < 1f) drawCircle(color.copy(alpha = 0.9f * (1 - p)), radius = 25.dp.toPx() * 10 * p, center = c)
            }
            if (tier == RevealTier.UNCOMMON || tier == RevealTier.RARE) {
                val p = ((time - 350f) / 1000f).coerceIn(0f, 1f)
                if (p in 0.001f..0.999f) {
                    val w = 250.dp.toPx() * (0.92f + 0.33f * p)
                    val h = w * 1.5f
                    drawRoundRect(color.copy(alpha = 1 - p), Offset(c.x - w / 2, c.y - h / 2), Size(w, h),
                        CornerRadius(26.dp.toPx()), style = Stroke(3.dp.toPx()))
                }
            }
            for (i in 0 until tier.sparks) {
                val delay = if (i % 2 == 1) 100f else 250f
                val p = ((time - delay) / 1000f).coerceIn(0f, 1f)
                if (p <= 0f || p >= 1f) continue
                val angle = (i.toFloat() / tier.sparks) * 2 * PI
                val dist = (130 + (i % 3) * 30).dp.toPx() * FastOutSlowInEasing.transform(p)
                val col = if (tier == RevealTier.SECRET) SecretColors[i % 4] else color
                drawCircle(col.copy(alpha = 1 - p), radius = 4.5.dp.toPx() * (1 - 0.7f * p),
                    center = Offset(c.x + (cos(angle) * dist).toFloat(), c.y + (sin(angle) * dist).toFloat()))
            }
            if (tier == RevealTier.LEGENDARY) {
                val colors = listOf(Gold, Color(0xFFFFF3B0), Color(0xFFFB8500), ScanGreen, Color(0xFFFF7EDB))
                confettiSeeds.forEachIndexed { i, s ->
                    val start = 300f + (i % 6) * 120f
                    val dur = 1600f + (i % 4) * 350f
                    val p = ((time - start) / dur).coerceIn(0f, 1f)
                    if (p <= 0f || p >= 1f) return@forEachIndexed
                    val x = s[0] * size.width
                    val y = -80f + p * (size.height + 160f)
                    rotate(p * 560f * (if (s[1] > 0.5f) 1 else -1), Offset(x, y)) {
                        drawRect(colors[i % colors.size].copy(alpha = 1 - p * 0.6f), Offset(x - 4.dp.toPx(), y - 7.dp.toPx()),
                            Size(8.dp.toPx(), 14.dp.toPx()))
                    }
                }
            }
        }
        Box(
            Modifier
                .offset {
                    if (glitching > 0f) {
                        val r = Random(glitch)
                        IntOffset((r.nextInt(-8, 9) * density).roundToInt(), (r.nextInt(-4, 5) * density).roundToInt())
                    } else IntOffset.Zero
                }
                .graphicsLayer {
                    val e = enter.value
                    cameraDistance = 14f * density
                    when (tier) {
                        RevealTier.QUIET -> { translationY = (1 - e) * 16.dp.toPx(); alpha = e }
                        RevealTier.LEGENDARY -> {
                            // rise, overshoot, settle
                            val k = keyframesAt(e)
                            translationY = k.first * 1.dp.toPx()
                            scaleX = k.second; scaleY = k.second
                            rotationY = (1 - (e / 0.6f).coerceAtMost(1f)) * 90f
                        }
                        else -> rotationY = (1 - FastOutSlowInEasing.transform(e)) * 90f
                    }
                    if (glitching > 0f) alpha = if (glitch % 3 == 0) 0.6f else 1f
                }
                .padding(top = 8.dp)
        ) {
            content()
        }
    }
}

/** Legendary rise: (translationY dp, scale) at entrance progress e. */
private fun keyframesAt(e: Float): Pair<Float, Float> = when {
    e < 0.6f -> { val p = e / 0.6f; Pair(60f + (-14f - 60f) * p, 0.8f + (1.06f - 0.8f) * p) }
    else -> { val p = (e - 0.6f) / 0.4f; Pair(-14f * (1 - p), 1.06f + (1f - 1.06f) * p) }
}
