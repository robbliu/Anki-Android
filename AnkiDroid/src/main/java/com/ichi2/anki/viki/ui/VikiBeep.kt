package com.ichi2.anki.viki.ui

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager

/**
 * 答对/答错的短音效。
 * 跟「音效开关」（viki_sound_enabled）走：关掉就不响；用户主动点喇叭不受这个开关限制。
 */
object VikiBeep {
    private const val SOUND_KEY = "viki_sound_enabled"

    fun play(
        ctx: Context,
        ok: Boolean,
    ) {
        if (!enabled(ctx)) return
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tone.startTone(if (ok) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 120)
            // 播完释放，避免占着音频通道
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { tone.release() } }, 300)
        }
    }

    private fun enabled(ctx: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean(SOUND_KEY, true)
}
