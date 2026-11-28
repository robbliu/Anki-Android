// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：首页 / 报告 的 Compose 宿主 Activity（本地统计，不联网）
package com.ichi2.anki.viki

import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.AnkiActivity
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.R
import com.ichi2.anki.preferences.PreferencesActivity
import com.ichi2.anki.viki.ui.VikiHomeScreen
import com.ichi2.anki.viki.ui.VikiReportScreen
import com.ichi2.anki.viki.ui.VikiStats
import com.ichi2.anki.viki.ui.VikiTab
import com.ichi2.anki.viki.ui.VikiTheme
import com.ichi2.anki.viki.ui.loadVikiStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 首页与报告共用一个 Activity，底部导航切换。
 *
 * 入口目前挂在 DeckPicker 的溢出菜单（`action_viki_home`），**不改 launcher**：
 * 直接换成 launcher 会绕开 `IntentHandler` 的首启引导与 SAFl 导入流程，
 * 等真机验证过再谈提升为默认首页。
 */
class VikiHomeActivity : AnkiActivity() {
    private val tab = mutableStateOf(VikiTab.HOME)
    private val stats = mutableStateOf<VikiStats?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root =
            ComposeView(this).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    VikiTheme {
                        when (tab.value) {
                            VikiTab.REPORT ->
                                VikiReportScreen(
                                    stats = stats.value,
                                    dateLabel = dateLabel(),
                                    onOpenHome = { tab.value = VikiTab.HOME },
                                    onOpenDecks = ::openDecks,
                                    onOpenSettings = ::openSettings,
                                )
                            else ->
                                VikiHomeScreen(
                                    stats = stats.value,
                                    onStartStudy = ::openDecks,
                                    onOpenDecks = ::openDecks,
                                    onOpenReport = { tab.value = VikiTab.REPORT },
                                    onOpenSettings = ::openSettings,
                                )
                        }
                    }
                }
            }
        setContentView(root)
        refreshStats()
    }

    private fun refreshStats() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { loadVikiStats(this@VikiHomeActivity) }
            stats.value = loaded
        }
    }

    private fun openDecks() {
        startActivity(Intent(this, DeckPicker::class.java))
    }

    private fun openSettings() {
        startActivity(Intent(this, PreferencesActivity::class.java))
    }

    private fun dateLabel(): String {
        val today = LocalDate.now()
        val weekdays = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
        return "${today.year}年${today.monthValue}月${today.dayOfMonth}日 ${weekdays[today.dayOfWeek.value - 1]}"
    }
}
