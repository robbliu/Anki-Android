// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：小测里的英文发音。
// 读音顺序：先播内置神经音色 mp3（美/英可选，默认美音）→ 没有再退回系统 TTS（小米语音优先）。
// 设置页「音效开关」只控制**自动发声**：关掉后进题不自动读，但用户主动点喇叭照样出声。
package com.ichi2.anki.viki.ui

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeech.OnInitListener
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.preference.PreferenceManager
import org.json.JSONObject
import java.util.Locale

private const val SOUND_KEY = "viki_sound_enabled"
private const val ACCENT_KEY = "viki_voice_accent"
private const val RATE_KEY = "viki_speech_rate"
private const val TAG = "VikiSpeech"

/** 音节朗读序列的 TTS 语句 id：念完音节后回读整词 */
private const val SEQ_UTTERANCE = "viki-syllable-seq"

/**
 * 把 `Mon-day` 拆成 [Mon, day]。
 * 只有「含连字符、去掉连字符后与单词完全一致」才认，避免音节表和词对不上时错位。
 */
internal fun splitSyllableChunks(
    word: String,
    syllable: String,
): List<String> {
    if (!syllable.contains('-')) return emptyList()
    val parts = syllable.split('-').filter { it.isNotBlank() }
    if (parts.size < 2) return emptyList()
    if (!parts.joinToString("").equals(word, ignoreCase = true)) return emptyList()
    return parts
}

internal const val DEFAULT_ACCENT = "us"
internal const val DEFAULT_RATE = "1.0"

/** 依次尝试的引擎：小米语音（自带英文）→ 其他已装引擎 → 系统默认。null = 系统默认 */
private val ENGINES = listOf("com.xiaomi.mibrain.speech", "com.google.android.tts", null)

/** 优先美音 / 优先英音时的候选顺序，最后一个兜底 */
private fun localeOrder(accent: String): List<Locale> =
    if (accent == "uk") listOf(Locale.UK, Locale.US, Locale.ENGLISH) else listOf(Locale.US, Locale.UK, Locale.ENGLISH)

