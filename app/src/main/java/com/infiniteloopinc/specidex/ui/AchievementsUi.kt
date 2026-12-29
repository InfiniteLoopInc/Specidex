package com.infiniteloopinc.specidex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.infiniteloopinc.specidex.Achievement
import com.infiniteloopinc.specidex.AchievementGroup
import com.infiniteloopinc.specidex.Achievements
import com.infiniteloopinc.specidex.CatchStats

/** Every achievement by category, with progress. The secret one stays a mystery until it's earned. */
@Composable
fun AchievementsScreen(stats: CatchStats?, onBack: () -> Unit) {
    val listed = Achievements.all.filter { !it.secret || it.done(stats) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
            }
            Text("Achievements", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            Text(
                "${listed.count { it.done(stats) }} of ${listed.size}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Muted,
                modifier = Modifier.padding(end = 16.dp),
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AchievementGroup.entries.forEach { group ->
                val inGroup = Achievements.all.filter { it.group == group }
                item(key = group.name) {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(group.label, fontSize = 16.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                        if (group != AchievementGroup.SECRET) {
                            Text("${inGroup.count { it.done(stats) }} of ${inGroup.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted)
                        }
                    }
                }
                items(inGroup, key = { "${group.name}/${it.name}" }) { AchievementRow(it, stats) }
            }
        }
    }
}

@Composable
private fun AchievementRow(a: Achievement, stats: CatchStats?) {
    val done = a.done(stats)
    val hidden = a.secret && !done
    val teaser = if (hidden && stats != null) a.teaser(stats) else null
    val green = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardBg)
            .border(1.5.dp, if (done) green else Color(0xFF22323A), shape)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hidden) teaser?.first ?: "???" else a.name, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f),
            )
            if (done) Icon(Icons.Filled.CheckCircle, contentDescription = "Earned", tint = green, modifier = Modifier.size(20.dp))
            else if (!hidden) Text("${a.progress(stats)} of ${a.target}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted)
        }
        Text(if (hidden) teaser?.second ?: "Keep exploring to find out" else a.goal, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
        if (!hidden) {
            if (!done) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { a.progress(stats).toFloat() / a.target },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            Text(
                if (done) "Unlocked: ${a.reward}" else if (a.hiddenReward) "Unlocks: a hidden card back" else "Unlocks: ${a.reward}",
                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (done) green else Muted, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
