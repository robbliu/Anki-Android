// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：今天攒了几颗星（答对一题 +1，纯本地计数，不参与排行/上报）
package com.ichi2.anki.viki.ui

import android.content.Context
import androidx.preference.PreferenceManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object VikiStars {
    private const val PREFIX = "viki_stars_"

    private fun key(): String = PREFIX + SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** 答对才加一颗；答错不加 */
    fun bump(
        ctx: Context,
        correct: Boolean,
    ) {
        if (!correct) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val now = prefs.getInt(key(), 0)
        prefs.edit().putInt(key(), now + 1).commit()
    }

    fun today(ctx: Context): Int = PreferenceManager.getDefaultSharedPreferences(ctx).getInt(key(), 0)
}