class VikiSpeaker(
    context: Context,
) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, Boolean>? = null
    /** 音节序列念完后要回读的词 */
    private var seqReplayWord: String? = null
    private var engineIndex = -1

    init {
        bind(0)
    }

    @Suppress("DEPRECATION")
    private fun bind(index: Int) {
        engineIndex = index
        val engine = ENGINES.getOrNull(index)
        val accent = accent()
        Log.i(TAG, "bind engine=${engine ?: "default"} accent=$accent")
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
                    // 有些编译目标上的 TextToSpeech 桩没有这个方法，走反射挂回调，失败也不影响发音
                    tts?.let { engineTts ->
                        runCatching {
                            val listener =
                                object : android.speech.tts.UtteranceProgressListener() {
                                    @Suppress("OVERRIDE_DEPRECATION")
                                    override fun onStart(utteranceId: String?) = Unit

                                    @Suppress("OVERRIDE_DEPRECATION")
                                    override fun onDone(utteranceId: String?) {
                                        if (utteranceId != SEQ_UTTERANCE) return
                                        val word = seqReplayWord ?: return
                                        seqReplayWord = null
                                        Log.i(TAG, "syllable seq done, replay '$word'")
                                        // 音节念完再回读一遍整词（用内置音频，没音频走 TTS）
                                        speak(word, force = true)
                                    }

                                    @Suppress("OVERRIDE_DEPRECATION")
                                    override fun onError(utteranceId: String?) {
                                        seqReplayWord = null
                                    }
                                }
                            val m =
                                android.speech.tts.TextToSpeech::class
                                    .java
                                    .getMethod(
                                        "setUtteranceProgressListener",
                                        android.speech.tts.UtteranceProgressListener::class.java,
                                    )
                            m.invoke(engineTts, listener)
                        }.onFailure { Log.w(TAG, "hook utterance listener failed: " + it.message) }
                    }
                    tts?.setSpeechRate(rate())
                    Log.i(TAG, "ready engine=${engine ?: "default"} locale=$available rate=${rate()}")
                    pending?.let { (text, force) ->
                        pending = null
                        speak(text, force)
                    }
                },
                engine,
            )
    }

    /** 返回该引擎可用的英文 locale（按当前音色偏好排序），都没有就 null。 */
    private fun pickLocale(): Locale? {
        val engine = tts ?: return null
        return localeOrder(accent()).firstOrNull {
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

    /**
     * 读一段英文。
     * @param force true = 用户主动点了喇叭，忽略「音效开关」；false = 自动发声，受开关控制
     */
    fun speak(
        text: String,
        force: Boolean = false,
    ) {
        if (text.isBlank()) return
        if (!force && !autoSoundEnabled()) {
            Log.i(TAG, "auto sound off, skip '$text'")
            return
        }
        // 先播内置音频（统一神经音色、不依赖机型 TTS 引擎），没有再退回 TTS
        if (playBundled(text, accent(), rate())) return
        val engine = tts
        if (engine == null || !ready) {
            pending = text to force
            Log.i(TAG, "not ready, pending '$text'")
            return
        }
        runCatching { engine.setSpeechRate(rate()) }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "viki-${text.hashCode()}")
        Log.i(TAG, "speak '$text' result=$result rate=${rate()}")
    }

    /**
     * 同一个词连着读 N 遍（单音节词用这个补节奏）。
     * 有内置音频就按「播完一遍再播下一遍」串起来，没有就交给 TTS 用逗号连成一句。
     */
    private fun playRepeated(
        word: String,
        times: Int,
    ) {
        if (times <= 0) return
        // 先标记为「不自动」，免得整词播放被当成一次新的自动朗读再触发别的逻辑
        val r = rate()
        val ok =
            playBundled(
                word,
                accent(),
                r,
                onDone = { playRepeated(word, times - 1) },
            )
        if (ok) {
            Log.i(TAG, "repeat '$word' ${times}x")
            return
        }
        val engine = tts
        if (engine == null || !ready) {
            speak(word)
            return
        }
        runCatching { engine.setSpeechRate(r) }
        val line = List(times) { word }.joinToString(", ")
        engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, "viki-repeat")
        Log.i(TAG, "repeat via tts '$line' x$r")
    }

    /**
     * 学习卡进卡时的完整朗读：整词一遍 → 逐个音节 → 再整词一遍（参考万词王的跟读节奏）。
     * 音节用 TTS 念（内置音频只有整词）；音节念完由 TTS 回调再回读整词。
     * 词没有可拆音节时退化成原来的整词朗读。
     */
    fun speakWordThenSyllables(
        word: String,
        syllable: String,
        force: Boolean = false,
    ) {
        if (!force && !autoSoundEnabled()) {
            Log.i(TAG, "auto sound off, skip seq '$word'")
            return
        }
        val chunks = splitSyllableChunks(word, syllable)
        if (chunks.size < 2) {
            // 没有音节可拆：单个单词读三遍补上跟读节奏；短语/句子（含空格或符号）只读一遍
            if (word.all { it.isLetter() }) {
                playRepeated(word, 3)
            } else {
                speak(word, force)
            }
            return
        }
        val r = rate()
        val sayChunks = {
            val engine = tts
            if (engine == null || !ready) {
                speak(word, force)
            } else {
                seqReplayWord = word
                runCatching { engine.setSpeechRate(r) }
                // 音节之间用逗号制造停顿，连读成一句，避免逐块排队抖动
                val line = chunks.joinToString(", ")
                val result = engine.speak(line, TextToSpeech.QUEUE_FLUSH, null, SEQ_UTTERANCE)
                Log.i(TAG, "say syllables '$line' result=$result x$r")
                if (result != TextToSpeech.SUCCESS) {
                    seqReplayWord = null
                    speak(word, force = true)
                }
            }
            Unit
        }
        // 有内置音频先播整词，音频播完接音节；没有就直接音节→回读整词
        if (!playBundled(word, accent(), r, onDone = sayChunks)) {
            sayChunks()
        }
    }

    /** 内置音频：manifest 里 word -> us/uk 资源路径；按音色偏好取，缺失用另一版。 */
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

    private fun playBundled(
        text: String,
        accent: String,
        rate: Float,
        onDone: (() -> Unit)? = null,
    ): Boolean {
        val pair =
            bundled[text]
                ?: bundled.entries
                    .firstOrNull { it.key.equals(text, ignoreCase = true) }
                    ?.value
                ?: return false
        val path =
            if (accent == "uk") {
                pair.second ?: pair.first
            } else {
                pair.first ?: pair.second
            } ?: return false
        return runCatching {
            runCatching { player?.release() }
            player =
                MediaPlayer().apply {
                    val fd: AssetFileDescriptor = appContext.assets.openFd(path)
                    fd.use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                    setOnCompletionListener { mp ->
                        runCatching { mp.release() }
                        if (player === mp) player = null
                        onDone?.invoke()
                    }
                    prepare()
                    applyRate(rate)
                    start()
                }
            Log.i(TAG, "play bundled '$text' <- $path x$rate")
            true
        }.getOrElse {
            Log.w(TAG, "bundled play failed '$text': ${it.message}, fallback TTS")
            false
        }
    }

    /** 变速：Android 6 起支持；个别机型不支持就按原速播，不影响出声。 */
    private fun MediaPlayer.applyRate(rate: Float) {
        if (rate == 1.0f || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching { playbackParams = PlaybackParams().setSpeed(rate) }
            .onFailure { Log.w(TAG, "set speed failed: ${it.message}") }
    }

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(appContext)

    private fun autoSoundEnabled(): Boolean = prefs().getBoolean(SOUND_KEY, true)

    private fun accent(): String = prefs().getString(ACCENT_KEY, DEFAULT_ACCENT) ?: DEFAULT_ACCENT

    private fun rate(): Float {
        val raw = prefs().getString(RATE_KEY, DEFAULT_RATE) ?: DEFAULT_RATE
        return raw.toFloatOrNull()?.coerceIn(0.5f, 1.5f) ?: 1.0f
    }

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
