package com.infiniteloopinc.specidex.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.infiniteloopinc.specidex.AvatarLook
import com.infiniteloopinc.specidex.DragonEgg
import com.infiniteloopinc.specidex.Sounds
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private fun svg(d: String): Path = PathParser().parsePathString(d).toPath()

// Drawn on a 100 x 124 field.
private val EGG = svg("M50 8 C74 8 90 48 90 74 C90 100 72 114 50 114 C28 114 10 100 10 74 C10 48 26 8 50 8 Z")
private val SHADE = svg("M50 8 C26 8 10 48 10 74 C10 100 28 114 50 114 C32 104 24 84 28 60 C31 36 40 16 50 8 Z")
private val SCALES = svg(
    "M22 46 Q28 54 34 46 Q40 54 46 46 Q52 54 58 46 Q64 54 70 46 Q76 54 82 46 " +
        "M14 62 Q21 71 28 62 Q35 71 42 62 Q49 71 56 62 Q63 71 70 62 Q77 71 84 62 " +
        "M10 78 Q17 87 24 78 Q31 87 38 78 Q45 87 52 78 Q59 87 66 78 Q73 87 80 78 Q85 84 90 78 " +
        "M16 94 Q23 102 30 94 Q37 102 44 94 Q51 102 58 94 Q65 102 72 94 Q79 102 86 94 M32 30 Q38 37 44 30 Q50 37 56 30 Q62 37 68 30"
)
private val CRACKS = listOf(
    "M50 8 L46 22 L55 32 L47 44", "M88 62 L76 58 L70 68 L58 62 L54 72", "M12 66 L24 72 L30 62 L41 70 L47 60 L54 72 L50 86",
).map(::svg)
private val NEST = svg("M4 112 Q20 98 50 104 Q80 98 96 112 Q80 122 50 121 Q20 122 4 112 Z")
private val GRASS = svg("M8 113 L16 101 L20 114 L30 103 L33 117 L44 107 L50 118 L58 106 L66 117 L72 103 L79 114 L86 102 L92 113 Q50 126 8 113 Z")
private val TOP_HALF = svg("M0 -10 L100 -10 L100 62 L86 56 L74 68 L62 56 L50 68 L38 56 L26 68 L14 56 L0 62 Z")
private val BOTTOM_HALF = svg("M0 130 L100 130 L100 62 L86 56 L74 68 L62 56 L50 68 L38 56 L26 68 L14 56 L0 62 Z")

private val Gold = Color(0xFFFFD166)
private val Violet = Color(0xFF8E7CC3)

private fun DrawScope.drawShell(cracks: Int) {
    clipPath(EGG) {
        drawPath(EGG, Color(0xFF6A58A3))
        drawPath(SHADE, Color(0xFF584891))
        drawPath(SCALES, Violet, style = Stroke(2.4f, cap = StrokeCap.Round))
        for ((x, y, r) in listOf(Triple(38f, 38f, 2f), Triple(64f, 40f, 2.6f), Triple(30f, 88f, 2.4f), Triple(72f, 86f, 2f), Triple(50f, 54f, 1.8f), Triple(60f, 104f, 2f))) {
            drawCircle(Gold, r, Offset(x, y))
        }
        rotate(-24f, Offset(65f, 32f)) { drawOval(Color.White, Offset(59f, 21f), Size(12f, 22f), alpha = 0.22f) }
        for (c in CRACKS.take(cracks)) {
            drawPath(c, Color(0xFFFFE9A8), alpha = 0.55f, style = Stroke(4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(c, Color(0xFF2A1F4D), style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun DragonEggImage(cracks: Int, width: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width, width * 1.24f).semantics { contentDescription = "A mysterious egg with $cracks cracks" }) {
        val k = size.width / 100f
        withTransform({ scale(k, k, Offset.Zero) }) {
            drawPath(NEST, Color(0xFF3E5A34))
            drawShell(cracks)
            drawPath(GRASS, Color(0xFF6FBF5B))
        }
    }
}

/** The egg waiting among the pals. */
@Composable
fun EggTile(cracks: Int) {
    var open by remember { mutableStateOf(false) }
    EggRow(cracks, "A mysterious egg", if (cracks == 0) "Tap to listen" else "The shell has cracked. Tap to listen") { open = true }
    if (open) RiddleDialog(cracks) { open = false }
}

/** On the card of the catch that brought the egg, or cracked it. */
@Composable
fun EggNews(news: DragonEgg.News, cracks: Int) {
    var open by remember { mutableStateOf(false) }
    when (news) {
        DragonEgg.News.EGG -> EggRow(cracks, "Someone left you an egg", "It's with your explorer's pals. Tap to listen") { open = true }
        DragonEgg.News.CRACK -> EggRow(cracks, "The egg has cracked!", if (cracks == 1) "The shell trembles" else "Something scratches from the inside") { open = true }
        DragonEgg.News.HATCHED -> {}
    }
    if (open) RiddleDialog(cracks) { open = false }
}

@Composable
private fun EggRow(cracks: Int, title: String, text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF241E3D))
            .border(1.5.dp, Violet, shape)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DragonEggImage(cracks, 48.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Gold)
            Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun RiddleDialog(cracks: Int, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF1B1730))
                .border(1.5.dp, Violet, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            DragonEggImage(cracks, 110.dp)
            Spacer(Modifier.height(14.dp))
            Text(DragonEgg.INTRO, fontSize = 14.sp, color = Color(0xFFC9BEE8), textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                "\u201C${DragonEgg.RIDDLE}\u201D", fontSize = 17.sp, lineHeight = 26.sp, color = Color(0xFFF3EEFF),
                fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss) { Text("Close", color = Gold, fontWeight = FontWeight.Bold) }
        }
    }
}

