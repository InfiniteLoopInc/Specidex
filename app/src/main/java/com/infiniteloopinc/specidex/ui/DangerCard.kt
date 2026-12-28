package com.infiniteloopinc.specidex.ui

import androidx.compose.foundation.background
import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infiniteloopinc.specidex.Danger
import com.infiniteloopinc.specidex.DangerKind
import com.infiniteloopinc.specidex.DangerLevel
import com.infiniteloopinc.specidex.Lookalike
import com.infiniteloopinc.specidex.Species

private val DangerLevel.color: Color
    get() = when (this) {
        DangerLevel.DANGEROUS -> Color(0xFFFF7B72)
        DangerLevel.CARE -> Color(0xFFFFA94D)
        DangerLevel.NONE_KNOWN -> Color(0xFF74C69D)
        DangerLevel.UNKNOWN -> Color(0xFFA9BAB3)
    }

private val DangerLevel.icon
    get() = if (this >= DangerLevel.CARE) Icons.Filled.Warning else Icons.Filled.Info

/** Mushrooms and plants: people might eat them. */
private fun edibleLooking(sp: Species) = sp.group == "plant" || sp.group == "fungus"

private const val NEVER_EAT = "Never eat something based on this app."

/** The coloured line under the photo: how careful to be, at a glance. */
@Composable
fun DangerStrip(danger: Danger, lookalike: Lookalike? = null, space: Boolean = true) {
    val level = lookalike?.danger?.level ?: danger.level
    val words = if (lookalike != null) "Could be dangerous" else level.label
    val short = if (lookalike != null) "" else danger.short
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = if (space) 10.dp else 0.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(level.color.copy(alpha = 0.16f))
            .border(1.dp, level.color.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(level.icon, contentDescription = null, tint = level.color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(words, color = level.color, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (short.isNotEmpty()) Text(short, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
        }
    }
}

/** The photo could also show something more dangerous than the answer. */
@Composable
fun LookalikeWarning(l: Lookalike) {
    val color = l.danger.level.color
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.10f))
            .padding(12.dp),
    ) {
        Text("This could also be: ${l.species.common}", color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            if (edibleLooking(l.species)) "Specidex can't rule it out, and it can harm you. $NEVER_EAT"
            else "Specidex can't rule it out, and it needs more care. Don't touch it, and keep your distance.",
            color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, lineHeight = 19.sp,
        )
    }
}

/** On a card, only a real warning gets the strip under the photo: the rest is one tap away in the Safety bar. */
@Composable
fun CardDangerStrip(danger: Danger) {
    if (danger.level >= DangerLevel.CARE) DangerStrip(danger)
}

/** Whether the player has had the "nothing known" kinds of safety text explained once. */
private object SafetySeen {
    private fun prefs(context: Context) = context.getSharedPreferences("specidex", Context.MODE_PRIVATE)
    fun has(context: Context, level: DangerLevel) = prefs(context).getBoolean("safetySeen_" + level.name, false)
    fun mark(context: Context, level: DangerLevel) = prefs(context).edit().putBoolean("safetySeen_" + level.name, true).apply()
}

/**
 * What the danger is, when it happens and what to do then. Warnings are always open. Without one, it's a bar that
 * opens with a tap, except on the first caught card of its kind ([caught]).
 */
@Composable
fun SafetyPanel(sp: Species, danger: Danger, caught: Boolean) {
    val color = danger.level.color
    val context = LocalContext.current
    val warning = danger.level >= DangerLevel.CARE
    var open by rememberSaveable(sp.id) { mutableStateOf(warning || caught && !SafetySeen.has(context, danger.level)) }
    LaunchedEffect(sp.id) { if (caught && !warning) SafetySeen.mark(context, danger.level) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.10f))
            .then(if (warning) Modifier else Modifier.clickable(onClickLabel = if (open) "Hide" else "Show") { open = !open })
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(danger.level.icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
            Text("  Safety", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = color)
            if (!warning) {
                Spacer(Modifier.weight(1f))
                Icon(
                    if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null, tint = color, modifier = Modifier.size(20.dp),
                )
            }
        }
        if (!open) {
            if (sp.group == "fungus") Text(NEVER_EAT, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            return@Column
        }
        if (!warning) Text(danger.level.label, color = color, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
        if (danger.kind != DangerKind.NONE) {
            Part("How serious is it?", danger.risk)
            Part("What it does", danger.kind.how)
            Part("When", danger.kind.whenIt)
            Part("If it happens", danger.help)
        } else {
            Part(null, if (danger.level == DangerLevel.NONE_KNOWN) {
                "We know of no serious danger to people. That's not a guarantee: wild animals can bite, and some dangerous species look alike."
            } else {
                "We don't have safety information about this one yet. So look, but don't touch."
            })
        }
        if (edibleLooking(sp)) {
            Text(NEVER_EAT, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Text(
            "General information, not medical advice. Specidex can be wrong about the species.",
            color = Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun Part(title: String?, text: String) {
    if (title != null) Text(title, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    else Spacer(Modifier.height(6.dp))
    Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, lineHeight = 20.sp)
}
