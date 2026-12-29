@file:OptIn(ExperimentalMaterial3Api::class)

package com.infiniteloopinc.specidex.ui

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.draw.alpha
import java.util.Locale
import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.filled.Menu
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
import androidx.compose.runtime.key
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import com.infiniteloopinc.specidex.Candidate
import com.infiniteloopinc.specidex.Catch
import com.infiniteloopinc.specidex.CatchStore
import com.infiniteloopinc.specidex.Classifier
import com.infiniteloopinc.specidex.Danger
import com.infiniteloopinc.specidex.Dangers
import com.infiniteloopinc.specidex.DragonEgg
import com.infiniteloopinc.specidex.Lookalike
import com.infiniteloopinc.specidex.Images
import com.infiniteloopinc.specidex.Identification
import com.infiniteloopinc.specidex.PendingPhoto
import com.infiniteloopinc.specidex.SpeciesDb
import com.infiniteloopinc.specidex.Rarity
import com.infiniteloopinc.specidex.Secrets
import com.infiniteloopinc.specidex.Sounds
import com.infiniteloopinc.specidex.Species
import com.infiniteloopinc.specidex.Tracking
import com.infiniteloopinc.specidex.View
import com.infiniteloopinc.specidex.CardBacks
import com.infiniteloopinc.specidex.CatchStats
import com.infiniteloopinc.specidex.emojiOf
import com.infiniteloopinc.specidex.kindOf
import com.infiniteloopinc.specidex.iucnName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

class Engine(val db: SpeciesDb, val classifier: Classifier, val dangers: Dangers)

private sealed interface Screen {
    data object Home : Screen
    /** [second] is another photo of the same subject, taken to help with a hard one. */
    data class Identify(val uri: Uri, val second: Uri? = null) : Screen
    data class Card(val catchId: String, val fresh: Boolean, val trackedDown: Boolean = false) : Screen
    data object Unidentified : Screen
    data class Pending(val id: String) : Screen
    data class Preview(val speciesId: String, val from: Screen = Screen.Home) : Screen
    data object SecretsList : Screen
    data object Backs : Screen
    data object LookFor : Screen
    data object Explorer : Screen
    data object Achievements : Screen
    data class Tips(val firstTime: Boolean) : Screen
}

