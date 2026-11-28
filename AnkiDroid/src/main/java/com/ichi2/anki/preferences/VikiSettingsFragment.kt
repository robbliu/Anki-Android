// SPDX-License-Identifier: GPL-3.0-or-later
// Viki Words：设置页入口 Fragment —— 只负责把 Compose 版设置页挂到 PreferencesFragment 的容器里
package com.ichi2.anki.preferences

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import com.ichi2.anki.viki.ui.VikiSettingsScreen

/**
 * 原来是 PreferenceFragmentCompat（`preferences_viki.xml`）。
 * 现在整页换成 Compose（暖橙主题），入口与导航路径不变：
 * `preference_headers.xml` 的 HeaderPreference 带 `android:fragment`，
 * `PreferencesFragment.onPreferenceStartFragment` 按类名加载任意 Fragment 到 `R.id.settings_container`。
 *
 * `res/xml/preferences_viki.xml` 仍留在仓库里，作为文案与 key 的对照，不再被加载。
 */
class VikiSettingsFragment : Fragment() {
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View =
        ComposeView(requireContext()).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                VikiSettingsScreen(
                    onBack = { requireActivity().onBackPressedDispatcher.onBackPressed() },
                )
            }
        }
}
