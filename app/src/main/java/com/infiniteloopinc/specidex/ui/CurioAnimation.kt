package com.infiniteloopinc.specidex.ui

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.infiniteloopinc.specidex.CardBacks
import kotlinx.coroutines.delay

private const val DIR = "curio"
private const val REVEAL_MS = 20_600L // when the card appears, in the sound and in the page
private const val END_MS = 26_500L

/**
 * The Secret catch animation, full screen: assets/curio/index.html draws it and secret.mp3 plays along.
 * Everything is inside the app, so it works offline. [onDone] is called once, when it ends or is skipped.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CurioAnimation(curio: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val currentOnDone by rememberUpdatedState(onDone)
    var closed by remember { mutableStateOf(false) }
    val finish = { if (!closed) { closed = true; currentOnDone() } }

    var pageReady by remember { mutableStateOf(false) }
    var revealed by remember { mutableStateOf(false) }
    val player = remember { soundPlayer(context) }
    // Null on the rare phone without a working WebView: the reveal then goes straight to the card.
    val page = remember {
        runCatching {
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setBackgroundColor(android.graphics.Color.BLACK)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                settings.javaScriptEnabled = true // our own page, nothing from the internet
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) { pageReady = true }
                }
            }
        }.getOrNull()
    }

    LaunchedEffect(pageReady) {
        if (page == null) { finish(); return@LaunchedEffect }
        if (!pageReady) {
            delay(6_000) // never leave the player stuck on a black screen
            finish()
            return@LaunchedEffect
        }
        runCatching { player?.start() }
        page.evaluateJavascript("start()", null)
        delay(REVEAL_MS)
        revealed = true
        revealHaptic(context, RevealTier.SECRET)
        delay(END_MS - REVEAL_MS)
        finish()
    }
    // Leaving the app stops the sound and moves on to the card.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) finish() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { player?.release() }
            runCatching { page?.destroy() }
        }
    }

    Dialog(
        onDismissRequest = finish,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.apply {
                setDimAmount(1f) // black behind the status and navigation bars too
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (page != null) {
                AndroidView(
                    factory = {
                        page.also { web ->
                            // Load once it has a size: the page lays itself out from the screen's shape.
                            web.doOnLayout { web.loadUrl("file:///android_asset/$DIR/index.html#$curio,${CardBacks.selected(context).key}") }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // Over the page, so taps reach the app. Once the card is out, a tap anywhere continues.
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                ) { if (revealed) finish() }
            )
            TextButton(
                onClick = finish,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp),
            ) { Text(if (revealed) "Continue" else "Skip", color = Color(0xFF8DFF9E).copy(alpha = if (revealed) 1f else 0.55f), fontSize = 14.sp) }
        }
    }
}

private fun soundPlayer(context: Context): MediaPlayer? = runCatching {
    MediaPlayer().apply {
        setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        )
        context.assets.openFd("$DIR/secret.mp3").use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        prepare()
    }
}.getOrNull()