@Composable
fun SpecidexApp() {
    val context = LocalContext.current
    val store = remember { CatchStore(context) }
    val tracking = remember { Tracking(context) }
    val engine by produceState<Engine?>(null) {
        val db = withContext(Dispatchers.Default) { SpeciesDb.load(context) }
        store.updatePoints(db) // before anything can be caught
        value = withContext(Dispatchers.Default) { Engine(db, Classifier(context, db), Dangers.load(context) { db.species.values }) }
    }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var pendingUri by rememberSaveable { mutableStateOf<String?>(null) }
    var firstUri by rememberSaveable { mutableStateOf<String?>(null) } // set while taking a second photo

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pendingUri
        val first = firstUri
        if (ok && u != null) screen = if (first == null) Screen.Identify(Uri.parse(u)) else Screen.Identify(Uri.parse(first), Uri.parse(u))
    }
    val takePhoto = { first: Uri? ->
        firstUri = first?.toString()
        val f = File(context.cacheDir, "captures/${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
        val u = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        pendingUri = u.toString()
        try {
            takePicture.launch(u)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show()
        }
    }
    val openCamera = { takePhoto(null) }

    // Before the very first catch, show how to take a good photo.
    val startCatch: () -> Unit = {
        val seen = PhotoTips.seen(context)
        if (!seen) screen = Screen.Tips(firstTime = true)
        if (seen) openCamera()
    }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (val cur = screen) { is Screen.Pending -> Screen.Unidentified; is Screen.Preview -> cur.from; else -> Screen.Home }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .safeDrawingPadding()
    ) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(
                store, engine, tracking, startCatch,
                onUnidentified = { screen = Screen.Unidentified },
                onPreview = { screen = Screen.Preview(it) },
                onSecrets = { screen = Screen.SecretsList },
                onBacks = { screen = Screen.Backs },
                onLookFor = { screen = Screen.LookFor },
                onExplorer = { screen = Screen.Explorer },
                onAchievements = { screen = Screen.Achievements },
                onTips = { screen = Screen.Tips(firstTime = false) },
            ) { screen = Screen.Card(it.id, false) }
            is Screen.Tips -> PhotoTipsScreen(s.firstTime, onBack = { screen = Screen.Home }, onCamera = { screen = Screen.Home; openCamera() })
            Screen.LookFor -> LookForScreen(store, engine, tracking, onBack = { screen = Screen.Home }) { screen = Screen.Preview(it, Screen.LookFor) }
            Screen.Explorer -> {
                val db = engine?.db
                val stats = remember(store.catches, db) { db?.let { CatchStats(store.catches, it) } }
                ExplorerScreen(stats, onBack = { screen = Screen.Home }, onSaved = { screen = Screen.Home })
            }
            Screen.Achievements -> {
                val db = engine?.db
                val stats = remember(store.catches, db) { db?.let { CatchStats(store.catches, it) } }
                AchievementsScreen(stats, onBack = { screen = Screen.Home })
            }
            Screen.Backs -> {
                val db = engine?.db
                val stats = remember(store.catches, db) { db?.let { CatchStats(store.catches, it) } }
                CardBacksScreen(stats, onBack = { screen = Screen.Home })
            }
            Screen.SecretsList -> SecretsScreen(store, onBack = { screen = Screen.Home }) { screen = Screen.Card(it.id, false) }
            is Screen.Preview -> {
                val e = engine
                val sp = e?.db?.get(s.speciesId)
                if (e == null || sp == null) LaunchedEffect(Unit) { screen = Screen.Home }
                else PreviewScreen(sp, e, tracking, onBack = { screen = s.from })
            }
            Screen.Unidentified -> UnidentifiedScreen(
                store,
                onBack = { screen = Screen.Home },
                onOpen = { screen = Screen.Pending(it.id) },
            )
            is Screen.Pending -> {
                val p = store.pending.firstOrNull { it.id == s.id }
                if (p == null) {
                    LaunchedEffect(Unit) { screen = Screen.Unidentified }
                } else {
                    PendingScreen(
                        p, engine, store,
                        onBack = { screen = Screen.Unidentified },
                        onCaught = { screen = Screen.Card(it.id, true, tracking.remove(it.speciesId)) },
                    )
                }
            }
            is Screen.Identify -> key(s.uri) { IdentifyScreen( // a new photo starts afresh
                uri = s.uri,
                secondUri = s.second,
                engine = engine,
                store = store,
                onBack = { screen = Screen.Home },
                onRetake = openCamera,
                onSecond = { takePhoto(s.uri) },
                onTips = { screen = Screen.Tips(firstTime = false) },
                onCaught = { screen = Screen.Card(it.id, true, tracking.remove(it.speciesId)) },
            ) }
            is Screen.Card -> {
                val c = store.catches.firstOrNull { it.id == s.catchId }
                val e = engine
                if (c == null || e == null) {
                    LaunchedEffect(Unit) { screen = Screen.Home }
                } else {
                    CardScreen(
                        c, s.fresh, s.trackedDown, e, store,
                        onBack = { screen = Screen.Home },
                        onDeleted = { screen = Screen.Home },
                        onOpen = { screen = Screen.Card(it.id, false) },
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Home / collection

private enum class GroupFilter(val label: String, val emoji: String, val groups: Set<String>?) {
    ALL("All", "✨", null),
    BUGS("Bugs & spiders", "🐞", setOf("insect", "arachnid")),
    BIRDS("Birds", "🐦", setOf("bird")),
    PLANTS("Plants", "🌿", setOf("plant")),
    FUNGI("Fungi", "🍄", setOf("fungus")),
    ANIMALS("Other animals", "🦊", setOf("mammal", "reptile", "amphibian", "fish", "crustacean", "mollusc", "other")),
}

/** Flag emoji for an ISO country code, e.g. "PT" -> 🇵🇹. */
private fun flag(code: String): String =
    code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

@Suppress("DEPRECATION")
private fun countryName(code: String): String = Locale("", code).displayCountry.ifBlank { code }

@Composable
private fun HomeScreen(
    store: CatchStore,
    engine: Engine?,
    tracking: Tracking,
    onCamera: () -> Unit,
    onUnidentified: () -> Unit,
    onPreview: (String) -> Unit,
    onSecrets: () -> Unit,
    onBacks: () -> Unit,
    onLookFor: () -> Unit,
    onExplorer: () -> Unit,
    onAchievements: () -> Unit,
    onTips: () -> Unit,
    onOpen: (Catch) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("specidex", Context.MODE_PRIVATE) }
    var filter by remember {
        mutableStateOf(runCatching { GroupFilter.valueOf(prefs.getString("group", null) ?: "ALL") }.getOrDefault(GroupFilter.ALL))
    }
    var country by remember { mutableStateOf(prefs.getString("country", null)) }
    var groupMenu by remember { mutableStateOf(false) }
    var pickCountry by remember { mutableStateOf(false) }

    val db = engine?.db
    val best = remember(store.catches) { store.bestPerSpecies() }
    val caughtById = remember(best) { best.associateBy { it.speciesId } }
    val found = best.count { !it.speciesId.startsWith("taxon:") && !it.speciesId.startsWith(Secrets.PREFIX) } // exact species only
    val secretsFound = best.count { it.speciesId.startsWith(Secrets.PREFIX) }
    val catchableTotal = remember(db) { db?.species?.values?.count { Classifier.isSpecies(it) } ?: 0 }
    fun inGroup(sp: Species?) = filter.groups == null || (sp?.group ?: "other") in filter.groups!!

    // Worldwide: your catches. A country: every catchable species there, caught ones first.
    val countrySpecies = remember(db, country, filter) {
        val c = country
        if (db == null || c == null) null else db.byCountry[c].orEmpty().filter { inGroup(it) }
    }
    val dexItems: List<Pair<Species?, Catch?>> = remember(countrySpecies, best, filter, db) {
        countrySpecies?.sortedWith(
            compareBy<Species>({ it.id !in caughtById }, { it.rarity.ordinal }, { it.common })
        )?.map { it to caughtById[it.id] }
            ?: best.filterNot { it.speciesId.startsWith(Secrets.PREFIX) } // secrets live in their own section
                .map { db?.get(it.speciesId) to it }.filter { inGroup(it.first) }
    }
    // Species being tracked that aren't caught yet.
    val trackedSpecies = remember(db, tracking.ids, caughtById, filter) {
        if (db == null) emptyList() else tracking.ids.mapNotNull { db[it] }.filter { it.id !in caughtById && inGroup(it) }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Specidex", fontSize = 30.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = MaterialTheme.colorScheme.onBackground)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Your explorer") }, onClick = { menu = false; onExplorer() })
                        DropdownMenuItem(text = { Text("Achievements") }, onClick = { menu = false; onAchievements() })
                        DropdownMenuItem(text = { Text("Look for") }, onClick = { menu = false; onLookFor() })
                        DropdownMenuItem(text = { Text("Card backs") }, onClick = { menu = false; onBacks() })
                        DropdownMenuItem(text = { Text("Photo tips") }, onClick = { menu = false; onTips() })
                        var soundsOn by remember { mutableStateOf(Sounds.enabled(context)) }
                        DropdownMenuItem(
                            text = { Text(if (soundsOn) "Sounds: on" else "Sounds: off") },
                            onClick = { soundsOn = !soundsOn; Sounds.setEnabled(context, soundsOn) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Stat("$found", "species")
                Spacer(Modifier.width(24.dp))
                Stat("${store.totalPoints}", "points")
                Spacer(Modifier.width(24.dp))
                Stat("${store.catches.size}", "photos")
            }
            if (db != null && db.species.isNotEmpty()) {
                val (got, total, where) = if (countrySpecies != null) {
                    Triple(countrySpecies.count { it.id in caughtById }, countrySpecies.size, "in ${countryName(country!!)}")
                } else {
                    Triple(found, catchableTotal.coerceAtLeast(found), "worldwide")
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { if (total == 0) 0f else got.toFloat() / total },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Text(
                    "$got of $total " + (if (filter == GroupFilter.ALL) "species" else filter.label.lowercase()) + " found $where",
                    color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (secretsFound > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Rarity.SECRET.color.copy(alpha = 0.16f))
                        .clickable(onClick = onSecrets)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Cabinet of curiosities", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.weight(1f))
                    Text("$secretsFound of ${if (secretsFound == Secrets.all.size) "$secretsFound" else "?"} found  ›", color = Muted, fontSize = 13.sp)
                }
            }
            val stats = remember(store.catches, db) { db?.let { CatchStats(store.catches, it) } }
            LaunchedEffect(stats) { stats?.let { CardBacks.initSeen(context, it); DragonEgg.init(context, it) } }
            if (store.pending.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onUnidentified)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("❔  Unidentified", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.weight(1f))
                    Text("${store.pending.size} waiting  ›", color = Muted, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { groupMenu = true }, shape = RoundedCornerShape(12.dp)) {
                        Text("${filter.emoji}  ${filter.label}  ▾", maxLines = 1)
                    }
                    DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                        GroupFilter.entries.forEach { f ->
                            DropdownMenuItem(
                                text = { Text("${f.emoji}  ${f.label}", fontWeight = if (f == filter) FontWeight.Bold else null) },
                                onClick = {
                                    filter = f
                                    prefs.edit().putString("group", f.name).apply()
                                    groupMenu = false
                                },
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { pickCountry = true },
                    enabled = db != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        country?.let { "${flag(it)}  ${countryName(it)}" } ?: "🌍  Worldwide",
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Text("  ▾")
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                engine == null -> Centered { CircularProgressIndicator(); Text("Opening field guide…", color = Muted, modifier = Modifier.padding(top = 12.dp)) }
                engine.db.species.isEmpty() -> Centered {
                    Text("Species data is missing from this build.", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                }
                dexItems.isEmpty() && trackedSpecies.isEmpty() -> Centered {
                    Text("🔍", fontSize = 48.sp)
                    Text(
                        when {
                            country != null -> "No species of this type recorded here."
                            best.isEmpty() -> "Take a photo of an animal, bug or plant\nto catch your first species."
                            else -> "Nothing in this group yet."
                        },
                        color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp)
                    )
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                    if (trackedSpecies.isNotEmpty()) {
                        item(key = "tracking", span = full) {
                            Shelf("🐾  Tracking", "${trackedSpecies.size}", trackedSpecies, tracking, onPreview)
                        }
                    }
                    if (trackedSpecies.isNotEmpty()) {
                        item(key = "dexheader", span = full) {
                            Text(
                                if (country != null) "All species in ${countryName(country!!)}" else "Your Specidex",
                                fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    if (dexItems.isEmpty()) {
                        item(key = "empty", span = full) {
                            Text(
                                if (best.isEmpty()) "Take a photo of an animal, bug or plant to catch your first species." else "Nothing in this group yet.",
                                color = Muted, fontSize = 13.sp,
                            )
                        }
                    }
                    items(dexItems, key = { (sp, c) -> c?.id ?: sp!!.id }) { (sp, c) ->
                        when {
                            c != null && sp != null -> MiniCard(c, sp.common, sp.rarity) { onOpen(c) }
                            sp != null -> LockedCard(sp, tracked = sp.id in tracking) { onPreview(sp.id) }
                        }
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
        }
    }

    if (pickCountry && db != null) {
        CountryPicker(
            db = db,
            caught = caughtById.keys,
            onPick = { code ->
                country = code
                prefs.edit().putString("country", code).apply()
                pickCountry = false
            },
            onDismiss = { pickCountry = false },
        )
    }
}

@Composable
private fun CountryPicker(db: SpeciesDb, caught: Set<String>, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val countries = remember(db) {
        db.byCountry.entries
            .filter { it.value.size >= 20 } // skip places with almost no data
            .map { Triple(it.key, countryName(it.key), it.value) }
            .sortedBy { it.second }
    }
    val shown = countries.filter { query.isBlank() || it.second.contains(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Choose a country") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search countries") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (query.isBlank()) {
                        item(key = "world") { CountryRow("🌍", "Worldwide", "your catches") { onPick(null) } }
                    }
                    items(shown, key = { it.first }) { (code, name, list) ->
                        CountryRow(flag(code), name, "${list.count { it.id in caught }} / ${list.size}") { onPick(code) }
                    }
                }
            }
        },
    )
}

@Composable
private fun CountryRow(flag: String, name: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(flag, fontSize = 20.sp)
        Spacer(Modifier.width(10.dp))
        Text(name, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
        Text(detail, fontSize = 12.sp, color = Muted)
    }
}

/** Easy targets: the most-recorded species you haven't caught, in the chosen country (or worldwide) and group. */
@Composable
private fun LookForScreen(store: CatchStore, engine: Engine?, tracking: Tracking, onBack: () -> Unit, onPreview: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("specidex", Context.MODE_PRIVATE) }
    val country = remember { prefs.getString("country", null) }
    val filter = remember { runCatching { GroupFilter.valueOf(prefs.getString("group", null) ?: "ALL") }.getOrDefault(GroupFilter.ALL) }
    val db = engine?.db
    val caught = remember(store.catches) { store.speciesCaught }
    val list = remember(db, caught) {
        if (db == null) emptyList() else {
            val pool = country?.let { db.byCountry[it].orEmpty() } ?: db.species.values
            pool.asSequence()
                .filter { Classifier.isSpecies(it) && it.rarity != Rarity.SECRET && it.id !in caught }
                .filter { filter.groups == null || it.group in filter.groups }
                .sortedByDescending { it.occ ?: 0L }
                .take(30).toList()
        }
    }
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "Look for")
        Text(
            "The most commonly recorded " + (if (filter == GroupFilter.ALL) "species" else filter.label.lowercase()) +
                " you haven't caught yet, " + (country?.let { "in ${countryName(it)}" } ?: "worldwide") +
                ". Change the country or group on the home screen.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (list.isEmpty()) {
            Centered { Text(if (db == null) "Opening field guide…" else "You've caught them all here!", color = Muted) }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list, key = { it.id }) { sp -> LockedCard(sp, tracked = sp.id in tracking) { onPreview(sp.id) } }
            }
        }
    }
}

