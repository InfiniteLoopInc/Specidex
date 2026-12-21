package com.infiniteloopinc.specidex.ui

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object PhotoTips {
    private const val KEY = "seenPhotoTips"
    fun seen(context: Context) = context.getSharedPreferences("specidex", Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun markSeen(context: Context) = context.getSharedPreferences("specidex", Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()

    const val EXAMPLE = "phototips/example.jpg"
    const val CREDIT = "Example photo: Kimberly Emerson / USFWS (public domain)"
}

private val DO = listOf(
    "Get close" to "The animal, bug or plant should fill most of the photo.",
    "Keep it sharp" to "Tap the screen to focus on it and hold the phone still.",
    "Show all of it" to "Head to tail, with nothing cut off at the edges.",
    "Use daylight" to "Light from behind you or to the side, not behind the subject.",
    "Show the markings" to "From the side or above, so patterns, wings or leaves are visible.",
    "One at a time" to "If there are several, get close to just one.",
)
private val AVOID = listOf(
    "Tiny in the distance",
    "Blurry or moving",
    "Through glass or a net",
    "Too dark, or a bright sky behind it",
)

/** How to take a photo that's easy to identify, with an example. [firstTime] adds a button to open the camera. */
@Composable
fun PhotoTipsScreen(firstTime: Boolean, onBack: () -> Unit, onCamera: () -> Unit) {
    val context = LocalContext.current
    val example = remember {
        runCatching { context.assets.open(PhotoTips.EXAMPLE).use { BitmapFactory.decodeStream(it)?.asImageBitmap() } }.getOrNull()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
            Text("Photo tips", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Text(
                if (firstTime) "Before your first catch: a good photo makes identification much easier." else "A good photo makes identification much easier.",
                color = Muted, fontSize = 14.sp,
            )
            if (example != null) {
                Spacer(Modifier.height(14.dp))
                Image(
                    example, contentDescription = "Example of a good photo: a monarch butterfly filling the frame, sharp and in daylight",
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.FillWidth,
                )
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text("  A perfect photo", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Text(PhotoTips.CREDIT, fontSize = 11.sp, color = Muted)
            }
            Spacer(Modifier.height(16.dp))
            DO.forEach { (title, detail) ->
                Row(Modifier.padding(vertical = 6.dp)) {
                    Icon(
                        Icons.Filled.Check, null, tint = Color(0xFF08261A),
                        modifier = Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(3.dp),
                    )
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                        Text(detail, fontSize = 13.sp, color = Muted)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Avoid", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AVOID.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Close, null, tint = Color(0xFF2A0F0F),
                            modifier = Modifier.size(22.dp).clip(CircleShape).background(Color(0xFFE76F51)).padding(4.dp),
                        )
                        Text(a, fontSize = 14.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        if (firstTime) {
            Button(
                onClick = { PhotoTips.markSeen(context); onCamera() },
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(54.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Got it, open the camera", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