private const val BREAK = 0.52f // when the shell bursts, as a share of the whole
private const val HATCH_MS = 5600

/** The egg hatches, full screen. */
@Composable
fun HatchAnimation(onDone: () -> Unit) {
    val context = LocalContext.current
    val still = remember { animationsOff(context) }
    val time = remember { Animatable(if (still) 1f else 0f) }
    val sounds = remember { Sounds(context) }
    LaunchedEffect(Unit) {
        if (still) return@LaunchedEffect
        val breakMs = (HATCH_MS * BREAK).toInt()
        time.animateTo(BREAK - Sounds.CHARGE_MS / HATCH_MS.toFloat(), tween(breakMs - Sounds.CHARGE_MS.toInt(), easing = LinearEasing))
        sounds.play("charge")
        time.animateTo(BREAK, tween(Sounds.CHARGE_MS.toInt(), easing = LinearEasing))
        sounds.play("legendary")
        revealHaptic(context, RevealTier.LEGENDARY)
        time.animateTo(1f, tween(HATCH_MS - breakMs, easing = LinearEasing))
    }
    DisposableEffect(Unit) { onDispose { sounds.stop() } }
    val t = time.value
    val after = ((t - BREAK) / (1f - BREAK)).coerceIn(0f, 1f)
    val text = ((after - 0.45f) / 0.35f).coerceIn(0f, 1f)

    Dialog(
        onDismissRequest = { if (text == 1f) onDone() },
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF14102A)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.widthIn(max = 340.dp).fillMaxWidth().height(330.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { drawHatching(t, after) }
            }
            Text(
                "It opens its eyes, and the first thing it sees is you.", modifier = Modifier.alpha(text),
                fontSize = 20.sp, lineHeight = 28.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                color = Color(0xFFF3EEFF), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text("New pal: Tiny dragon", modifier = Modifier.alpha(text), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Gold)
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { AvatarLook.save(context, AvatarLook.load(context).copy(companion = "dragon")); onDone() },
                enabled = text == 1f, modifier = Modifier.alpha(text).fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp),
            ) { Text("Take it with you", fontSize = 16.sp, fontWeight = FontWeight.Black) }
            TextButton(onClick = onDone, enabled = text == 1f, modifier = Modifier.alpha(text)) { Text("Later", color = Color(0xFFC9BEE8)) }
        }
    }
}

private fun DrawScope.drawHatching(t: Float, after: Float) {
    val k = size.height / 190f // the egg stands in the middle of a field 190 high
    withTransform({
        translate(size.width / 2, size.height / 2)
        scale(k, k, Offset.Zero)
        translate(-50f, -66f)
    }) {
        val middle = Offset(50f, 64f)
        if (after > 0f) { // light and sparks
            drawCircle(Gold, 30f + 60f * after, middle, alpha = 0.22f * (1f - after) + 0.06f)
            for (i in 0 until 14) {
                val a = i * 2 * PI / 14 + 0.2
                val far = 30f + 62f * (1f - (1f - after) * (1f - after)) * (if (i % 2 == 0) 1f else 0.78f)
                drawCircle(if (i % 3 == 0) Violet else Gold, 2.8f * (1f - after) + 0.4f, middle + Offset((cos(a) * far).toFloat(), (sin(a) * far).toFloat()), alpha = 1f - after)
            }
        }
        drawPath(NEST, Color(0xFF3E5A34))
        if (t < BREAK) {
            val p = t / BREAK
            val cracks = (p * 3.4f).toInt().coerceAtMost(3)
            rotate((sin(t * 95f) * (1.5f + 6f * p)), Offset(50f, 112f)) { drawShell(cracks) }
        } else {
            val grow = (after / 0.28f).coerceAtMost(1f)
            val pop = if (grow < 1f) grow * (1f + 0.35f * sin(grow * PI).toFloat()) else 1f
            // the pal is drawn around (34, 200) on the explorer's field, about 68 wide
            translate(50f - 34f, 112f - 226f) { scale(0.4f + 1.05f * pop, 0.4f + 1.05f * pop, Offset(34f, 226f)) { drawTinyDragon() } }
            val fade = (1f - after * 2.2f).coerceAtLeast(0f)
            if (fade > 0f) {
                val fly = 1f - (1f - after) * (1f - after)
                translate(40f * fly, -75f * fly) { rotate(70f * fly, middle) { clipPath(TOP_HALF) { shellFading(fade) } } }
                translate(-46f * fly, 6f * fly) { rotate(-50f * fly, middle) { clipPath(BOTTOM_HALF) { shellFading(fade) } } }
            }
        }
        drawPath(GRASS, Color(0xFF6FBF5B))
    }
    if (after > 0f && after < 0.18f) drawRect(Color.White, alpha = 0.85f * (1f - after / 0.18f))
}

private fun DrawScope.shellFading(alpha: Float) {
    drawPath(EGG, Color(0xFF6A58A3), alpha = alpha)
    clipPath(EGG) { drawPath(SCALES, Violet, alpha = alpha, style = Stroke(2.4f, cap = StrokeCap.Round)) }
}
