package com.infiniteloopinc.specidex.ui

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infiniteloopinc.specidex.AvatarItem
import com.infiniteloopinc.specidex.AvatarItems
import com.infiniteloopinc.specidex.AvatarLook
import com.infiniteloopinc.specidex.AvatarSlot
import com.infiniteloopinc.specidex.CatchStats

// ------------------------------------------------------------------ drawing

private val pathCache = HashMap<String, Path>()
private fun svg(d: String): Path = pathCache.getOrPut(d) { PathParser().parsePathString(d).toPath() }
private fun hex(s: String) = Color(android.graphics.Color.parseColor(s))

private fun DrawScope.circ(cx: Float, cy: Float, r: Float, c: Color, a: Float = 1f) = drawCircle(c, r, Offset(cx, cy), alpha = a)
private fun DrawScope.oval(cx: Float, cy: Float, rx: Float, ry: Float, c: Color, a: Float = 1f) =
    drawOval(c, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2), alpha = a)
private fun DrawScope.box(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) =
    drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(r, r))
private fun DrawScope.fill(d: String, c: Color, a: Float = 1f) = drawPath(svg(d), c, alpha = a)
private fun DrawScope.stroke(d: String, c: Color, w: Float, a: Float = 1f) =
    drawPath(svg(d), c, alpha = a, style = Stroke(w, cap = StrokeCap.Round))
private fun DrawScope.seg(x1: Float, y1: Float, x2: Float, y2: Float, c: Color, w: Float) =
    drawLine(c, Offset(x1, y1), Offset(x2, y2), w, StrokeCap.Round)

private val OUTFITS = mapOf(
    "vest" to (Color(0xFF7A8B4F) to Color(0xFF5D6B3A)),
    "hoodie" to (Color(0xFF2A9D8F) to Color(0xFF1F776C)),
    "raincoat" to (Color(0xFFF2C230) to Color(0xFFC99A14)),
    "tshirt" to (Color(0xFFE07A5F) to Color(0xFFB85C44)),
    "flannel" to (Color(0xFFB23A48) to Color(0xFF7E2433)),
    "sweater" to (Color(0xFFE9C46A) to Color(0xFFC9A240)),
    "camo" to (Color(0xFF87905A) to Color(0xFF4C5A33)),
    "explorer" to (Color(0xFFC2A878) to Color(0xFF9C8558)),
    "labcoat" to (Color(0xFFF1F1EC) to Color(0xFFC9CCC6)),
)

private const val WAVY_LONG = "M42 80 Q40 28 100 28 Q160 28 158 80 Q166 104 158 126 Q166 146 156 162 L44 162 Q34 146 42 126 Q34 104 42 80 Z"
private const val WAVY_SHORT = "M42 80 Q40 28 100 28 Q160 28 158 80 Q166 100 158 116 Q164 128 156 136 L44 136 Q36 128 42 116 Q34 100 42 80 Z"
private const val PARTED = "M48 84 Q44 30 100 30 Q156 30 152 84 Q148 62 122 60 Q106 58 100 46 Q94 58 78 60 Q52 62 48 84 Z"
private const val MOUSTACHE = "M82 108 Q92 100 100 105 Q108 100 118 108 Q108 113 100 109 Q92 113 82 108 Z"
private const val JAW = "M56 100 Q60 142 100 142 Q140 142 144 100 Q138 122 120 126 Q100 120 80 126 Q62 122 56 100 Z"

/** Draws the explorer in a 200 × 240 space (200 × 186 when only the chest up is shown). */
/** The Tiny dragon pal, sitting around (34, 200): also used when it hatches. */
internal fun DrawScope.drawTinyDragon() {
    val dark = Color(0xFF1D2A2E)
    val wing = Color(0xFF8E7CC3)
    fill("M26 204 Q16 184 2 178 Q6 187 0 194 Q8 194 9 202 Q15 200 18 208 Z", wing)
    fill("M42 204 Q52 184 66 178 Q62 187 68 194 Q60 194 59 202 Q53 200 50 208 Z", wing)
    stroke("M26 204 Q16 186 2 178 M42 204 Q52 186 66 178", Color(0xFF6A58A3), 2.5f)
    stroke("M46 216 Q64 226 70 212", Color(0xFF52B788), 6f)
    fill("M65 213 L71 202 L76 214 Z", Color(0xFFFFD166))
    oval(34f, 209f, 16f, 16f, Color(0xFF52B788)); oval(34f, 213f, 10f, 10f, Color(0xFFB7E4C7))
    oval(25f, 224f, 6f, 3.5f, Color(0xFF3E9B70)); oval(43f, 224f, 6f, 3.5f, Color(0xFF3E9B70))
    fill("M22 176 L18 162 L30 171 Z M46 176 L50 162 L38 171 Z", Color(0xFFFFD166))
    circ(34f, 183f, 15f, Color(0xFF52B788))
    oval(34f, 189f, 9f, 6f, Color(0xFFB7E4C7))
    circ(28f, 181f, 3f, dark); circ(40f, 181f, 3f, dark)
    circ(29f, 180f, 1f, Color.White); circ(41f, 180f, 1f, Color.White)
    stroke("M30 190 Q34 193 38 190", dark, 1.8f)
}

