package com.infiniteloopinc.specidex

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper

/**
 * The "Field journal" sounds in assets/sounds: scan, charge, and one for each rarity.
 * One plays at a time; starting another or stopping fades the current one out. Use from the main thread.
 */
class Sounds(context: Context) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var current: Playing? = null

    private class Playing(val player: MediaPlayer, val volume: Float) {
        var released = false
        fun release() { if (!released) { released = true; runCatching { player.release() } } }
    }

    fun play(name: String, volume: Float = 1f, loop: Boolean = false, fromMs: Long = 0) {
        stop()
        if (!enabled(app)) return
        val player = load(app, "sounds/$name.mp3") ?: return
        val playing = Playing(player, volume)
        runCatching {
            player.setVolume(volume, volume)
            player.isLooping = loop
            player.setOnCompletionListener {
                playing.release()
                if (current === playing) current = null
            }
            if (fromMs > 0) player.seekTo(fromMs, MediaPlayer.SEEK_CLOSEST)
            player.start()
            current = playing
        }.onFailure { playing.release() }
    }

    /** Fades out over [fadeMs] and frees the player. */
    fun stop(fadeMs: Long = 150) {
        val p = current ?: return
        current = null
        for (i in 1..FADE_STEPS) {
            handler.postDelayed({
                if (p.released) return@postDelayed
                if (i == FADE_STEPS) p.release()
                else runCatching { val v = p.volume * (1f - i.toFloat() / FADE_STEPS); p.player.setVolume(v, v) }
            }, fadeMs * i / FADE_STEPS)
        }
    }

    companion object {
        /** How long the charge-up runs before its last, loudest note. */
        const val CHARGE_MS = 1300L
        private const val FADE_STEPS = 8

        private fun prefs(context: Context) = context.getSharedPreferences("specidex", Context.MODE_PRIVATE)
        fun enabled(context: Context) = prefs(context).getBoolean("sounds", true)
        fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean("sounds", on).apply()

        /** A ready-to-start player for a sound inside the app, or null if it can't be played. */
        fun load(context: Context, asset: String): MediaPlayer? {
            val player = MediaPlayer()
            return runCatching {
                player.setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                )
                context.assets.openFd(asset).use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                player.prepare()
                player
            }.onFailure { player.release() }.getOrNull()
        }
    }
}
