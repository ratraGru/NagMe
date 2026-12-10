package com.gru.nagme.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.gru.nagme.data.SettingsPrefs
import com.gru.nagme.domain.NagLevel

/**
 * Suara karakter: klip pendek rekaman sendiri (res/raw), bukan suara membaca teks.
 * Nama file: voice_l1 .. voice_l6 (per level), boleh tambah varian voice_l1_b, voice_l1_c, ...
 * dan dipilih acak. Level tanpa klip = diam. Dipakai dari main thread.
 */
class VoiceManager(context: Context, private val settings: SettingsPrefs) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var current: (() -> Unit)? = null

    /** [clipName] (mis. "voice_selesai") menggantikan klip level. [text] tidak dibaca; hanya [level] yang menentukan klip. [onDone] dipanggil (main thread) setelah selesai. */
    @Suppress("UNUSED_PARAMETER")
    fun speak(text: String, level: NagLevel, onDone: () -> Unit, clipName: String? = null) {
        release()
        if (settings.volume == 0) { onDone(); return }
        val clips = if (clipName != null) clipsNamed(clipName) else clipsFor(level)
        if (clips.isEmpty()) { onDone(); return }
        current = onDone
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(if (settings.useAlarmStream) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val mp = MediaPlayer.create(appContext, clips.random(), attrs, AudioManager.AUDIO_SESSION_ID_GENERATE)
            if (mp == null) { finish(); return }
            player = mp
            val v = volumeFor(level)
            mp.setVolume(v, v)
            mp.setOnCompletionListener { handler.post { release(); finish() } }
            mp.setOnErrorListener { _, _, _ -> handler.post { release(); finish() }; true }
            mp.start()
        } catch (t: Throwable) {
            Log.e(TAG, "Klip suara gagal diputar", t)
            release()
            finish()
        }
    }

    private fun clipsNamed(base: String): List<Int> {
        val res = appContext.resources
        val out = ArrayList<Int>()
        for (suffix in listOf("") + ('b'..'h').map { "_$it" }) {
            val id = res.getIdentifier(base + suffix, "raw", appContext.packageName)
            if (id != 0) out.add(id)
        }
        return out
    }

    private fun clipsFor(level: NagLevel): List<Int> {
        if (level == NagLevel.DORMANT) return emptyList()
        val res = appContext.resources
        val pkg = appContext.packageName
        val out = ArrayList<Int>()
        for (suffix in listOf("") + ('b'..'h').map { "_$it" }) {
            val id = res.getIdentifier("voice_l${level.value}$suffix", "raw", pkg)
            if (id != 0) out.add(id)
        }
        return out
    }

    private fun finish() {
        val cb = current
        current = null
        cb?.invoke()
    }

    private fun release() {
        try { player?.release() } catch (_: Throwable) {}
        player = null
    }

    private fun volumeFor(level: NagLevel): Float {
        val factor = when (level) {
            NagLevel.DORMANT, NagLevel.CALM -> 0.7f
            NagLevel.WORRIED -> 0.78f
            NagLevel.STRESSED -> 0.86f
            NagLevel.PANIC -> 0.93f
            NagLevel.CRITICAL -> 1.0f   // L5 paling kencang (Bagian 5.3)
            NagLevel.OVERDUE -> 0.7f
        }
        return (settings.volume / 100f * factor).coerceIn(0f, 1f)
    }

    fun stop() {
        release()
    }

    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        current = null
        release()
    }

    private companion object {
        const val TAG = "VoiceManager"
    }
}
