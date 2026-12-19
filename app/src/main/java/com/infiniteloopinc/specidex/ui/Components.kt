package com.infiniteloopinc.specidex.ui

import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infiniteloopinc.specidex.Images
import com.infiniteloopinc.specidex.Rarity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Solid border for common tiers, an animated holographic one for Epic and Legendary. */
@Composable
fun Modifier.rarityBorder(rarity: Rarity, width: Dp, shape: Shape): Modifier {
    if (!rarity.shiny) return this.border(width, rarity.color, shape)
    val transition = rememberInfiniteTransition(label = "holo")
    val x by transition.animateFloat(
        initialValue = 0f,
        targetValue = 800f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "holoX",
    )
    val colors = if (rarity == Rarity.SECRET) {
        listOf(Color(0xFFFF7EDB), Color(0xFF7DF9FF), Color(0xFFFFF3B0), Color(0xFFB36BFF), Color(0xFFFF7EDB))
    } else if (rarity == Rarity.LEGENDARY) {
        listOf(Color(0xFFFFB703), Color(0xFFFFF3B0), Color(0xFFFB8500), Color(0xFFFFB703))
    } else {
        listOf(Color(0xFFB36BFF), Color(0xFF7DF9FF), Color(0xFFFF7EDB), Color(0xFFB36BFF))
    }
    val brush = Brush.linearGradient(colors, start = Offset(x, 0f), end = Offset(x + 400f, 400f), tileMode = TileMode.Mirror)
    return this.border(width, brush, shape)
}

@Composable
fun RarityBadge(rarity: Rarity, modifier: Modifier = Modifier) {
    Text(
        rarity.label.uppercase(),
        modifier = modifier
            .background(rarity.color.copy(alpha = 0.18f), RoundedCornerShape(50))
            .border(1.dp, rarity.color, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
        color = rarity.color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
    )
}

private object PhotoCache {
    private val cache = LruCache<String, ImageBitmap>(120)
    fun get(path: String, maxDim: Int): ImageBitmap? {
        val key = "$path@$maxDim"
        cache.get(key)?.let { return it }
        val img = Images.decodeFile(path, maxDim)?.asImageBitmap() ?: return null
        if (maxDim <= 400) cache.put(key, img)
        return img
    }
}

/** Loads a saved JPEG off the main thread. */
@Composable
fun PhotoFile(path: String, maxDim: Int, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val img by produceState<ImageBitmap?>(null, path, maxDim) {
        value = withContext(Dispatchers.IO) { PhotoCache.get(path, maxDim) }
    }
    val current = img
    if (current != null) {
        Image(current, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        Box(modifier.background(Color(0xFF213036)))
    }
}
