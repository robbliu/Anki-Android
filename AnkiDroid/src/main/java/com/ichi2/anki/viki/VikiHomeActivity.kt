// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：首页 / 报告 的 Compose 宿主 Activity（本地统计，不联网）
package com.ichi2.anki.viki

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.ichi2.anki.AnkiActivity
import com.ichi2.anki.DeckPicker
import com.ichi2.anki.preferences.PreferencesActivity
import com.ichi2.anki.preferences.VikiSettingsFragment
import com.ichi2.anki.settings.Prefs
import com.ichi2.anki.settings.enums.AppTheme
import com.ichi2.anki.viki.ui.VikiHomeScreen
import com.ichi2.anki.viki.ui.VikiLibrary
import com.ichi2.anki.viki.ui.VikiStudyScreen
import com.ichi2.anki.viki.ui.VikiLibraryScreen
import com.ichi2.anki.viki.ui.QuizMode
import com.ichi2.anki.viki.ui.VikiQuizScreen
import com.ichi2.anki.viki.ui.VikiWeakScreen
import com.ichi2.anki.viki.ui.VikiReportScreen
import com.ichi2.anki.viki.ui.VikiBadgesScreen
import com.ichi2.anki.viki.ui.VikiStats
import com.ichi2.anki.viki.ui.VikiTab
import com.ichi2.anki.viki.ui.VikiTheme
import com.ichi2.anki.viki.ui.loadVikiLibraryWithProgress
import com.ichi2.anki.viki.ui.loadVikiStats
import com.ichi2.anki.viki.ui.VikiBadge
import com.ichi2.anki.viki.ui.refreshBadges
import com.ichi2.anki.viki.ui.vikiBadgeOf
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
    private val library = mutableStateOf<VikiLibrary?>(null)
    private val librarySeries = mutableStateOf("BJ")
    private val libraryQuery = mutableStateOf("")
    /** 学习计划：选中的册 code 集合（存在 pref 里，重启后仍在）。构造期不能读 Context，onCreate 再填 */
    private val planCodes = mutableStateOf<Set<String>>(emptySet())
    /** 学习会话：首页「开始学习/新词/复习」进入的临时页，替代原来的纯 Reviewer */
    private val studyOpen = mutableStateOf(false)
    private val studyMode = mutableStateOf(StudyMode.NORMAL)
    /** 小测是首页卡片区进入的临时页，不占底部导航的四个格 */
    private val quizOpen = mutableStateOf(false)
    /** 错题本是首页之上的临时页，也不占底部导航 */
    private val weakOpen = mutableStateOf(false)
    /** 错题本「拼一拼」带出来的词与题型：进小测后直接开考 */
    private val drillWords = mutableStateOf<List<String>>(emptyList())
    private val drillMode = mutableStateOf<QuizMode?>(null)
    /** 错题本词数（词库页胶囊 / 报告页格子都要显示） */
    private val weakCount = mutableStateOf(0)
    /** 成就徽章：已点亮的 id 集合（持久化在 prefs，这里只做本次会话的镜像） */
    private val unlockedBadges = mutableStateOf<Set<String>>(emptySet())
    /** 徽章墙是报告页之上的临时页 */
    private val badgesOpen = mutableStateOf(false)
    /** 刚解锁、还没跟用户说过的徽章：首页弹一次「收下」就清空 */
    private val newBadges = mutableStateOf<List<VikiBadge>>(emptyList())
    /** 首次刷新只灌数据、不弹窗（否则老用户每次启动都会被弹一遍） */
    private var badgesPrimed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        planCodes.value = VikiPlan.books(this).toSet()
        // 暖橙底色很浅：浅色主题下必须把状态栏图标改成深色，否则时间/电量几乎看不见
        val isDark =
            when (Prefs.appTheme) {
                AppTheme.NIGHT -> true
                AppTheme.DAY -> false
                else ->
                    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
            }
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !isDark
        val root =
            ComposeView(this).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    VikiTheme {
                        if (studyOpen.value) {
                            VikiStudyScreen(
                                library = library.value,
                                order =
                                    when (studyMode.value) {
                                        StudyMode.NEW_FIRST -> BatchOrder.NEW_FIRST
                                        StudyMode.REVIEW_FIRST -> BatchOrder.QUEUE_AS_IS
                                        StudyMode.NORMAL -> BatchOrder.DUE_FIRST
                                    },
                                title =
                                    when (studyMode.value) {
                                        StudyMode.NEW_FIRST -> "先啃新词"
                                        StudyMode.REVIEW_FIRST -> "先把到期的复习清掉"
                                        StudyMode.NORMAL -> "先清复习，再学新词"
                                    },
                                onExit = {
                                    studyOpen.value = false
                                    refreshStats()
                                    refreshLibrary()
                                    refreshWeakCount()
                                },
                            )
                        } else if (weakOpen.value) {
                            VikiWeakScreen(
                                onBack = { weakOpen.value = false },
                                onStartDrill = { words ->
                                    drillWords.value = words
                                    drillMode.value = QuizMode.SPELL
                                    weakOpen.value = false
                                    quizOpen.value = true
                                },
                                onStartPractice = { words ->
                                    // 不预设题型：进选型页，池子只有这几个词
                                    drillWords.value = words
                                    drillMode.value = null
                                    weakOpen.value = false
                                    quizOpen.value = true
                                },
                            )
                        } else if (badgesOpen.value) {
                            VikiBadgesScreen(
                                unlocked = unlockedBadges.value,
                                stats = stats.value,
                                onBack = { badgesOpen.value = false },
                            )
                        } else if (quizOpen.value) {
                            VikiQuizScreen(
                                library = library.value,
                                planCodes = planCodes.value,
                                onExit = {
                                    quizOpen.value = false
                                    drillWords.value = emptyList()
                                    drillMode.value = null
                                    refreshStats()
                                    refreshLibrary()
                                },
                                startWords = drillWords.value,
                                startMode = drillMode.value,
                            )
                        } else {
                            when (tab.value) {
                                VikiTab.REPORT ->
                                    VikiReportScreen(
                                        stats = stats.value,
                                        dateLabel = dateLabel(),
                                        weakCount = weakCount.value,
                                        unlockedBadges = unlockedBadges.value,
                                        onOpenBadges = { badgesOpen.value = true },
                                        onOpenWeak = { weakOpen.value = true },
                                        onOpenHome = { tab.value = VikiTab.HOME },
                                        onOpenDecks = { tab.value = VikiTab.DECKS },
                                        onOpenSettings = ::openSettings,
                                    )
                                VikiTab.DECKS ->
                                    VikiLibraryScreen(
                                        library = library.value,
                                        seriesId = librarySeries.value,
                                        query = libraryQuery.value,
                                        planCodes = planCodes.value,
                                        weakCount = weakCount.value,
                                        onOpenWeak = { weakOpen.value = true },
                                        onTab = { target ->
                                            when (target) {
                                                VikiTab.SETTINGS -> openSettings()
                                                VikiTab.DECKS -> Unit
                                                else -> tab.value = target
                                            }
                                        },
                                        onSeriesChange = { librarySeries.value = it },
                                        onQueryChange = { libraryQuery.value = it },
                                        onOpenBook = { openDecks() },
                                        onTogglePlan = { book ->
                                            VikiPlan.toggle(this@VikiHomeActivity, book.code)
                                            planCodes.value = VikiPlan.books(this@VikiHomeActivity).toSet()
                                        },
                                    )
                                else ->
                                    VikiHomeScreen(
                                        stats = stats.value,
                                        onStartStudy = ::startStudy,
                                        onOpenDecks = { tab.value = VikiTab.DECKS },
                                        onOpenReport = { tab.value = VikiTab.REPORT },
                                        onOpenSettings = ::openSettings,
                                        onOpenQuiz = { quizOpen.value = true },
                                        newBadges = newBadges.value,
                                        onDismissNewBadges = { newBadges.value = emptyList() },
                                    )
                            }
                        }
                    }
                }
            }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // 计划可能在别的页面被改过，回来同步一次
        planCodes.value = VikiPlan.books(this).toSet()
        // 从复习页回来要刷新进度条与统计，否则会显示上一次的旧数字
        refreshStats()
        refreshLibrary()
        refreshWeakCount()
    }

    private fun refreshStats() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { loadVikiStats(this@VikiHomeActivity) }
            stats.value = loaded
            // 每次统计刷新顺手结算一次徽章：新达标的并进永久集合
            if (loaded != null) {
                val before = unlockedBadges.value
                val merged = withContext(Dispatchers.IO) { refreshBadges(this@VikiHomeActivity, loaded) }
                unlockedBadges.value = merged
                // 只提示这一次刷新里新增的；会话第一次刷新只灌数据
                if (badgesPrimed) {
                    val added = merged - before
                    if (added.isNotEmpty()) {
                        newBadges.value = added.mapNotNull { vikiBadgeOf(it) }
                    }
                }
                badgesPrimed = true
            }
        }
    }

    private fun refreshWeakCount() {
        lifecycleScope.launch {
            weakCount.value = withContext(Dispatchers.IO) { VikiWeak.count() }
        }
    }

    private fun refreshLibrary() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { loadVikiLibraryWithProgress(this@VikiHomeActivity) }
            library.value = loaded
        }
    }

    private fun openDecks() {
        startActivity(Intent(this, DeckPicker::class.java))
    }

    /**
     * 首页「开始学习/新词/复习」统一入口：不再弹牌组树，
     * 直接按「学习计划」重建筛牌组（复习跨全书 + 新词只取计划各册）然后进复习页。
     * 没有计划时把用户送到词库页去勾选教材。
     */
    private fun startStudy(mode: StudyMode) {
        lifecycleScope.launch {
            val prepared =
                withContext(Dispatchers.IO) {
                    runCatching {
                        VikiDeckPreset.applyIfNeeded(this@VikiHomeActivity)
                        VikiPlan.prepareStudyDeck(this@VikiHomeActivity)
                    }.onFailure { android.util.Log.w("VikiPlan", "准备学习牌组失败", it) }.getOrNull()
                }
            if (prepared == null) {
                // 计划为空 / 计划里的册还没导入：去词库页选教材，别把人扔进空牌组树
                tab.value = VikiTab.DECKS
                return@launch
            }
            studyMode.value = mode
            studyOpen.value = true
        }
    }

    private fun openSettings() {
        // 不能直接 new Intent：PreferencesActivity 走 SingleFragmentActivity，缺 EXTRA_FRAGMENT_NAME 会 toast「出错了，请重试」然后 finish
        startActivity(PreferencesActivity.getIntent(this, VikiSettingsFragment::class))
    }

    private fun dateLabel(): String {
        val today = LocalDate.now()
        val weekdays = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")
        return "${today.year}年${today.monthValue}月${today.dayOfMonth}日 ${weekdays[today.dayOfWeek.value - 1]}"
    }
}
