package com.infiniteloopinc.specidex.ui

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Smallest box that counts, as a share of the photo's width or height: anything less is a stray tap. */
private const val SMALLEST = 0.03f

/**
 * Lets the player drag a box around the animal, bug or plant. The box is given in parts of the photo (0 to 1).
 * Dragging a corner resizes it, dragging inside moves it, and dragging elsewhere draws a new one.
 */
@Composable
fun MarkBox(bitmap: Bitmap, start: RectF?, onCancel: () -> Unit, onDone: (RectF) -> Unit) {
    var box by remember { mutableStateOf(start?.let { Rect(it.left, it.top, it.right, it.bottom) }) }
    var area by remember { mutableStateOf(IntSize.Zero) }

    /** Where the photo sits inside the drawing area (it's fitted, so there can be empty bands). */
    fun photoRect(): Rect {
        val scale = min(area.width / bitmap.width.toFloat(), area.height / bitmap.height.toFloat())
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        return Rect(Offset((area.width - w) / 2, (area.height - h) / 2), Size(w, h))
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Mark it in the photo", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Text(
            "Drag a box around the animal, bug or plant. Drag a corner to adjust it.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { area = it }
                .semantics { contentDescription = "Photo to mark" }
                .pointerInput(bitmap) {
                    val reach = 32.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val photo = photoRect()
                        if (photo.width <= 0f || photo.height <= 0f) return@awaitEachGesture
                        fun part(o: Offset) = Offset(
                            ((o.x - photo.left) / photo.width).coerceIn(0f, 1f),
                            ((o.y - photo.top) / photo.height).coerceIn(0f, 1f),
                        )
                        val old = box
                        // The corner that stays put while the opposite one is dragged; null when moving the whole box.
                        var anchor: Offset? = part(down.position)
                        if (old != null) {
                            val corners = listOf(old.topLeft to old.bottomRight, old.bottomRight to old.topLeft, old.topRight to old.bottomLeft, old.bottomLeft to old.topRight)
                            val near = corners.minBy { (it.first.toPhoto(photo) - down.position).getDistance() }
                            if ((near.first.toPhoto(photo) - down.position).getDistance() <= reach) anchor = near.second
                            else if (old.contains(part(down.position))) anchor = null
                        }
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val step = change.positionChange()
                            if (step != Offset.Zero) {
                                val to = part(change.position)
                                val fixed = anchor
                                val now = box
                                if (fixed != null) {
                                    box = Rect(min(fixed.x, to.x), min(fixed.y, to.y), max(fixed.x, to.x), max(fixed.y, to.y))
                                } else if (now != null) {
                                    val dx = (step.x / photo.width).coerceIn(-now.left, 1f - now.right)
                                    val dy = (step.y / photo.height).coerceIn(-now.top, 1f - now.bottom)
                                    box = now.translate(dx, dy)
                                }
                                change.consume()
                            }
                        }
                        // A stray tap doesn't replace a good box.
                        if (!usable(box)) box = old
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(bitmap.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
            Canvas(Modifier.matchParentSize()) {
                val b = box ?: return@Canvas
                val photo = photoRect()
                val a = b.topLeft.toPhoto(photo)
                val z = b.bottomRight.toPhoto(photo)
                val shade = Color.Black.copy(alpha = 0.55f)
                drawRect(shade, photo.topLeft, Size(photo.width, a.y - photo.top))
                drawRect(shade, Offset(photo.left, z.y), Size(photo.width, photo.bottom - z.y))
                drawRect(shade, Offset(photo.left, a.y), Size(a.x - photo.left, z.y - a.y))
                drawRect(shade, Offset(z.x, a.y), Size(photo.right - z.x, z.y - a.y))
                drawRoundRect(ScanGreen, a, Size(z.x - a.x, z.y - a.y), CornerRadius(4.dp.toPx()), style = Stroke(2.5.dp.toPx()))
                for (c in listOf(a, z, Offset(a.x, z.y), Offset(z.x, a.y))) {
                    drawCircle(Color.Black.copy(alpha = 0.5f), 9.dp.toPx(), c)
                    drawCircle(ScanGreen, 7.dp.toPx(), c)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = { box?.let { onDone(RectF(it.left, it.top, it.right, it.bottom)) } },
            enabled = usable(box),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) { Text("Identify this", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

private fun usable(b: Rect?) = b != null && abs(b.width) >= SMALLEST && abs(b.height) >= SMALLEST

private fun Offset.toPhoto(photo: Rect) = Offset(photo.left + x * photo.width, photo.top + y * photo.height)
