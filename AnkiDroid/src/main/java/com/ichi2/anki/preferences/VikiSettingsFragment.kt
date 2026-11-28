// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：设置页（UI_SPEC §6.1 A 组可见项 + D 组上报异常提示）
package com.ichi2.anki.preferences

import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ichi2.anki.BuildConfig
import com.ichi2.anki.R
import com.ichi2.anki.report.WordReport
import timber.log.Timber

class VikiSettingsFragment : SettingsFragment() {
    override val analyticsScreenNameConstant: String
        get() = "prefs.viki"

    override val preferenceResource: Int
        get() = R.xml.preferences_viki

    private val appPrefs
        get() = PreferenceManager.getDefaultSharedPreferences(requireContext())

    override fun initSubscreen() {
        initDailyLimit()
        initParentLockedList(R.string.viki_deck_preset_key)
        initParentLockedList(R.string.viki_new_per_day_key)
        initBlockWhenDone()
        initDarkMode()
        initReportHealth()
        initVersionAndLicense()
    }

    /** 深色模式：直接复用 Anki 的 appTheme（跟随系统/常亮/常暗），改完重建 Activity 生效 */
    private fun initDarkMode() {
        val pref = requirePreference<ListPreference>(R.string.app_theme_key)
        pref.setOnPreferenceChangeListener { _, newValue ->
            val value = newValue as? String ?: return@setOnPreferenceChangeListener false
            // 写完后重建当前 Activity，由 AnkiActivity 重新应用主题
            appPrefs.edit().putString(pref.key, value).apply()
            requireActivity().recreate()
            false
        }
    }

    // ------------------------------------------------------------ 每日时长上限

    private fun initDailyLimit() {
        val pref = requirePreference<ListPreference>(R.string.viki_daily_limit_key)
        // 旧的 Int 值（写在 viki_word_report 里）只在设置页首次打开时迁移一次
        if (!appPrefs.contains(pref.key)) {
            val legacy =
                requireContext()
                    .getSharedPreferences("viki_word_report", android.content.Context.MODE_PRIVATE)
                    .getInt(pref.key, -1)
            if (legacy >= 0) {
                pref.value = legacy.toString()
                Timber.i("Viki: 迁移旧每日上限 %d 分钟", legacy)
            }
        }
        // 家长锁：改上限也要密码
        pref.setOnPreferenceChangeListener { _, newValue ->
            val value = newValue as? String ?: return@setOnPreferenceChangeListener false
            askParentPin { ok ->
                if (ok) {
                    appPrefs.edit().putString(pref.key, value).apply()
                    pref.value = value
                }
            }
            false
        }
    }

    /** 每日新词 / 三档预设同样属于「家长锁」范围（§6.1 A） */
    private fun initParentLockedList(
        keyRes: Int,
        onApply: (ListPreference, String) -> Unit = { p, v -> p.value = v },
    ) {
        val pref = requirePreference<ListPreference>(keyRes)
        pref.setOnPreferenceChangeListener { _, newValue ->
            val value = newValue as? String ?: return@setOnPreferenceChangeListener false
            askParentPin { ok ->
                if (ok) onApply(pref, value)
            }
            false
        }
    }

    // ------------------------------------------------------------ 到点锁定（家长锁）

    private fun initBlockWhenDone() {
        val pref = requirePreference<SwitchPreferenceCompat>(R.string.viki_block_when_done_key)
        pref.setOnPreferenceChangeListener { _, newValue ->
            val target = newValue as? Boolean ?: false
            // 返回 false：不让控件自己改，等密码通过后由我们写入并刷新勾选态
            askParentPin { ok ->
                if (ok) {
                    appPrefs.edit().putBoolean(pref.key, target).apply()
                    pref.isChecked = target
                }
            }
            false
        }
    }

    /**
     * 家长密码：首次使用时要求设置 4 位数字，之后校验。
     * 密码存在 Anki 默认 SharedPreferences 的 `viki_parent_pin`。
     */
    private fun askParentPin(onResult: (Boolean) -> Unit) {
        val stored = appPrefs.getString(getString(R.string.viki_parent_pin_key), null)
        val setting = stored.isNullOrEmpty()
        val input =
            EditText(requireContext()).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                hint = if (setting) "4 位数字" else ""
                setPadding(48, 32, 48, 32)
            }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.viki_pin_title)
            .setMessage(if (setting) R.string.viki_pin_set_message else R.string.viki_pin_verify_message)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val text = input.text.toString().trim()
                if (!text.matches(Regex("\\d{4}"))) {
                    toast(getString(R.string.viki_pin_invalid))
                    onResult(false)
                    return@setPositiveButton
                }
                if (setting) {
                    appPrefs.edit().putString(getString(R.string.viki_parent_pin_key), text).apply()
                    toast("家长密码已设置")
                    onResult(true)
                } else if (text == stored) {
                    onResult(true)
                } else {
                    toast(getString(R.string.viki_pin_wrong))
                    onResult(false)
                }
            }.setNegativeButton(android.R.string.cancel) { _, _ -> onResult(false) }
            .setCancelable(false)
            .show()
    }

    // ------------------------------------------------------------ 上报异常（§6.1 D）

    private fun initReportHealth() {
        val pref = requirePreference<Preference>(R.string.viki_report_health_key)
        val streak = WordReport.unknownStreak(requireContext())
        pref.isVisible = streak >= 3
        if (!pref.isVisible) return
        pref.summary = "连续 $streak 次未拿到回执"
        pref.setOnPreferenceClickListener {
            val pending = WordReport.pendingCount(requireContext())
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.viki_report_health_title)
                .setMessage("待续传会话：$pending 条\n这些数据都在本机留存，重发不影响学习记录。")
                .setPositiveButton("立即重发") { _, _ ->
                    WordReport.retryNow(requireContext())
                    toast("已尝试重发，稍后回到这里查看状态")
                    pref.isVisible = WordReport.unknownStreak(requireContext()) >= 3
                }.setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
    }

    // ------------------------------------------------------------ 版本 / 许可

    private fun initVersionAndLicense() {
        requirePreference<Preference>(R.string.viki_version_key).apply {
            summary = "${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）"
        }
        requirePreference<Preference>(R.string.viki_license_key).setOnPreferenceClickListener {
            runCatching {
                startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.gnu.org/licenses/gpl-3.0.html")),
                )
            }.onFailure { Timber.w(it, "打不开许可证页面") }
            true
        }
    }

    private fun toast(msg: String) {
        android.widget.Toast
            .makeText(requireContext(), msg, android.widget.Toast.LENGTH_SHORT)
            .show()
    }
}