/** A titled, sideways-scrolling row of species you haven't caught. */
@Composable
private fun Shelf(title: String, detail: String, list: List<Species>, tracking: Tracking, onPreview: (String) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.width(8.dp))
            Text(detail, fontSize = 12.sp, color = Muted)
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { sp ->
                LockedCard(sp, Modifier.width(104.dp), tracked = sp.id in tracking) { onPreview(sp.id) }
            }
        }
    }
}

/** A species you haven't caught yet: name and rarity, no photo. */
@Composable
private fun LockedCard(sp: Species, modifier: Modifier = Modifier, tracked: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .background(CardBg.copy(alpha = 0.55f))
            .border(1.dp, sp.rarity.color.copy(alpha = 0.45f), shape)
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).background(Color(0xFF162024)),
            contentAlignment = Alignment.Center,
        ) {
            Text(emojiOf(sp), fontSize = 34.sp, modifier = Modifier.alpha(0.3f))
            if (tracked) Text("🐾", fontSize = 14.sp, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Text(
            sp.common,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = Muted,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
        Box(Modifier.fillMaxWidth().height(3.dp).background(sp.rarity.color.copy(alpha = 0.45f)))
    }
}

/** Info for a species you haven't caught yet. */
@Composable
private fun PreviewScreen(sp: Species, engine: Engine, tracking: Tracking, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "Not caught yet")
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(CardBg)
                    .border(2.dp, sp.rarity.color.copy(alpha = 0.6f), shape)
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RarityBadge(sp.rarity)
                    Spacer(Modifier.weight(1f))
                    Text(if (sp.rarity == Rarity.SECRET) "Shiny · Curio" else "★ ${sp.rarity.points}", color = sp.rarity.color, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1.6f).clip(RoundedCornerShape(14.dp)).background(Color(0xFF162024)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(emojiOf(sp), fontSize = 64.sp, modifier = Modifier.alpha(0.35f))
                }
                val danger = remember(sp.id) { engine.dangers.of(sp) }
                if (sp.rarity != Rarity.SECRET) CardDangerStrip(danger)
                Spacer(Modifier.height(12.dp))
                Text(sp.common, fontSize = 26.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                Text(sp.sci, fontStyle = FontStyle.Italic, color = Muted)
                kindLine(sp)?.let { Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp)) }
                Spacer(Modifier.height(10.dp))
                iucnName(sp.iucn)?.let { InfoLine("Conservation", it) }
                if (sp.countries.isNotEmpty()) InfoLine("Seen in", "${sp.countries.size} countries")
                if (sp.rarity != Rarity.SECRET) SafetyPanel(sp, danger, caught = false)
                FunFactBox(engine.db, sp)
                Spacer(Modifier.height(10.dp))
                Text(sp.summary, color = MaterialTheme.colorScheme.onSurface, lineHeight = 21.sp)
            }
            Spacer(Modifier.height(12.dp))
            val tracked = sp.id in tracking
            val onToggle = {
                if (!tracking.toggle(sp.id)) {
                    Toast.makeText(context, "You can track up to ${Tracking.MAX} species", Toast.LENGTH_SHORT).show()
                }
            }
            if (tracked) {
                OutlinedButton(onClick = onToggle, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text("🐾  Tracking · tap to stop")
                }
            } else {
                Button(onClick = onToggle, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text("🐾  Track this species", fontWeight = FontWeight.Bold)
                }
            }
            Text(
                if (tracked) "It's on your home screen under Tracking until you catch it."
                else "Take a photo of one to add it to your Specidex. Track it to keep it on your home screen.",
                fontSize = 13.sp, color = Muted, modifier = Modifier.padding(vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun FunFactBox(db: SpeciesDb, sp: Species) {
    db.funFact(sp)?.let { (fact, wholeFamily) ->
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f))
                .padding(12.dp)
        ) {
            Text(
                if (wholeFamily) "💡  Fun fact about the ${sp.family} family" else "💡  Fun fact",
                fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary,
            )
            Spacer(Modifier.height(4.dp))
            Text(fact, color = MaterialTheme.colorScheme.onSurface, lineHeight = 21.sp)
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

/** Country used as an identification hint: only the one picked in the country menu. Worldwide means no hint. */
@Suppress("UNUSED_PARAMETER")
private fun hintCountry(context: Context, db: SpeciesDb): String? =
    context.getSharedPreferences("specidex", Context.MODE_PRIVATE).getString("country", null)
        ?.takeIf { db.byCountry.containsKey(it) }

// ------------------------------------------------------------------ Secrets

@Composable
private fun SecretsScreen(store: CatchStore, onBack: () -> Unit, onOpen: (Catch) -> Unit) {
    val caught = remember(store.catches) {
        store.bestPerSpecies().filter { it.speciesId.startsWith(Secrets.PREFIX) }.associateBy { it.speciesId }
    }
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "Cabinet of curiosities")
        Text(
            "Curios are secret catches. " + if (caught.size == Secrets.all.size) "You found all ${caught.size}!" else "You've found ${caught.size} of ?",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // the curios found so far, then one mystery card: how many there are stays a secret
            val found = Secrets.all.filter { Secrets.PREFIX + it.key in caught }
            items(found + listOfNotNull(Secrets.all.firstOrNull { it !in found }), key = { it.key }) { s ->
                val c = caught[Secrets.PREFIX + s.key]
                if (c != null) {
                    MiniCard(c, s.name, Rarity.SECRET) { onOpen(c) }
                } else {
                    val shape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier
                            .clip(shape)
                            .background(CardBg.copy(alpha = 0.55f))
                            .border(1.dp, Rarity.SECRET.color.copy(alpha = 0.35f), shape)
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                            Text("?", fontSize = 40.sp, fontWeight = FontWeight.Black, color = Rarity.SECRET.color.copy(alpha = 0.4f))
                        }
                        Text("???", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                        Box(Modifier.fillMaxWidth().height(3.dp).background(Rarity.SECRET.color.copy(alpha = 0.35f)))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Identify

@Composable
private fun IdentifyScreen(
    uri: Uri,
    secondUri: Uri?,
    engine: Engine?,
    store: CatchStore,
    onBack: () -> Unit,
    onRetake: () -> Unit,
    onSecond: () -> Unit,
    onTips: () -> Unit,
    onCaught: (Catch) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Identification?>(null) }
    var saving by remember { mutableStateOf(false) }
    var kept by remember { mutableStateOf<PendingPhoto?>(null) } // saved to Unidentified, until it's caught after all
    var second by remember { mutableStateOf<Bitmap?>(null) }
    var box by remember { mutableStateOf<RectF?>(null) }
    var marking by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    // Scan -> charge-up -> reveal. The scan animation runs while the model works (at least MIN_SCAN_MS).
    var phase by remember { mutableIntStateOf(0) } // 0 scan, 1 charge, 2 reveal
    var minScanDone by remember { mutableStateOf(false) }
    var skipped by remember { mutableStateOf(false) }
    var line by remember { mutableIntStateOf(0) }
    val noAnimations = remember { animationsOff(context) }
    val r = result
    val tier = remember(r) {
        r?.candidate?.let { RevealTier.of(it.species.rarity, r.exact, it.species.id in store.speciesCaught) }
    }

    // Photos the app can't identify are kept so a future version can rescan them.
    LaunchedEffect(result) {
        val res = result
        val b = bitmap
        if (res != null && res.candidate == null && b != null && kept == null) {
            kept = withContext(Dispatchers.IO) { store.addPending(b) }
        }
    }
    /** Scans again, now that a box or a second photo can help. */
    fun scanAgain() {
        result = null
        phase = 0
        minScanDone = false
        skipped = false
        attempt++
    }
    LaunchedEffect(secondUri) {
        val u = secondUri ?: return@LaunchedEffect
        val b = withContext(Dispatchers.IO) { runCatching { Images.load(context, u) }.getOrNull() } ?: return@LaunchedEffect
        second = b
        scanAgain()
    }
    LaunchedEffect(uri) {
        val b = withContext(Dispatchers.IO) { runCatching { Images.load(context, uri) }.getOrNull() }
        if (b == null) failed = true else bitmap = b
    }
    LaunchedEffect(bitmap, engine, attempt) {
        val b = bitmap ?: return@LaunchedEffect
        val e = engine ?: return@LaunchedEffect
        val country = hintCountry(context, e.db)
        val views = listOfNotNull(View(b, box), second?.let { View(it) })
        result = withContext(Dispatchers.Default) { e.classifier.identify(views, country) }
    }
    LaunchedEffect(attempt) { delay(MIN_SCAN_MS); minScanDone = true }
    LaunchedEffect(phase) { while (phase == 0) { delay(750); line++ } }
    LaunchedEffect(r, minScanDone, skipped) {
        if (r == null || phase != 0 || !(minScanDone || skipped || noAnimations)) return@LaunchedEffect
        phase = if (r.candidate == null || noAnimations) 2 else 1
    }
    val sounds = remember { Sounds(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) sounds.stop() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            sounds.stop(600) // catching quickly lets the fanfare trail off
        }
    }
    LaunchedEffect(failed) { if (failed) sounds.stop() }
    LaunchedEffect(phase) {
        val t = tier
        if (phase == 0 && !noAnimations) sounds.play("scan", loop = true)
        if (phase == 1 && (t == RevealTier.SECRET || t == RevealTier.QUIET)) sounds.stop() // a secret has its own sound
        if (phase == 1 && t != null && t != RevealTier.SECRET) { // a secret's own animation moves on when it ends
            if (t != RevealTier.QUIET) {
                // the charge-up ends exactly when the card turns over, however long this rarity charges
                val lead = t.chargeMs - Sounds.CHARGE_MS
                if (lead > 0) delay(lead)
                sounds.play("charge", fromMs = -lead)
                delay(minOf(t.chargeMs, Sounds.CHARGE_MS))
            } else delay(t.chargeMs)
            if (phase == 1) phase = 2
        }
        if (phase == 2) when (t) {
            null -> sounds.stop()
            RevealTier.QUIET -> sounds.play("common", volume = 0.5f) // a repeat or a group-level answer
            RevealTier.SECRET -> Unit
            else -> sounds.play(t.name.lowercase())
        }
        if (phase == 2 && t != null && (t != RevealTier.SECRET || noAnimations)) revealHaptic(context, t)
    }
    val tapToSkip = Modifier.clickable(
        enabled = phase < 2,
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
    ) { if (phase == 0) skipped = true else if (phase == 1 && tier != RevealTier.SECRET) phase = 2 }

    val toMark = bitmap
    if (marking && toMark != null) {
        BackHandler { marking = false }
        MarkBox(toMark, box, onCancel = { marking = false }) {
            box = it
            marking = false
            scanAgain()
        }
        return
    }
    val help = @Composable { quiet: Boolean ->
        HelpButtons(quiet, marked = box != null, two = second != null, onMark = { marking = true }, onSecond = onSecond)
    }

    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "Identify")
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).then(tapToSkip)
        ) {
            val cand = r?.candidate
            when {
                failed -> {
                    Text("Couldn't open that photo.", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(16.dp))
                    RetakeButton(onRetake)
                }
                phase == 0 -> ScanStage(bitmap, SCAN_LINES[line % SCAN_LINES.size])
                phase == 1 && cand != null && tier == RevealTier.SECRET ->
                    CurioAnimation(cand.species.id.removePrefix(Secrets.PREFIX)) { phase = 2 }
                phase == 1 && cand != null && tier != null -> ChargeStage(tier, cand.species.rarity.color)
                r == null -> ScanStage(bitmap, SCAN_LINES[line % SCAN_LINES.size])
                cand == null -> {
                    bitmap?.let {
                        Image(
                            it.asImageBitmap(), null,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("🤔  Not sure what this is", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        "Don't touch or eat it. Mark where it is, add a photo from another angle, or zoom in and start over.",
                        color = Muted, modifier = Modifier.padding(vertical = 8.dp)
                    )
                    remember(r) { dangerOf(engine, r).second }?.let { LookalikeWarning(it); Spacer(Modifier.height(10.dp)) }
                    help(false)
                    if (kept != null) {
                        Text(
                            "❔ Saved to Unidentified. After an app update you can open it there and tap Rescan.",
                            color = MaterialTheme.colorScheme.onBackground, fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                    RetakeButton(onRetake)
                    TextButton(onClick = onTips, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("See photo tips") }
                }
                else -> {
                    if (r.secret != null) {
                        Text(
                            "Secret catch!",
                            fontSize = 22.sp, fontWeight = FontWeight.Black, color = Rarity.SECRET.color,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    val (danger, lookalike) = remember(r) { dangerOf(engine, r) }
                    val card = @Composable {
                        ResultCard(cand, r.exact, owned = cand.species.id in store.speciesCaught, enabled = !saving, danger = danger, lookalike = lookalike, photo = bitmap) {
                            val photo = bitmap ?: return@ResultCard
                            saving = true
                            scope.launch {
                                val c = withContext(Dispatchers.IO) { store.add(photo, cand) }
                                kept?.let { store.deletePending(it) }
                                onCaught(c)
                            }
                        }
                    }
                    if (noAnimations || tier == null) card() else RevealStage(if (tier == RevealTier.SECRET) RevealTier.QUIET else tier, cand.species.rarity.color, card)
                    if (!r.exact) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Couldn't tell the exact species. Marking it, a second photo or zooming in can catch it properly.",
                            color = Muted, fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        help(false)
                        RetakeButton(onRetake)
                        TextButton(
                            onClick = {
                                val photo = bitmap ?: return@TextButton
                                saving = true
                                scope.launch {
                                    if (kept == null) withContext(Dispatchers.IO) { store.addPending(photo) }
                                    onBack()
                                }
                            },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Keep it in Unidentified instead") }
                    }
                    if (r.exact && r.secret == null) help(true)
                    r.country?.takeIf { r.secret == null }?.let { code ->
                        Text(
                            "Country hint: ${flag(code)} ${countryName(code)}. Change it with the country menu on the home screen.",
                            fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Ways to help with a photo. [quiet] keeps them small, below an answer the app is sure of. */
@Composable
private fun HelpButtons(quiet: Boolean, marked: Boolean, two: Boolean, onMark: () -> Unit, onSecond: () -> Unit) {
    val mark = if (marked) "Change the box" else "Mark it in the photo"
    val add = if (two) "Replace the second photo" else "Add a second photo"
    if (quiet) {
        Text("Not right?", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onMark) { Text(mark) }
            TextButton(onClick = onSecond) { Text(add) }
        }
        return
    }
    Button(onClick = onMark, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(mark, fontWeight = FontWeight.Bold) }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = onSecond, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(add) }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun RetakeButton(onRetake: () -> Unit) {
    OutlinedButton(onClick = onRetake, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
        Text("Start over with a new photo")
    }
}

private fun dangerOf(engine: Engine?, r: Identification): Pair<Danger, Lookalike?> {
    val dangers = engine?.dangers ?: return Danger.UNKNOWN to null
    return (r.candidate?.let { dangers.of(it.species) } ?: Danger.UNKNOWN) to dangers.lookalike(r)
}

@Composable
private fun ResultCard(
    cand: Candidate,
    exact: Boolean,
    owned: Boolean,
    enabled: Boolean,
    danger: Danger,
    lookalike: Lookalike?,
    photo: Bitmap? = null,
    onCatch: () -> Unit,
) {
    val sp = cand.species
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(sp.rarity.color.copy(alpha = 0.22f), CardBg)))
            .rarityBorder(sp.rarity, if (sp.rarity.shiny) 3.dp else 2.dp, shape)
            .padding(16.dp),
    ) {
        if (photo != null) {
            Image(
                photo.asImageBitmap(), null,
                modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Crop,
            )
        }
        if (sp.rarity != Rarity.SECRET) DangerStrip(danger, lookalike, space = photo != null)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(emojiOf(sp), fontSize = 34.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    sp.common + (cand.variant?.let { " · $it" } ?: ""),
                    fontSize = 22.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface,
                )
                if (exact) Text(sp.sci, fontStyle = FontStyle.Italic, fontSize = 13.sp, color = Muted)
                kindLine(sp)?.let { Text(it, fontSize = 13.sp, color = Muted) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
            RarityBadge(sp.rarity)
            Text(
                "  ${(cand.score * 100).roundToInt()}% sure" + if (owned) " · already caught" else "",
                fontSize = 13.sp, color = Muted,
            )
        }
        lookalike?.let { LookalikeWarning(it) }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onCatch,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = sp.rarity.color, contentColor = Color(0xFF111111)),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(
                when {
                    owned -> "Add photo"
                    sp.rarity == Rarity.SECRET -> "Collect it!"
                    else -> "Catch it!"
                },
                fontSize = 17.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

// ------------------------------------------------------------------ Unidentified

@Composable
private fun UnidentifiedScreen(store: CatchStore, onBack: () -> Unit, onOpen: (PendingPhoto) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "Unidentified")
        Text(
            "Photos Specidex couldn't identify yet. After an app update, open one and tap Rescan.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (store.pending.isEmpty()) {
            Centered { Text("Nothing waiting.", color = Muted) }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(store.pending.sortedByDescending { it.time }, key = { it.id }) { p ->
                    PhotoFile(
                        p.thumb, 360,
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpen(p) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PendingScreen(
    p: PendingPhoto,
    engine: Engine?,
    store: CatchStore,
    onBack: () -> Unit,
    onCaught: (Catch) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Identification?>(null) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var box by remember { mutableStateOf<RectF?>(null) }
    var marking by remember { mutableStateOf(false) }

    val rescan: () -> Unit = {
        val e = engine
        if (e != null) {
            scanning = true
            scope.launch {
                val b = photo ?: withContext(Dispatchers.IO) { Images.decodeFile(p.photo, 1600) }
                photo = b
                result = if (b == null) Identification(null, false, emptyList())
                else withContext(Dispatchers.Default) { e.classifier.identify(listOf(View(b, box)), hintCountry(context, e.db)) }
                scanning = false
            }
        }
    }
    val mark: () -> Unit = {
        scope.launch {
            if (photo == null) photo = withContext(Dispatchers.IO) { Images.decodeFile(p.photo, 1600) }
            marking = photo != null
        }
    }
    val toMark = photo
    if (marking && toMark != null) {
        BackHandler { marking = false }
        MarkBox(toMark, box, onCancel = { marking = false }) {
            box = it
            marking = false
            rescan()
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        TopRow(onBack, "Unidentified") {
            IconButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete photo", tint = Muted)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            PhotoFile(
                p.photo, 1280,
                Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Fit,
            )
            Text(
                "Taken " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.time)),
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp),
            )
            val r = result
            val cand = r?.candidate
            when {
                scanning -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text("  Rescanning…", color = Muted)
                }
                r == null -> Button(
                    onClick = rescan,
                    enabled = engine != null,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("🔄  Rescan", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                cand == null -> {
                    Text(
                        "Still can't identify this one, so don't touch or eat it. Mark it in the photo to try again, or leave it here for a future update.",
                        color = Muted, modifier = Modifier.padding(vertical = 8.dp),
                    )
                    remember(r) { dangerOf(engine, r).second }?.let { LookalikeWarning(it) }
                }
                else -> {
                    val (danger, lookalike) = remember(r) { dangerOf(engine, r) }
                    ResultCard(cand, r.exact, owned = cand.species.id in store.speciesCaught, enabled = !scanning, danger = danger, lookalike = lookalike) {
                        val b = photo ?: return@ResultCard
                        scanning = true
                        scope.launch {
                            val c = withContext(Dispatchers.IO) { store.resolvePending(p, b, cand) }
                            onCaught(c)
                        }
                    }
                    if (!r.exact) {
                        Text(
                            "Only the group could be identified. You can catch it as that, or leave it here for a future update.",
                            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
            if (!scanning && engine != null && r?.secret == null) {
                OutlinedButton(
                    onClick = mark, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(50.dp),
                ) { Text(if (box == null) "Mark it in the photo" else "Change the box") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this photo?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    store.deletePending(p)
                    onBack()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

// ------------------------------------------------------------------ Card

@Composable
private fun CardScreen(
    c: Catch,
    fresh: Boolean,
    trackedDown: Boolean,
    engine: Engine,
    store: CatchStore,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
    onOpen: (Catch) -> Unit,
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
                val isSecret = sp.rarity == Rarity.SECRET
                val newSpecies = c.points > 0 || (isSecret && store.sightings(sp.id) == 1)
                Text(
                    when {
                        isSecret && newSpecies -> "Secret catch! A new curio for your cabinet"
                        trackedDown && newSpecies -> "🐾 Tracked down!  +${c.points} points"
                        newSpecies -> "New species!  +${c.points} points"
                        else -> "Already in your Specidex: photo added"
                    },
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
                val context = LocalContext.current
                val newBacks = remember(c.id) { CardBacks.newlyUnlocked(context, CatchStats(store.catches, engine.db)) }
                newBacks.forEach { back ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CardBackImage(back, Modifier.width(40.dp).height(56.dp).clip(RoundedCornerShape(6.dp)))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("New card back unlocked!", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                            Text("${back.name}: choose it in Card backs on the home screen.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                val stats = remember(c.id) { CatchStats(store.catches, engine.db) }
                val egg = remember(c.id) { DragonEgg.news(context, stats) }
                if (egg == DragonEgg.News.HATCHED) {
                    var hatching by remember(c.id) { mutableStateOf(false) }
                    LaunchedEffect(c.id) { kotlinx.coroutines.delay(1_800); hatching = true } // the card first
                    if (hatching) HatchAnimation { hatching = false }
                } else if (egg != null) {
                    EggNews(egg, stats.eggCracks)
                    Spacer(Modifier.height(12.dp))
                }
                if (!newSpecies) PhotoChoice(c, store)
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
                    Text(emojiOf(sp), fontSize = 20.sp)
                    Spacer(Modifier.width(8.dp))
                    RarityBadge(sp.rarity)
                    Spacer(Modifier.weight(1f))
                    Text(if (sp.rarity == Rarity.SECRET) "Shiny · Curio" else "★ ${sp.rarity.points}", color = sp.rarity.color, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                PhotoFile(
                    c.photo, 1280,
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                )
                val danger = remember(sp.id) { engine.dangers.of(sp) }
                if (sp.rarity != Rarity.SECRET) CardDangerStrip(danger)
                Spacer(Modifier.height(12.dp))
                Text(sp.common, fontSize = 26.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.onSurface)
                c.variant?.let { Text(it, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface) }
                Text(sp.sci, fontStyle = FontStyle.Italic, color = Muted)
                kindLine(sp)?.let { Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp)) }

                Spacer(Modifier.height(10.dp))
                val taxo = listOfNotNull(sp.cls, sp.order, sp.family).joinToString(" › ")
                if (taxo.isNotBlank()) InfoLine("Family tree", taxo)
                iucnName(sp.iucn)?.let { InfoLine("Conservation", it) }
                sp.occ?.let { InfoLine("Recorded sightings", "%,d".format(it)) }

                if (sp.rarity != Rarity.SECRET) SafetyPanel(sp, danger, caught = true)
                FunFactBox(engine.db, sp)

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
            if (sp.rarity == Rarity.SECRET) {
                var replay by remember { mutableStateOf(false) }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = { replay = true }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Replay the animation")
                }
                if (replay) CurioAnimation(sp.id.removePrefix(Secrets.PREFIX)) { replay = false }
            }
            if (!fresh) YourPhotos(c, store, onOpen)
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

/** After a repeat catch: keep the card's photo or use the new one. */
@Composable
private fun PhotoChoice(new: Catch, store: CatchStore) {
    val current = remember(store.catches) { store.cardPhoto(new.speciesId) }
    val old = remember { store.photosOf(new.speciesId).firstOrNull { it.cover && it.id != new.id } } ?: return
    val usingNew = current?.id == new.id
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp)
    ) {
        Text("Which photo goes on the card?", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(old to "Keep current", new to "Use new").forEach { (photo, label) ->
                val chosen = (photo.id == new.id) == usingNew
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .border(if (chosen) 3.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else Muted.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .clickable { store.setCover(photo) }
                ) {
                    PhotoFile(photo.thumb, 360, Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(
                        (if (chosen) "✓ " else "") + label,
                        fontSize = 13.sp, fontWeight = if (chosen) FontWeight.Bold else null,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(6.dp), textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Text("You keep both photos either way.", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(12.dp))
}

/** Every photo of this species, with a way to pick the one on the card. */
@Composable
private fun YourPhotos(open: Catch, store: CatchStore, onOpen: (Catch) -> Unit) {
    val photos = remember(store.catches) { store.photosOf(open.speciesId) }
    val cardId = remember(store.catches) { store.cardPhoto(open.speciesId)?.id }
    if (photos.size < 2) return
    Spacer(Modifier.height(14.dp))
    Text("Your photos (${photos.size})", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
    Spacer(Modifier.height(8.dp))
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, key = { it.id }) { p ->
            Box(
                Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(if (p.id == open.id) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                    .clickable { onOpen(p) }
            ) {
                PhotoFile(p.thumb, 360, Modifier.fillMaxSize())
                if (p.id == cardId) Text("★", fontSize = 13.sp, color = Color.White, modifier = Modifier.align(Alignment.TopEnd).background(Color(0x99000000), RoundedCornerShape(bottomStart = 8.dp)).padding(horizontal = 5.dp))
            }
        }
    }
    if (open.id != cardId) {
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { store.setCover(open) }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Text("★  Use this photo on the card")
        }
    } else {
        Text("★ = the photo on the card. Open another to swap.", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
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

/** e.g. "Moth · Noctuidae". */
private fun kindLine(sp: Species): String? {
    val kind = kindOf(sp) ?: return sp.family
    return if (sp.family != null) "$kind · ${sp.family}" else kind
}
