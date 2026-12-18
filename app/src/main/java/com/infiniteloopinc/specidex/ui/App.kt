@file:OptIn(ExperimentalMaterial3Api::class)

package com.infiniteloopinc.specidex.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.infiniteloopinc.specidex.Candidate
import com.infiniteloopinc.specidex.Catch
import com.infiniteloopinc.specidex.CatchStore
import com.infiniteloopinc.specidex.Classifier
import com.infiniteloopinc.specidex.Images
import com.infiniteloopinc.specidex.Mode
import com.infiniteloopinc.specidex.SpeciesDb
import com.infiniteloopinc.specidex.groupEmoji
import com.infiniteloopinc.specidex.iucnName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

class Engine(val db: SpeciesDb, val classifier: Classifier)

private sealed interface Screen {
    data object Home : Screen
    data class Identify(val uri: Uri) : Screen
    data class Card(val catchId: String, val fresh: Boolean) : Screen
}

@Composable
fun SpecidexApp() {
    val context = LocalContext.current
    val store = remember { CatchStore(context) }
    val engine by produceState<Engine?>(null) {
        value = withContext(Dispatchers.Default) {
            val db = SpeciesDb.load(context)
            Engine(db, Classifier(context, db))
        }
    }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var pendingUri by rememberSaveable { mutableStateOf<String?>(null) }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pendingUri
        if (ok && u != null) screen = Screen.Identify(Uri.parse(u))
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) screen = Screen.Identify(uri)
    }
    val openCamera = {
        val f = File(context.cacheDir, "captures/${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
        val u = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        pendingUri = u.toString()
        try {
            takePicture.launch(u)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show()
        }
    }
    val openGallery = {
        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .safeDrawingPadding()
    ) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(store, engine, openCamera, openGallery) { screen = Screen.Card(it.id, false) }
            is Screen.Identify -> IdentifyScreen(
                uri = s.uri,
                engine = engine,
                store = store,
                onBack = { screen = Screen.Home },
                onCaught = { screen = Screen.Card(it.id, true) },
            )
            is Screen.Card -> {
                val c = store.catches.firstOrNull { it.id == s.catchId }
                val e = engine
                if (c == null || e == null) {
                    LaunchedEffect(Unit) { screen = Screen.Home }
                } else {
                    CardScreen(c, s.fresh, e, store, onBack = { screen = Screen.Home }, onDeleted = { screen = Screen.Home })
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Home / collection

private enum class GroupFilter(val label: String, val groups: Set<String>?) {
    ALL("All", null),
    BUGS("Bugs", setOf("insect", "arachnid")),
    BIRDS("Birds", setOf("bird")),
    PLANTS("Plants", setOf("plant", "fungus")),
    ANIMALS("Animals", setOf("mammal", "reptile", "amphibian", "fish", "crustacean", "mollusc", "other")),
}

@Composable
private fun HomeScreen(
    store: CatchStore,
    engine: Engine?,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onOpen: (Catch) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(GroupFilter.ALL) }
    val db = engine?.db
    val all = store.bestPerSpecies()
    val shown = all.filter { c ->
        val g = db?.get(c.speciesId)?.group ?: "other"
        filter.groups == null || g in filter.groups!!
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
            Text("Specidex", fontSize = 30.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Stat("${all.size}", "species")
                Spacer(Modifier.width(24.dp))
                Stat("${store.totalPoints}", "points")
                Spacer(Modifier.width(24.dp))
                Stat("${store.catches.size}", "photos")
            }
            if (db != null && db.species.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { all.size.toFloat() / db.species.size },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Text(
                    "${all.size} of ${db.species.size} species found",
                    color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GroupFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                engine == null -> Centered { CircularProgressIndicator(); Text("Opening field guide…", color = Muted, modifier = Modifier.padding(top = 12.dp)) }
                engine.db.species.isEmpty() -> Centered {
                    Text("Species data is missing from this build.", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                }
                shown.isEmpty() -> Centered {
                    Text("🔍", fontSize = 48.sp)
                    Text(
                        if (all.isEmpty()) "Take a photo of an animal, bug or plant\nto catch your first species." else "Nothing in this group yet.",
                        color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)
                    )
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(shown, key = { it.id }) { c ->
                        val sp = engine.db[c.speciesId]
                        if (sp != null) MiniCard(c, sp.common, sp.rarity) { onOpen(c) }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onCamera,
                enabled = engine != null,
                modifier = Modifier.weight(1f).height(56.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("📷  Catch", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = onGallery,
                enabled = engine != null,
                modifier = Modifier.height(56.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("🖼  Photos") }
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Text(label, fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun MiniCard(c: Catch, name: String, rarity: com.infiniteloopinc.specidex.Rarity, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .clip(shape)
            .background(CardBg)
            .rarityBorder(rarity, 2.dp, shape)
            .clickable(onClick = onClick)
    ) {
        PhotoFile(c.thumb, 360, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            name,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
        Box(Modifier.fillMaxWidth().height(3.dp).background(rarity.color))
    }
}

// ------------------------------------------------------------------ Identify

@Composable
private fun IdentifyScreen(
    uri: Uri,
    engine: Engine?,
    store: CatchStore,
    onBack: () -> Unit,
    onCaught: (Catch) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(Mode.AUTO) }
    var results by remember { mutableStateOf<List<Candidate>?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(uri) {
        val b = withContext(Dispatchers.IO) { runCatching { Images.load(context, uri) }.getOrNull() }
        if (b == null) failed = true else bitmap = b
    }
    LaunchedEffect(bitmap, mode, engine) {
        val b = bitmap ?: return@LaunchedEffect
        val e = engine ?: return@LaunchedEffect
        results = null
        results = withContext(Dispatchers.Default) { e.classifier.classify(b, mode) }
    }

    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "Identify")
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            val b = bitmap
            if (b != null) {
                Image(
                    b.asImageBitmap(), null,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Fit,
                )
            } else if (failed) {
                Text("Couldn't open that photo.", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(12.dp))
            Text("What is it?", color = Muted, fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Mode.entries.forEach { m ->
                    FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.label) })
                }
            }
            Spacer(Modifier.height(8.dp))
            val r = results
            when {
                failed -> {}
                r == null -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text("  Identifying (offline)…", color = Muted)
                }
                r.isEmpty() -> Text(
                    "No match. Try getting closer so the animal or plant fills the frame, or pick a different type above.",
                    color = Muted, modifier = Modifier.padding(vertical = 16.dp)
                )
                else -> {
                    if (r.first().score < 0.3f) {
                        Text("Not very sure: pick the one that looks right.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    r.forEach { cand ->
                        CandidateRow(cand, owned = cand.species.id in store.speciesCaught, enabled = !saving) {
                            val photo = bitmap ?: return@CandidateRow
                            saving = true
                            scope.launch {
                                val c = withContext(Dispatchers.IO) { store.add(photo, cand) }
                                onCaught(c)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CandidateRow(cand: Candidate, owned: Boolean, enabled: Boolean, onCatch: () -> Unit) {
    val sp = cand.species
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(groupEmoji(sp.group), fontSize = 26.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                sp.common + (cand.variant?.let { " · $it" } ?: ""),
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(sp.sci, fontStyle = FontStyle.Italic, fontSize = 12.sp, color = Muted)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                RarityBadge(sp.rarity)
                Text("  ${(cand.score * 100).roundToInt()}% match" + if (owned) " · caught" else "", fontSize = 12.sp, color = Muted)
            }
        }
        Button(
            onClick = onCatch,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(containerColor = sp.rarity.color, contentColor = Color(0xFF111111)),
            shape = RoundedCornerShape(12.dp),
        ) { Text("Catch", fontWeight = FontWeight.Bold) }
    }
}

// ------------------------------------------------------------------ Card

@Composable
private fun CardScreen(
    c: Catch,
    fresh: Boolean,
    engine: Engine,
    store: CatchStore,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val sp = engine.db[c.speciesId]
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "") {
            IconButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete photo", tint = Muted)
            }
        }
        if (sp == null) {
            Centered { Text("Unknown species: ${c.speciesId}", color = Muted) }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (fresh) {
                val newSpecies = c.points > 0
                Text(
                    if (newSpecies) "New species!  +${c.points} points" else "Already in your Specidex: photo added",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (newSpecies) sp.rarity.color else MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                    color = if (newSpecies) Color(0xFF111111) else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
            }

            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(listOf(sp.rarity.color.copy(alpha = 0.22f), CardBg, CardBg))
                    )
                    .rarityBorder(sp.rarity, 3.dp, shape)
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(groupEmoji(sp.group), fontSize = 20.sp)
                    Spacer(Modifier.width(8.dp))
                    RarityBadge(sp.rarity)
                    Spacer(Modifier.weight(1f))
                    Text("★ ${sp.rarity.points}", color = sp.rarity.color, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                PhotoFile(
                    c.photo, 1280,
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                )
                Spacer(Modifier.height(12.dp))
                Text(sp.common, fontSize = 26.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                c.variant?.let { Text(it, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface) }
                Text(sp.sci, fontStyle = FontStyle.Italic, color = Muted)

                Spacer(Modifier.height(10.dp))
                val taxo = listOfNotNull(sp.cls, sp.order, sp.family).joinToString(" › ")
                if (taxo.isNotBlank()) InfoLine("Family tree", taxo)
                iucnName(sp.iucn)?.let { InfoLine("Conservation", it) }
                sp.occ?.let { InfoLine("Records worldwide", "%,d".format(it)) }

                Spacer(Modifier.height(10.dp))
                Text(sp.summary, color = MaterialTheme.colorScheme.onSurface, lineHeight = 21.sp)

                Spacer(Modifier.height(12.dp))
                val seen = store.sightings(sp.id)
                Text(
                    "Caught " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(c.time)) +
                        " · ${(c.confidence * 100).roundToInt()}% match" +
                        if (seen > 1) " · seen $seen times" else "",
                    fontSize = 12.sp, color = Muted,
                )
            }
            Text(
                "Summary from Wikipedia (CC BY-SA). Records and status from GBIF / IUCN.",
                fontSize = 10.sp, color = Muted, modifier = Modifier.padding(vertical = 12.dp)
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this photo?") },
            text = { Text("If it's your only photo of this species, it leaves your Specidex and you lose its points.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    store.delete(c)
                    onDeleted()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text("$label  ", fontSize = 13.sp, color = Muted)
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun TopRow(onBack: () -> Unit, title: String, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
        }
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.weight(1f))
        actions()
    }
}