private fun DrawScope.drawExplorer(look: AvatarLook, bust: Boolean) {
    val skin = hex(look.skin)
    val hair = hex(look.hairColor)
    val (oc, od) = OUTFITS[look.outfit] ?: OUTFITS.getValue("vest")
    val dark = Color(0xFF1D2A2E)
    val male = look.male
    val tx = if (male) 64f else 68f          // torso: a little broader for the male body
    val tw = if (male) 72f else 64f

    if (!bust) oval(100f, 229f, 60f, 8f, Color.Black, 0.22f)
    if (look.gear == "backpack") {
        box(56f, 128f, 88f, 76f, 18f, Color(0xFF8A5A3C)); box(62f, 186f, 76f, 14f, 6f, Color(0xFF6F4630))
    }
    // hair that hangs behind the head (a turban or hijab covers it all)
    val hairShown = look.hat != "hijab" && look.hat != "turban"
    if (hairShown) when (look.hair) {
        "long" -> fill("M44 84 Q42 34 100 32 Q158 34 156 84 L160 156 Q130 164 100 160 Q70 164 40 156 Z", hair)
        "longpart" -> fill("M44 84 Q42 30 100 30 Q158 30 156 84 L158 162 L42 162 Z", hair)
        "longbangs" -> fill(WAVY_LONG, hair)
        "longside" -> fill(WAVY_LONG, hair)
        "wavy" -> fill(WAVY_SHORT, hair)
        "wavybangs" -> fill(WAVY_SHORT, hair)
        "bob" -> fill("M44 84 Q44 32 100 30 Q156 32 156 84 L156 124 Q156 130 148 130 L52 130 Q44 130 44 124 Z", hair)
        "bangs" -> fill("M44 84 Q44 32 100 30 Q156 32 156 84 L156 124 Q156 130 148 130 L52 130 Q44 130 44 124 Z", hair)
        "bobpart" -> fill("M44 84 Q44 30 100 30 Q156 30 156 84 L156 116 Q156 122 150 122 L50 122 Q44 122 44 116 Z", hair)
        "curlybig" -> {
            circ(100f, 70f, 56f, hair)
            circ(50f, 104f, 18f, hair); circ(150f, 104f, 18f, hair); circ(56f, 128f, 14f, hair); circ(144f, 128f, 14f, hair)
        }
        "afro" -> circ(100f, 66f, 64f, hair)
        "ponytail" -> fill("M134 54 Q176 66 170 112 Q168 136 150 150 Q158 118 144 90 Z", hair)
        "braids" -> for (sx in listOf(-1f, 1f)) {
            for (i in 0..5) oval(100f + sx * 52f, 98f + i * 11f, 8f, 7f, hair)
            circ(100f + sx * 52f, 164f, 4f, Color(0xFFE76F51))
        }
    }
    if (look.outfit == "hoodie") oval(100f, 134f, 44f, 16f, od)
    if (look.outfit == "raincoat") { oval(100f, 132f, 48f, 18f, od); oval(100f, 129f, 41f, 13f, Color(0xFF9E780C)) }

    // legs, boots
    box(82f, 196f, 16f, 22f, 6f, Color(0xFF3D4F58)); box(102f, 196f, 16f, 22f, 6f, Color(0xFF3D4F58))
    box(76f, 212f, 24f, 13f, 6f, Color(0xFF5B3A29)); box(100f, 212f, 24f, 13f, 6f, Color(0xFF5B3A29))
    if (look.outfit == "raincoat") {
        box(77f, 200f, 21f, 25f, 6f, od); box(102f, 200f, 21f, 25f, 6f, od)
        box(75f, 219f, 24f, 6f, 3f, Color(0xFF8A680A)); box(101f, 219f, 24f, 6f, 3f, Color(0xFF8A680A))
    }
    // arms: bare with short sleeves for the T-shirt
    val tee = look.outfit == "tshirt"
    rotate(14f, Offset(61f, 140f)) { box(52f, 138f, 18f, 50f, 9f, if (tee) skin else oc); if (tee) box(51f, 136f, 20f, 20f, 9f, oc) }
    rotate(-14f, Offset(139f, 140f)) { box(130f, 138f, 18f, 50f, 9f, if (tee) skin else oc); if (tee) box(129f, 136f, 20f, 20f, 9f, oc) }
    if (look.outfit == "camo") {
        val brown = Color(0xFF5E4F36)
        rotate(14f, Offset(61f, 140f)) {
            fill("M53 150 Q60 144 66 150 Q70 158 63 160 Q58 156 53 158 Z", od); fill("M58 168 Q66 164 69 171 Q66 178 59 175 Z", brown)
            box(52f, 178f, 18f, 5f, 2f, od)
        }
        rotate(-14f, Offset(139f, 140f)) {
            fill("M134 146 Q143 143 146 151 Q141 157 135 154 Z", brown); fill("M131 164 Q138 160 146 167 Q144 175 137 172 Q133 174 131 170 Z", od)
            box(130f, 178f, 18f, 5f, 2f, od)
        }
    }
    circ(50f, 186f, 9f, skin); circ(150f, 186f, 9f, skin)
    if (look.outfit == "raincoat") fill("M67 172 L62 201 Q62 205 66 205 L134 205 Q138 205 138 201 L133 172 Z", oc)
    box(tx, 128f, tw, 76f, 26f, oc)
    box(91f, 124f, 18f, 14f, 6f, skin)

    when (look.outfit) {
        "vest" -> {
            fill("M88 130 L100 150 L112 130 Z", Color(0xFFE8E2CF))
            box(72f, 158f, 20f, 16f, 4f, od); box(108f, 158f, 20f, 16f, 4f, od)
            seg(100f, 150f, 100f, 200f, od, 3f)
        }
        "hoodie" -> {
            box(80f, 170f, 40f, 20f, 8f, od)
            seg(93f, 136f, 91f, 156f, Color(0xFFF1EDE4), 3f); seg(107f, 136f, 109f, 156f, Color(0xFFF1EDE4), 3f)
        }
        "raincoat" -> {
            fill("M82 128 L100 144 L118 128 L121 137 L100 156 L79 137 Z", od)
            seg(100f, 154f, 100f, 204f, od, 2.5f)
            box(70f, 176f, 21f, 18f, 4f, od); box(109f, 176f, 21f, 18f, 4f, od)
            box(69f, 174f, 23f, 7f, 3f, Color(0xFFFFDC6B)); box(108f, 174f, 23f, 7f, 3f, Color(0xFFFFDC6B))
            val snap = Color(0xFFFFF4CC)
            circ(100f, 161f, 2.8f, snap); circ(100f, 177f, 2.8f, snap); circ(100f, 193f, 2.8f, snap)
        }
        "tshirt" -> stroke("M88 130 Q100 140 112 130", od, 3f)
        "flannel" -> {
            for (x in listOf(78f, 90f, 110f, 122f)) seg(x, 134f, x, 200f, od.copy(alpha = 0.45f), 3f)
            for (y in listOf(150f, 170f, 190f)) seg(tx + 8f, y, tx + tw - 8f, y, od.copy(alpha = 0.45f), 3f)
            fill("M86 128 L100 142 L92 148 Z M114 128 L100 142 L108 148 Z", od)
            circ(100f, 160f, 2.5f, Color(0xFFF1EDE4)); circ(100f, 176f, 2.5f, Color(0xFFF1EDE4)); circ(100f, 192f, 2.5f, Color(0xFFF1EDE4))
        }
        "sweater" -> {
            oval(100f, 131f, 14f, 5f, od)
            drawRect(od.copy(alpha = 0.75f), Offset(tx + 2f, 152f), Size(tw - 4f, 8f))
            box(tx + 4f, 190f, tw - 8f, 11f, 5f, od)
        }
        "camo" -> {
            val brown = Color(0xFF5E4F36)
            val pale = Color(0xFFB9B98A)
            fill("M71 146 Q78 138 86 144 Q94 146 90 153 Q84 152 81 158 Q73 158 71 146 Z", od)
            fill("M108 158 Q116 152 122 158 Q130 158 128 167 Q120 166 116 172 Q106 170 108 158 Z", od)
            fill("M74 184 Q82 178 90 184 Q96 188 91 195 Q80 199 74 184 Z", od)
            fill("M110 140 Q119 134 126 142 Q128 149 119 150 Q112 150 110 140 Z", brown)
            fill("M72 164 Q80 161 87 166 Q95 166 94 173 Q84 177 78 173 Q72 174 72 164 Z", brown)
            fill("M106 182 Q115 177 124 182 Q124 192 114 194 Q105 192 106 182 Z", brown)
            fill("M88 157 Q94 154 97 159 Q95 165 89 163 Z M103 172 Q109 172 109 177 Q105 181 102 178 Z M121 172 Q127 171 128 177 Q123 180 120 177 Z M92 178 Q97 176 98 181 Q95 185 91 182 Z", pale)
            seg(100f, 146f, 100f, 202f, Color(0xFF39422A), 2.5f)
            box(73f, 154f, 20f, 7f, 2.5f, Color(0xFF39422A)); box(107f, 154f, 20f, 7f, 2.5f, Color(0xFF39422A))
            circ(83f, 157.5f, 1.5f, pale); circ(117f, 157.5f, 1.5f, pale)
            fill("M84 128 L100 142 L116 128 L120 137 L104 150 L100 145 L96 150 L80 137 Z", Color(0xFF39422A))
        }
        "explorer" -> {
            fill("M84 128 L100 142 L116 128 L118 136 L100 150 L82 136 Z", od)
            box(72f, 146f, 20f, 16f, 3f, od); box(108f, 146f, 20f, 16f, 3f, od)
            box(72f, 170f, 20f, 14f, 3f, od); box(108f, 170f, 20f, 14f, 3f, od)
            // the belt follows the rounded sides of the jacket
            if (male) fill("M66 188 L134 188 L130.5 194 L69.5 194 Z", Color(0xFF5B4630))
            if (!male) fill("M70 188 L130 188 L126.5 194 L73.5 194 Z", Color(0xFF5B4630))
            drawRect(Color(0xFFC9A240), Offset(96f, 187f), Size(8f, 8f))
        }
        "labcoat" -> {
            drawRect(Color(0xFF8FB8DE), Offset(91f, 128f), Size(18f, 74f))
            fill("M90 128 L100 152 L84 164 Z M110 128 L100 152 L116 164 Z", Color(0xFFDCDDD7))
            drawRoundRect(od, Offset(110f, 170f), Size(16f, 13f), CornerRadius(2f, 2f), style = Stroke(2f))
            seg(114f, 165f, 114f, 174f, Color(0xFF3A6EA5), 2.5f)
        }
    }
    when (look.gear) {
        "backpack" -> { seg(78f, 130f, 74f, 196f, Color(0xFF6F4630), 7f); seg(122f, 130f, 126f, 196f, Color(0xFF6F4630), 7f) }
        "satchel" -> {
            stroke("M76 134 Q104 152 134 170", Color(0xFF6B4226), 5f)
            // a feather and a leaf sticking out
            fill("M120 168 Q112 152 118 142 Q127 150 126 168 Z", Color(0xFF4CB8E8)); seg(119f, 146f, 123f, 168f, Color(0xFFEAF7FD), 1.5f)
            fill("M138 168 Q134 156 146 148 Q151 160 144 168 Z", Color(0xFF6FBF5B)); seg(145f, 152f, 140f, 168f, Color(0xFF3F8A3A), 1.5f)
            box(112f, 162f, 42f, 32f, 7f, Color(0xFF9C6237))
            fill("M112 169 Q112 162 119 162 L147 162 Q154 162 154 169 L154 176 Q133 187 112 176 Z", Color(0xFFB97A48))
            stroke("M113 176 Q133 187 153 176", Color(0xFF6B4226), 2f)
            box(129f, 175f, 8f, 11f, 2.5f, Color(0xFFFFD166))
        }
        "binoculars" -> {
            stroke("M88 130 Q86 150 90 160 M112 130 Q114 150 110 160", Color(0xFF2B2B2B), 2.5f)
            box(80f, 156f, 18f, 24f, 7f, Color(0xFF2F3B40)); box(102f, 156f, 18f, 24f, 7f, Color(0xFF2F3B40))
            box(94f, 162f, 12f, 8f, 3f, Color(0xFF1E272B))
            circ(89f, 176f, 5f, Color(0xFF8FD3FF)); circ(111f, 176f, 5f, Color(0xFF8FD3FF))
            circ(87f, 174f, 1.8f, Color.White); circ(109f, 174f, 1.8f, Color.White)
        }
    }

    if (look.hat == "hijab") fill("M44 96 Q40 150 66 160 L134 160 Q160 150 156 96 Z", Color(0xFF6D597A))

    // head and face
    circ(51f, 90f, 10f, skin); circ(149f, 90f, 10f, skin); circ(100f, 86f, 50f, skin)
    oval(72f, 106f, 8f, 5f, Color(0xFFFF7A7A), if (male) 0.3f else 0.42f); oval(128f, 106f, 8f, 5f, Color(0xFFFF7A7A), if (male) 0.3f else 0.42f)
    val face = look.face
    val lip = Color(0xFF7A2E2E)
    // every expression shares the same white eyes; the pupils and lids change
    val scared = face == "scared"
    val ey = if (scared) 10.5f else 9f
    val px = if (face == "side") 4f else 0f
    val py = if (face == "bored") 97f else 94f
    var pr = 5.6f
    if (scared) pr = 3.4f
    if (face == "side") pr = 4.8f
    if (face == "bored") pr = 4.4f
    oval(82f, 93f, 8f, ey, Color.White); oval(118f, 93f, 8f, ey, Color.White)
    circ(82f + px, py, pr, dark); circ(118f + px, py, pr, dark)
    circ(83.5f + px, py - 2f, 1.5f, Color.White); circ(119.5f + px, py - 2f, 1.5f, Color.White)
    if (face == "bored") {
        fill("M73 94 L73 82 L91 82 L91 94 Z M109 94 L109 82 L127 82 L127 94 Z", skin)
        stroke("M74 94 L90 94 M110 94 L126 94", dark, 2.6f)
    }
    if (!male && face != "bored") stroke("M75 88 L71 85 M77 85.5 L74 81.5 M125 88 L129 85 M123 85.5 L126 81.5", dark, 2f)
    val brow = if (male) 4.6f else 3.4f
    var browL = "M74 78 Q82 73 90 77"
    var browR = "M110 77 Q118 73 126 78"
    if (face == "neutral" || face == "side") { browL = "M74 77 Q82 75 90 77"; browR = "M110 77 Q118 75 126 77" }
    if (face == "bored") { browL = "M74 77 L90 77"; browR = "M110 77 L126 77" }
    if (face == "curious") { browL = "M74 79 Q82 77 90 79"; browR = "M110 73 Q118 65 126 72" }
    if (face == "scared") { browL = "M74 75 Q82 70 90 67"; browR = "M110 67 Q118 70 126 75" }
    stroke(browL, hair, brow); stroke(browR, hair, brow)
    if (male) when (look.beard) {
        "stubble" -> { fill(JAW, hair, 0.28f); fill(MOUSTACHE, hair, 0.28f) }
        "moustache" -> fill(MOUSTACHE, hair)
        "goatee" -> { fill("M88 122 Q100 146 112 122 Q100 129 88 122 Z", hair); fill(MOUSTACHE, hair) }
        "short" -> { fill(JAW, hair); fill(MOUSTACHE, hair) }
        "full" -> {
            fill("M52 90 Q54 150 100 150 Q146 150 148 90 Q142 116 124 118 Q112 124 100 124 Q88 124 76 118 Q58 116 52 90 Z", hair)
            fill(MOUSTACHE, hair)
        }
    }
    when (face) {
        "smile" -> stroke("M88 110 Q100 121 112 110", lip, 4f)
        "neutral" -> stroke("M91 114 L109 114", lip, 4f)
        "bored" -> stroke("M91 115 Q100 113 109 115", lip, 4f)
        "curious" -> stroke("M90 115 Q101 117 110 110", lip, 4f)
        "scared" -> { oval(100f, 117f, 7f, 8.5f, lip); oval(100f, 121f, 4.5f, 3.5f, Color(0xFFE07A7A)) }
        "side" -> stroke("M92 115 Q99 116 107 112", lip, 4f)
    }

    if (hairShown) when (look.hair) {
        "short" -> {
            fill("M50 86 Q44 34 100 30 Q156 34 150 86 Q148 68 136 60 Q126 70 112 62 Q102 70 90 61 Q76 70 64 62 Q54 70 50 86 Z", hair)
            fill("M90 33 Q92 20 106 22 Q98 26 100 33 Z", hair)
        }
        "sidepart" -> fill("M50 88 Q46 34 100 32 Q152 34 150 88 Q148 60 128 50 Q98 66 64 56 Q52 66 50 88 Z", hair)
        "spiky" -> fill("M50 86 Q46 62 54 50 L48 38 L66 40 L68 24 L84 34 L98 18 L110 32 L126 22 L130 38 L150 36 L146 50 Q154 62 150 86 Q144 64 128 58 L118 66 L108 58 L96 66 L86 58 L74 66 Q60 66 50 86 Z", hair)
        "curly" -> {
            fill("M50 84 Q48 40 100 36 Q152 40 150 84 Q140 62 100 60 Q60 62 50 84 Z", hair)
            circ(58f, 80f, 11f, hair); circ(60f, 60f, 14f, hair); circ(76f, 44f, 16f, hair); circ(100f, 38f, 17f, hair)
            circ(124f, 44f, 16f, hair); circ(140f, 60f, 14f, hair); circ(142f, 80f, 11f, hair)
            circ(80f, 60f, 9f, hair); circ(100f, 58f, 9f, hair); circ(120f, 60f, 9f, hair)
        }
        "curlybig" -> {
            fill("M44 112 Q36 34 100 28 Q164 34 156 112 Q152 82 142 66 Q120 76 108 58 Q94 74 72 64 Q56 78 56 112 Z", hair)
            circ(66f, 46f, 16f, hair); circ(100f, 34f, 18f, hair); circ(134f, 46f, 16f, hair)
        }
        "afro" -> fill("M50 84 Q50 34 100 32 Q150 34 150 84 Q144 58 100 56 Q56 58 50 84 Z", hair)
        "bob" -> fill("M48 82 Q44 32 100 30 Q156 32 152 82 Q150 64 136 60 Q110 72 80 58 Q58 62 48 82 Z", hair)
        "bobpart" -> fill(PARTED, hair)
        "longpart" -> fill(PARTED, hair)
        "bangs" -> fill("M44 128 L44 84 Q44 30 100 30 Q156 30 156 84 L156 128 L143 128 L143 68 L57 68 L57 128 Z", hair)
        "wavy" -> fill("M40 122 Q34 102 42 84 Q40 30 100 30 Q160 30 158 84 Q166 102 160 122 Q150 112 146 96 Q146 64 118 58 Q104 54 100 44 Q96 54 82 58 Q54 64 54 96 Q50 112 40 122 Z", hair)
        "wavybangs" -> fill("M48 84 Q42 30 100 28 Q158 30 152 84 Q148 70 140 64 Q132 70 124 62 Q112 74 100 60 Q88 74 76 62 Q66 70 60 64 Q52 70 48 84 Z", hair)
        "long" -> fill("M50 92 Q46 34 100 32 Q154 34 150 92 Q144 60 118 56 Q96 70 70 58 Q56 66 50 92 Z", hair)
        "longbangs" -> fill("M42 140 L42 84 Q42 28 100 28 Q158 28 158 84 L158 140 L144 140 L143 68 L57 68 L56 140 Z", hair)
        "longside" -> fill("M42 140 Q36 100 44 82 Q40 28 100 28 Q160 28 156 82 Q164 104 158 140 L146 140 Q148 110 144 92 Q140 66 120 60 Q98 74 72 76 Q58 80 56 100 L56 140 Z", hair)
        "ponytail" -> {
            fill("M50 86 Q48 34 100 32 Q152 34 150 86 Q140 58 100 56 Q60 58 50 86 Z", hair)
            circ(141f, 57f, 5f, Color(0xFFE76F51))
        }
        "braids" -> fill("M50 88 Q48 34 100 32 Q152 34 150 88 Q146 54 104 50 L100 40 L96 50 Q54 54 50 88 Z", hair)
        "buns" -> {
            circ(62f, 40f, 16f, hair); circ(138f, 40f, 16f, hair)
            fill("M50 84 Q50 36 100 34 Q150 36 150 84 Q140 58 100 56 Q60 58 50 84 Z", hair)
        }
        "bald" -> oval(82f, 54f, 14f, 7f, Color.White, 0.22f)
    }
    when (look.hat) {
        "cap" -> {
            fill("M52 68 Q50 22 100 20 Q150 22 148 68 Z", Color(0xFF2A9D8F))
            stroke("M100 22 L100 66 M80 27 Q72 44 74 66 M120 27 Q128 44 126 66", Color(0xFF1F776C), 2.5f)
            stroke("M46 70 Q100 54 154 70", Color(0xFF1F776C), 9f)
            circ(100f, 21f, 5f, Color(0xFF1F776C))
        }
        "bandana" -> {
            fill("M54 72 Q42 98 36 130 L52 130 Q58 102 64 74 Z", Color(0xFF9E3428))
            fill("M50 70 Q50 26 100 24 Q150 26 150 70 Z", Color(0xFFC44536))
            box(46f, 62f, 108f, 12f, 6f, Color(0xFF9E3428))
            for (x in listOf(72f, 100f, 128f)) circ(x, 44f, 3f, Color(0xFFF4E9DC), 0.8f)
            circ(86f, 32f, 2.5f, Color(0xFFF4E9DC), 0.8f); circ(114f, 32f, 2.5f, Color(0xFFF4E9DC), 0.8f)
        }
        "turban" -> {
            fill("M46 82 Q38 18 100 14 Q162 18 154 82 Q130 64 100 74 Q70 64 46 82 Z", Color(0xFF3D5A80))
            stroke("M56 46 Q100 30 148 64 M52 66 Q96 46 136 24", Color(0xFF2C4463), 4f)
        }
        "hijab" -> {
            fill("M40 100 Q38 26 100 26 Q162 26 160 100 Q160 142 120 152 L80 152 Q40 142 40 100 Z M58 92 Q60 134 100 136 Q140 134 142 92 Q140 56 100 54 Q60 56 58 92 Z", Color(0xFF6D597A))
            stroke("M62 128 Q100 150 138 128", Color(0xFF57466A), 3f)
        }
        "safari" -> {
            oval(100f, 52f, 72f, 15f, Color(0xFFC79A5B))
            fill("M62 52 Q62 14 100 12 Q138 14 138 52 Z", Color(0xFFDCB676))
            drawRect(Color(0xFF7A5A34), Offset(62f, 40f), Size(76f, 9f))
        }
        "beanie" -> {
            fill("M50 66 Q50 20 100 18 Q150 20 150 66 Z", Color(0xFFE76F51))
            box(46f, 56f, 108f, 18f, 9f, Color(0xFFC4553A)); circ(100f, 16f, 10f, Color(0xFFF4A261))
        }
        "torch" -> {
            stroke("M50 70 Q100 52 150 70", Color(0xFF33424A), 9f)
            circ(100f, 60f, 22f, Color(0xFFFFE27A), 0.28f)
            box(88f, 50f, 24f, 18f, 6f, Color(0xFF33424A)); circ(100f, 59f, 7f, Color(0xFFFFF6C2))
        }
        "mushroom" -> {
            // a worn black top hat with mushrooms and moss growing around its brim
            val felt = Color(0xFF2C2E36)
            val edge = Color(0xFF4A4D59)
            val stem = Color(0xFFCDB08A)
            val cap = Color(0xFFE3BF8F)
            val tan = Color(0xFFCB8F55)
            val moss = Color(0xFF6E9440)
            // far side of the brim, hiding the hair behind it
            fill("M27 43 Q56 30 100 30 Q144 30 173 43 Q150 64 100 64 Q50 64 27 43 Z", Color(0xFF1F2127))
            // mushrooms behind the crown
            seg(52f, 50f, 50f, 30f, stem, 4f); seg(149f, 50f, 151f, 32f, stem, 4f)
            fill("M37 32 Q40 19 50 19 Q61 19 63 32 Q50 36 37 32 Z", cap); fill("M139 34 Q141 22 151 22 Q162 22 164 34 Q151 38 139 34 Z", cap)
            // brim, turned up at the sides
            fill("M26 42 Q28 38 33 42 Q60 56 100 56 Q140 56 167 42 Q172 38 174 42 Q172 68 100 70 Q28 68 26 42 Z", felt)
            stroke("M28 45 Q36 66 100 68 Q164 66 172 45", edge, 2.5f)
            // crown and band
            fill("M61 12 Q100 4 139 12 L135 54 Q100 61 65 54 Z", felt)
            oval(100f, 12f, 39f, 7f, edge); oval(100f, 12.5f, 36f, 5.4f, Color(0xFF383B45))
            stroke("M72 24 Q76 34 73 42", edge, 2.5f, 0.6f)
            fill("M64 42 Q100 50 136 42 L135 54 Q100 61 65 54 Z", Color(0xFF17181D))
            // moss
            oval(48f, 56f, 13f, 4.5f, moss); oval(70f, 60f, 12f, 4f, Color(0xFF557A32)); oval(120f, 61f, 15f, 4.5f, moss)
            oval(150f, 56f, 12f, 4.5f, Color(0xFF557A32)); oval(96f, 62f, 11f, 3f, Color(0xFF6B4A32))
            // mushrooms in front
            seg(43f, 56f, 40f, 42f, stem, 3.5f); fill("M29 43 Q32 32 40 32 Q49 32 51 43 Q40 47 29 43 Z", tan)
            seg(60f, 59f, 62f, 40f, stem, 5f); fill("M46 41 Q49 26 62 26 Q75 26 78 41 Q62 46 46 41 Z", cap)
            seg(82f, 62f, 81f, 53f, stem, 3f); fill("M73 54 Q75 46 81 46 Q88 46 89 54 Q81 57 73 54 Z", tan)
            seg(109f, 62f, 110f, 51f, stem, 3f); fill("M101 52 Q103 43 110 43 Q117 43 119 52 Q110 55 101 52 Z", cap)
            seg(124f, 62f, 125f, 55f, stem, 2.5f); fill("M119 56 Q120 50 125 50 Q130 50 131 56 Q125 58 119 56 Z", tan)
            seg(141f, 59f, 140f, 38f, stem, 5f); fill("M125 39 Q128 24 140 24 Q153 24 156 39 Q140 44 125 39 Z", cap)
            seg(157f, 55f, 159f, 45f, stem, 3f); fill("M150 46 Q152 37 159 37 Q167 37 168 46 Q159 49 150 46 Z", tan)
            stroke("M56 33 Q59 30 64 30 M134 31 Q137 28 142 28", Color.White, 2f, 0.45f)
        }
        "laurel" -> {
            val stem = Color(0xFFB98A1E)
            stroke("M49 78 Q50 42 90 33 M151 78 Q150 42 110 33", stem, 3f)
            for (side in listOf(-1f, 1f)) for (k in 0..4) {
                val a = Math.toRadians(20.0 + k * 13.5)
                val x = 100f + side * (53f * kotlin.math.sin(a)).toFloat()
                val y = 86f - (55f * kotlin.math.cos(a)).toFloat()
                val turn = side * (20f + k * 13.5f)
                rotate(turn - side * 35f, Offset(x, y)) { oval(x, y - 7f, 4.2f, 8.5f, Color(0xFFE0A91F)) }
                rotate(turn - side * 140f, Offset(x, y)) { oval(x, y - 7f, 4.2f, 8.5f, Color(0xFFFFD45C)) }
            }
        }
        "veil" -> {
            fill("M34 54 L30 146 Q100 166 170 146 L166 54 Z", Color(0xFFF3EFE2), 0.32f)
            stroke(
                "M44 60 L40 150 M60 60 L58 156 M76 60 L76 160 M92 60 L92 162 M108 60 L108 162 M124 60 L124 160 M140 60 L142 156 M156 60 L160 150 M34 80 L166 80 M33 102 L167 102 M32 124 L168 124",
                Color(0xFFF3EFE2), 1f, 0.45f,
            )
            oval(100f, 54f, 72f, 14f, Color(0xFFEFE6CC))
            fill("M64 54 Q64 18 100 16 Q136 18 136 54 Z", Color(0xFFFBF6E8))
        }
    }

    // a pal at the feet, or on the shoulder when only the chest up is shown
    var palX = if (bust) 122f else 0f
    var palY = if (bust) -79f else 0f
    if (bust && look.companion == "beetle") { palX = 115f; palY = -82f }
    val palScale = if (bust) 0.68f else 1f
    translate(palX, palY) { scale(palScale, palScale, Offset(34f, 225f)) {
        when (look.companion) {
            "dragon" -> drawTinyDragon()
            "chameleon" -> {
                stroke("M16 214 Q2 212 4 200 Q7 191 15 194 Q20 199 14 203", Color(0xFFB36BFF), 5.5f)
                stroke("M20 218 L17 226 M44 218 L47 226", Color(0xFF3E9B70), 6f)
                fill("M10 214 Q12 190 34 189 Q54 190 56 212 Q46 223 30 222 Q16 222 10 214 Z", Color(0xFF52B788))
                stroke("M17 203 Q21 210 18 217", Color(0xFF8A7BEF), 5.5f); stroke("M24 196 Q29 208 25 219", Color(0xFF4CB8E8), 5.5f)
                stroke("M40 194 Q44 206 40 219", Color(0xFFFFD166), 5.5f); stroke("M47 199 Q50 208 47 216", Color(0xFFF4954E), 5f)
                fill("M42 200 Q44 176 58 178 Q68 184 72 200 Q74 208 64 210 Q50 212 42 200 Z", Color(0xFFEF6A5B))
                fill("M44 192 Q42 180 47 173 Q56 172 63 181 Z", Color(0xFFD94F45))
                stroke("M58 205 Q66 206 71 202", dark, 1.8f)
                circ(58f, 193f, 7.5f, Color(0xFFFFE3A3)); circ(60f, 193f, 3.4f, dark); circ(61f, 192f, 1.1f, Color.White)
            }
            "beetle" -> {
                stroke("M18 206 L8 200 M18 216 L6 218 M50 206 L60 200 M50 216 L62 218", dark, 2.5f)
                circ(34f, 196f, 8f, dark)
                oval(34f, 214f, 17f, 15f, Color(0xFF2A9D8F))
                seg(34f, 200f, 34f, 229f, Color(0xFF1D6F66), 2f)
                circ(28f, 210f, 2.5f, Color(0xFF8FF0E0), 0.8f)
                circ(31f, 194f, 1.6f, Color.White); circ(37f, 194f, 1.6f, Color.White)
            }
        }
    } }
    if (look.companion == "butterfly") {
        // lands on top of the head, or on the hat
        var top = 24f
        when (look.hat) {
            "safari" -> top = 22f
            "beanie" -> top = 22f
            "mushroom" -> top = 22f
            "veil" -> top = 22f
            "turban" -> top = 22f
            "cap" -> top = 22f
        }
        translate(3f, top - 100f) { rotate(12f, Offset(100f, 100f)) {
            val blue = Color(0xFF4CB8E8)
            val upper = "M101 100 Q104 82 119 83 Q127 90 117 101 Q109 105 101 102 Z M99 100 Q96 82 81 83 Q73 90 83 101 Q91 105 99 102 Z"
            val lower = "M101 101 Q113 101 115 109 Q112 117 106 113 Q102 109 101 101 Z M99 101 Q87 101 85 109 Q88 117 94 113 Q98 109 99 101 Z"
            fill(lower, Color(0xFF2F8FC4)); stroke(lower, dark, 1.8f)
            fill(upper, blue); stroke(upper, dark, 1.8f)
            circ(115f, 89f, 2.2f, Color.White); circ(85f, 89f, 2.2f, Color.White)
            circ(110f, 95f, 1.6f, Color.White); circ(90f, 95f, 1.6f, Color.White)
            stroke("M100 93 Q102 86 106 84 M100 93 Q98 86 94 84", dark, 1.4f)
            oval(100f, 102f, 2.4f, 9f, dark)
        } }
    }
    if (look.companion == "bee") {
        rotate(-25f, Offset(30f, 140f)) { oval(30f, 140f, 9f, 12f, Color(0xFFE8F6FF), 0.85f) }
        rotate(25f, Offset(44f, 140f)) { oval(44f, 140f, 9f, 12f, Color(0xFFE8F6FF), 0.85f) }
        oval(37f, 156f, 15f, 11f, Color(0xFFFFC93C))
        drawRect(dark, Offset(33f, 146f), Size(5f, 21f)); drawRect(dark, Offset(42f, 147f), Size(5f, 19f))
        circ(26f, 154f, 2f, dark)
    }
}

