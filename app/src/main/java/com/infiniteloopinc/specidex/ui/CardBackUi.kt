package com.infiniteloopinc.specidex.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infiniteloopinc.specidex.CardBack
import com.infiniteloopinc.specidex.CardBacks
import com.infiniteloopinc.specidex.CatchStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val cache = HashMap<String, ImageBitmap>()

/** A card back's art, decoded once off the main thread and kept for the session. */
@Composable
private fun rememberBackArt(back: CardBack): ImageBitmap? {
    val context = LocalContext.current
    val art by produceState(cache[back.asset], back.asset) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching { context.assets.open(back.asset).use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
            }?.also { cache[back.asset] = it }
        }
    }
    return art
}

/**
 * The back of a card. Art made outside the app sits inside the Field guide frame (deep green border,
 * gold double hairline, a compass diamond and a SPECIDEX plaque), so every back looks like one set.
 * The two drawn in-house already have their frames. The frame scales with the card's width.
 */
@Composable
fun CardBackImage(back: CardBack, modifier: Modifier = Modifier) {
    val art = rememberBackArt(back)
    if (back.ownFrame) {
        Box(modifier.background(FrameGreen)) {
            art?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        return
    }
    BoxWithConstraints(modifier.background(FrameGreen)) {
        val u = maxWidth / 180f // the frame was designed on a 180dp-wide card
        Box(
            Modifier
                .fillMaxSize()
                .padding(u * 12f)
                .clip(RoundedCornerShape(u * 4f))
                .background(Color(0xFF172226))
        ) {
            art?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Canvas(Modifier.fillMaxSize()) {
            val k = size.width / 180f
            val gold = Color(0xFFC9B27C)
            drawRoundRect(gold, Offset(5f * k, 5f * k), Size(size.width - 10f * k, size.height - 10f * k), CornerRadius(7f * k), style = Stroke(1.5f * k))
            drawRoundRect(gold.copy(alpha = 0.8f), Offset(9f * k, 9f * k), Size(size.width - 18f * k, size.height - 18f * k), CornerRadius(4f * k), style = Stroke(0.7f * k))
            val cx = size.width / 2
            val diamond = Path().apply { moveTo(cx, 1f * k); lineTo(cx + 7f * k, 9f * k); lineTo(cx, 17f * k); lineTo(cx - 7f * k, 9f * k); close() }
            drawPath(diamond, gold)
            drawPath(diamond, FrameGreen, style = Stroke(1.5f * k))
        }
        if (maxWidth >= 100.dp) { // unreadable on thumbnails
            val fs = with(androidx.compose.ui.platform.LocalDensity.current) { (u * 9f).toSp() }
            Text(
                "SPECIDEX",
                color = Color(0xFFE9D9A8),
                fontSize = fs,
                fontWeight = FontWeight.Bold,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                letterSpacing = fs * 0.33f,
                lineHeight = fs * 1.25f, // the theme's default is far taller than the plaque
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = u * 3f)
                    .background(FrameGreen, RoundedCornerShape(u * 4f))
                    .border(1.dp, Color(0xFFC9B27C), RoundedCornerShape(u * 4f))
                    .padding(horizontal = u * 12f, vertical = u * 2f),
            )
        }
    }
}

private val FrameGreen = Color(0xFF1F3326)

/** Every card back: pick an unlocked one, or see how close you are to the rest. */
@Composable
fun CardBacksScreen(stats: CatchStats?, onBack: () -> Unit) {
    val context = LocalContext.current
    var chosen by remember { mutableStateOf(CardBacks.selected(context).key) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
            Text("Card backs", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        }
        val shownBacks = CardBacks.visible(stats)
        val unlockedCount = stats?.let { st -> CardBacks.all.count { CardBacks.isUnlocked(it, st) } } ?: 1
        Text(
            "Unlock new backs by exploring. The back you choose shows on the face-down card before every reveal. $unlockedCount of ${CardBacks.all.size} unlocked. Some stay hidden until you find them.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(shownBacks, key = { it.key }) { back ->
                val open = stats == null && back.target == 0 || stats != null && CardBacks.isUnlocked(back, stats)
                val inUse = back.key == chosen
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = open) { CardBacks.select(context, back); chosen = back.key }
                        .padding(2.dp)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(5f / 7f)
                            .clip(shape)
                            .border(if (inUse) 3.dp else 1.dp, if (inUse) MaterialTheme.colorScheme.primary else Color(0xFF2A3A40), shape)
                    ) {
                        CardBackImage(back, Modifier.fillMaxSize())
                        if (!open) {
                            Box(Modifier.fillMaxSize().background(Color(0xB3101719)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Lock, contentDescription = "Locked", tint = Color(0xFFFFD36B), modifier = Modifier.size(30.dp))
                            }
                        }
                        if (inUse) {
                            Text(
                                "IN USE",
                                color = Color(0xFF08261A), fontSize = 10.sp, fontWeight = FontWeight.Black,
                                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(back.name, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    Text(back.goal, fontSize = 12.sp, color = Muted, lineHeight = 16.sp)
                    if (!open && stats != null && back.target > 1) {
                        val have = CardBacks.progress(back, stats)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { have.toFloat() / back.target },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = MaterialTheme.colorScheme.secondary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )
                        Text("$have of ${back.target}", fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}
