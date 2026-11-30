// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：小测里的英文发音。优先用带英文音色的系统 TTS，受设置页「音效」开关控制。
// 这台国行机默认引擎是百度（没有英文音色），所以按引擎列表逐个尝试，哪个能说英文就用哪个。
package com.ichi2.anki.viki.ui

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeech.OnInitListener
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.preference.PreferenceManager
import org.json.JSONObject
import java.util.Locale

private const val SOUND_KEY = "viki_sound_enabled"
private const val TAG = "VikiSpeech"

/** 依次尝试的引擎：小米语音（自带英文）→ 其他已装引擎 → 系统默认。null = 系统默认 */
private val ENGINES = listOf("com.xiaomi.mibrain.speech", "com.google.android.tts", null)
private val LOCALES = listOf(Locale.US, Locale.UK, Locale.ENGLISH)

class VikiSpeaker(
    context: Context,
) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private var engineIndex = -1

    init {
        bind(0)
    }

    private fun bind(index: Int) {
        engineIndex = index
        val engine = ENGINES.getOrNull(index)
        Log.i(TAG, "bind engine=${engine ?: "default"}")
        tts =
            TextToSpeech(
                appContext,
                OnInitListener { status ->
                    if (status != TextToSpeech.SUCCESS) {
                        Log.w(TAG, "init failed status=$status engine=${engine ?: "default"}")
                        nextEngine()
                        return@OnInitListener
                    }
                    val available = pickLocale()
                    if (available == null) {
                        Log.w(TAG, "no english locale on engine=${engine ?: "default"}")
                        nextEngine()
                        return@OnInitListener
                    }
                    ready = true
                    tts?.language = available
                    Log.i(TAG, "ready engine=${engine ?: "default"} locale=$available")
                    pending?.let { text ->
                        pending = null
                        speak(text)
                    }
                },
                engine,
            )
    }

    /** 返回该引擎可用的英文 locale，都没有就 null。 */
    private fun pickLocale(): Locale? {
        val engine = tts ?: return null
        return LOCALES.firstOrNull {
            runCatching { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }.getOrDefault(false)
        }
    }

    private fun nextEngine() {
        ready = false
        runCatching { tts?.shutdown() }
        tts = null
        if (engineIndex + 1 < ENGINES.size) {
            bind(engineIndex + 1)
        } else {
            Log.w(TAG, "all engines failed, stay silent")
        }
    }

      /** 音效关闭时不出声；引擎还没 ready 时先记下，ready 后再读。 */
    fun speak(text: String) {
        if (text.isBlank()) return
        if (!soundEnabled()) {
            Log.i(TAG, "sound disabled, skip '$text'")
            return
        }
        // 先播内置音频（统一神经音色、不依赖机型 TTS 引擎），没有再退回 TTS
        if (playBundled(text)) return
        val engine = tts
        if (engine == null || !ready) {
            pending = text
            Log.i(TAG, "not ready, pending '$text'")
            return
        }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "viki-${text.hashCode()}")
        Log.i(TAG, "speak '$text' result=$result")
    }

    /** 内置音频：manifest 里 word -> us/uk 资源路径；优先美音，缺失再英音。 */
    private val bundled: Map<String, Pair<String?, String?>> by lazy { loadManifest() }

    private var player: MediaPlayer? = null

    private fun loadManifest(): Map<String, Pair<String?, String?>> =
        runCatching {
            val json = appContext.assets.open("audio/manifest.json").bufferedReader().use { it.readText() }
            val items = JSONObject(json).optJSONObject("items") ?: return@runCatching emptyMap()
            buildMap {
                items.keys().forEach { word ->
                    val o = items.optJSONObject(word)
                    put(word, (o?.optString("us")?.ifBlank { null }) to (o?.optString("uk")?.ifBlank { null }))
                }
            }
        }.getOrElse {
            Log.w(TAG, "manifest load failed: ${it.message}")
            emptyMap()
        }

    private fun playBundled(text: String): Boolean {
        val pair =
            bundled[text]
                ?: bundled.entries
                    .firstOrNull { it.key.equals(text, ignoreCase = true) }
                    ?.value
        val path = pair?.first ?: pair?.second ?: return false
        return runCatching {
            runCatching { player?.release() }
            player =
                MediaPlayer().apply {
                    val fd: AssetFileDescriptor = appContext.assets.openFd(path)
                    fd.use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                    setOnCompletionListener { mp ->
                        runCatching { mp.release() }
                        if (player === mp) player = null
                    }
                    prepare()
                    start()
                }
            Log.i(TAG, "play bundled '$text' <- $path")
            true
        }.getOrElse {
            Log.w(TAG, "bundled play failed '$text': ${it.message}, fallback TTS")
            false
        }
    }

    private fun soundEnabled(): Boolean =
        PreferenceManager.getDefaultSharedPreferences(appContext).getBoolean(SOUND_KEY, true)

    fun shutdown() {
        ready = false
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        runCatching { player?.release() }
        player = null
    }
}

@Composable
fun rememberVikiSpeaker(): VikiSpeaker {
    val ctx = LocalContext.current
    val speaker = remember { VikiSpeaker(ctx) }
    DisposableEffect(speaker) { onDispose { speaker.shutdown() } }
    return speaker
}
