package com.infiniteloopinc.specidex.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
 * The back of a card. Art made outside the app gets the same frame and wordmark on every back,
 * so they all look like one set; the two drawn in-house already have theirs.
 */
@Composable
fun CardBackImage(back: CardBack, modifier: Modifier = Modifier, small: Boolean = false) {
    val art = rememberBackArt(back)
    Box(modifier.background(Color(0xFF172226))) {
        art?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (!back.ownFrame) {
            val inset = if (small) 5.dp else 9.dp
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(inset)
                    .border(if (small) 1.dp else 1.5.dp, Color(0xCCF3E9CF), RoundedCornerShape(if (small) 6.dp else 10.dp))
            )
            if (!small) {
                Text(
                    "SPECIDEX",
                    color = Color(0xFFF3E9CF),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                        .background(Color(0x99101719), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
    }
}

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
        val unlockedCount = stats?.let { CardBacks.unlocked(it).size } ?: 1
        Text(
            "Unlock new backs by exploring. The back you choose shows on the face-down card before every reveal. $unlockedCount of ${CardBacks.all.size} unlocked.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(CardBacks.all, key = { it.key }) { back ->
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
                        CardBackImage(back, Modifier.fillMaxSize(), small = true)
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