/** The explorer at [width]. With [bust], only the chest up (for customising the look). */
@Composable
fun ExplorerAvatar(look: AvatarLook, width: Dp, bust: Boolean, modifier: Modifier = Modifier) {
    val h = if (bust) 186f else 240f
    Canvas(modifier.size(width, width * (h / 200f)).semantics { contentDescription = "Your explorer" }) {
        val k = size.width / 200f
        clipRect {
            withTransform({ scale(k, k, Offset.Zero) }) { drawExplorer(look, bust) }
        }
    }
}

// ------------------------------------------------------------------ builder screen

@Composable
fun ExplorerScreen(stats: CatchStats?, onBack: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    var look by remember { mutableStateOf(AvatarLook.load(context)) }
    var tab by remember { mutableStateOf(AvatarSlot.LOOK) }
    val bust = tab != AvatarSlot.OUTFIT
    val items = if (tab == AvatarSlot.LOOK && !look.male) emptyList() else AvatarItems.of(tab)
    val shown = items.filter { it.unlocked(stats) }
    val green = MaterialTheme.colorScheme.primary

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
            Text("Your explorer", fontSize = 20.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.weight(1f))
            val total = AvatarItems.all.count { it.unlocked(stats) && it.key != "none" && it.slot != AvatarSlot.LOOK && it.slot != AvatarSlot.FACE && it.slot != AvatarSlot.HAIR }
            Text(
                "$total items", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted,
                modifier = Modifier.padding(end = 16.dp).background(CardBg, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        Box(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(300.dp).clip(RoundedCornerShape(28.dp)).background(CardBg),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(Modifier.align(Alignment.TopCenter).offset(y = 30.dp).size(260.dp).clip(CircleShape).background(Color(0xFF1E3A2E)))
            ExplorerAvatar(look, 236.dp, bust, Modifier.padding(bottom = 4.dp))
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AvatarSlot.entries.filter { it != AvatarSlot.FACE }.forEach { s ->
                val on = s == tab
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (on) Color(0xFF1E3A2E) else Color.Transparent)
                        .border(2.dp, if (on) green else Color(0xFF2A3A40), RoundedCornerShape(22.dp))
                        .clickable { tab = s },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(s.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (on) Color(0xFFB7E4C7) else Muted, maxLines = 1, softWrap = false)
                }
            }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (tab == AvatarSlot.LOOK) {
                Text("Body", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(bottom = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 14.dp)) {
                    listOf("f" to "Female", "m" to "Male").forEach { (key, label) ->
                        val on = look.body == key
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (on) Color(0xFF1E3A2E) else CardBg)
                                .border(2.dp, if (on) green else Color(0xFF2A3A40), RoundedCornerShape(14.dp))
                                .clickable { look = look.copy(body = key, beard = if (key == "m") look.beard else "none") },
                            contentAlignment = Alignment.Center,
                        ) { Text(label, fontWeight = FontWeight.Bold, color = if (on) Color(0xFFB7E4C7) else Muted) }
                    }
                }
                SwatchRow("Skin", AvatarLook.SKINS, look.skin) { look = look.copy(skin = it) }
                Text("Expression", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(bottom = 8.dp))
                TileGrid(AvatarItems.of(AvatarSlot.FACE), look, bust) { look = it }
                if (look.male) Text("Beard", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (tab == AvatarSlot.HAIR) {
                SwatchRow("Hair colour", AvatarLook.HAIR_COLORS, look.hairColor) { look = look.copy(hairColor = it) }
                Text("Hairstyle", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (tab == AvatarSlot.PAL && stats != null && stats.eggFound && !stats.eggHatched) {
                EggTile(stats.eggCracks)
                Spacer(Modifier.height(10.dp))
            }
            TileGrid(shown, look, bust) { look = it }
            if (shown.size < items.size) {
                Text(
                    "Earn more items from achievements.",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }

        Button(
            onClick = {
                AvatarLook.save(context, look)
                android.widget.Toast.makeText(context, "Your explorer is saved", android.widget.Toast.LENGTH_SHORT).show()
                onSaved()
            },
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(54.dp),
            shape = RoundedCornerShape(16.dp),
        ) { Text("Save", fontSize = 17.sp, fontWeight = FontWeight.Black) }
    }
}

@Composable
private fun TileGrid(items: List<AvatarItem>, look: AvatarLook, bust: Boolean, onPick: (AvatarLook) -> Unit) {
    items.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            row.forEach { item ->
                ItemTile(item, look.with(item.slot, item.key), look[item.slot] == item.key, bust, Modifier.weight(1f)) {
                    onPick(look.with(item.slot, item.key))
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SwatchRow(label: String, options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(bottom = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 14.dp)) {
        options.forEach { (c, name) ->
            val on = c.equals(current, ignoreCase = true)
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .border(3.dp, if (on) MaterialTheme.colorScheme.primary else Color(0xFF2A3A40), CircleShape)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(hex(c))
                    .clickable { onPick(c) }
                    .semantics { contentDescription = name },
            )
        }
    }
}

@Composable
private fun ItemTile(item: AvatarItem, preview: AvatarLook, selected: Boolean, bust: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .background(CardBg)
            .border(2.5.dp, if (selected) MaterialTheme.colorScheme.primary else Color(0xFF22323A), shape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = item.name }
            .padding(6.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1B2A2F)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            ExplorerAvatar(preview, if (bust) 92.dp else 76.dp, bust)
            if (item.achievement != null) {
                Text(
                    "EARNED", fontSize = 9.sp, fontWeight = FontWeight.Black, color = Color(0xFF08261A),
                    modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(7.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
        }
    }
}
