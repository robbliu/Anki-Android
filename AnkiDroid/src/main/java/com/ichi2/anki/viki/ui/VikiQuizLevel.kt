// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：学习/复习检测的题型难度（设置页「题目难度」）
// 思路：档位决定「题型池」，具体出哪种从池子里随机抽，不排固定顺序。
package com.ichi2.anki.viki.ui

import android.content.Context
import androidx.preference.PreferenceManager
import kotlin.random.Random

/** 入门 / 标准 / 挑战 */
enum class QuizLevel(
    val key: String,
) {
    EASY("easy"),
    STANDARD("standard"),
    HARD("hard"),
    ;

    companion object {
        fun of(key: String?): QuizLevel = entries.firstOrNull { it.key == key } ?: STANDARD
    }
}

object VikiQuizLevel {
    const val PREF = "viki_quiz_level"

    /** 小测一次几题（默认 10） */
    const val PREF_QUIZ_COUNT = "viki_quiz_count"

    /** 选择题几个选项（含正确项，默认 4） */
    const val PREF_OPTIONS = "viki_option_count"

    fun quizCount(ctx: Context): Int =
        PreferenceManager
            .getDefaultSharedPreferences(ctx)
            .getString(PREF_QUIZ_COUNT, "10")
            ?.toIntOrNull()
            ?.coerceIn(3, 50)
            ?: 10

    fun optionCount(ctx: Context): Int =
        PreferenceManager
            .getDefaultSharedPreferences(ctx)
            .getString(PREF_OPTIONS, "4")
            ?.toIntOrNull()
            ?.coerceIn(2, 6)
            ?: 4

    fun current(ctx: Context): QuizLevel =
        QuizLevel.of(
            PreferenceManager.getDefaultSharedPreferences(ctx).getString(PREF, QuizLevel.STANDARD.key),
        )

    /**
     * 各档的题型池。
     * 入门：四选一、看图、听音、看中文选词，加乱序拼词（点字母块，不用键盘）和音节拼词（按顺序点音节块）；
     * 标准：再加拼写、例句填空这两个产出型；
     * 挑战：再加听写（完全没提示的产出）。
     */
    fun pool(level: QuizLevel): List<QuizMode> =
        when (level) {
            QuizLevel.EASY ->
                listOf(
                    QuizMode.CHOICE,
                    QuizMode.CN_EN,
                    QuizMode.IMAGE,
                    QuizMode.LISTEN,
                    QuizMode.UNSCRAMBLE,
                    QuizMode.SYLLABLE,
                )
            QuizLevel.STANDARD -> pool(QuizLevel.EASY) + listOf(QuizMode.SPELL, QuizMode.EXAMPLE)
            QuizLevel.HARD -> pool(QuizLevel.STANDARD) + listOf(QuizMode.DICTATION)
        }

    /**
     * 词组/整句只出认知类：拼写、乱序对「how are you today」这种没用，
     * 逐字母操作纯靠猜。
     */
    fun poolFor(
        level: QuizLevel,
        word: String,
    ): List<QuizMode> = if (word.all { it.isLetter() }) pool(level) else listOf(QuizMode.CHOICE, QuizMode.LISTEN)

    /**
     * 抽题用的加权池：同一题型重复出现 = 被抽到的概率更高。
     * 入门档把「看图选词 / 听音辨义」这两种纯认读题排在前面，压缩「看英文选中文」——
     * 一年级还不认汉字，四个中文选项等于在考认字，不是考单词。
     */
    fun weightedPool(level: QuizLevel): List<QuizMode> =
        when (level) {
            QuizLevel.EASY ->
                listOf(
                    QuizMode.IMAGE,
                    QuizMode.IMAGE,
                    QuizMode.LISTEN,
                    QuizMode.LISTEN,
                    QuizMode.CHOICE,
                    QuizMode.CN_EN,
                    QuizMode.UNSCRAMBLE,
                    QuizMode.SYLLABLE,
                )
            else -> pool(level)
        }

    /** 词组/整句只出认知类；其余照加权池 */
    fun weightedPoolFor(
        level: QuizLevel,
        word: String,
    ): List<QuizMode> = if (word.all { it.isLetter() }) weightedPool(level) else listOf(QuizMode.CHOICE, QuizMode.LISTEN)

    /** 从池子里随机挑一种，尽量不和上一题重复 */
    fun pick(
        pool: List<QuizMode>,
        last: QuizMode?,
    ): List<QuizMode> {
        val rnd = Random(System.currentTimeMillis() + pool.size)
        val fresh = if (pool.size > 1 && last != null) pool.filter { it != last }.ifEmpty { pool } else pool
        return fresh.shuffled(rnd)
    }
}
