/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */

package org.fcitx.fcitx5.android.ui.main.settings.search

import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentActivity
import androidx.preference.Preference
import org.fcitx.fcitx5.android.FcitxApplication
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreferenceUi
import org.fcitx.fcitx5.android.data.prefs.SettingsUiMotionPreferences
import org.fcitx.fcitx5.android.data.prefs.SettingsUiPreferences
import org.fcitx.fcitx5.android.data.theme.ManagedThemePreferenceUi
import org.fcitx.fcitx5.android.data.theme.ThemePrefs
import org.fcitx.fcitx5.android.ui.main.settings.SettingsRoute
import org.fcitx.fcitx5.android.ui.main.settings.behavior.KeyboardSettingsFragment
import org.fcitx.fcitx5.android.ui.main.settings.behavior.RimeDataUpdatesFragment
import org.fcitx.fcitx5.android.ui.main.settings.behavior.editor.EditorApplicationShadow
import org.fcitx.fcitx5.android.ui.main.settings.group.SettingsGroupAction
import org.fcitx.fcitx5.android.ui.main.settings.group.SettingsGroupFragment
import org.fcitx.fcitx5.android.ui.main.settings.group.SettingsGroupSpecs
import org.fcitx.fcitx5.android.ui.main.settings.theme.SettingsUiAppearanceFragment
import org.fcitx.fcitx5.android.ui.main.settings.theme.SettingsUiMotionFragment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = FcitxApplication::class, shadows = [EditorApplicationShadow::class])
class SettingsSearchIndexCoverageTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val entries by lazy { SettingsSearchIndex.entries(context) }

    @Test
    fun `目录完整且跳转目标唯一`() {
        // 以迁移前的实际数量守门，包括没有定位键的纯动作和独立页面。
        assertTrue("目录仅 ${entries.size} 项", entries.size >= 197)
        assertTrue(entries.count { it.preferenceKey != null } >= 140)
        entries.forEach { assertTrue(it.title(context), (it.route != null) xor (it.activityClass != null)) }
        val duplicates = entries.groupBy { listOf(it.titleRes, it.route, it.activityClass, it.preferenceKey) }
            .filterValues { it.size > 1 }
        assertTrue("重复条目：$duplicates", duplicates.isEmpty())
    }

    @Test
    fun `分组与搜索共享入口和跳转目标`() {
        val groups = SettingsGroupSpecs.all
        assertEquals(4, groups.size)
        assertEquals(14, groups.sumOf { it.entries(context).size })
        val groupLinks = entries.mapNotNull { (it.route as? SettingsRoute.SettingsGroup)?.id }.toSet()
        assertEquals(groups.map { it.id }.toSet() - SettingsGroupSpecs.ID_RIME_DATA_UPDATES, groupLinks)
        assertNull(SettingsGroupSpecs.find("unknown"))
        for (group in groups) {
            val home = entries.single { it.titleRes == group.title }
            val merged = group.id == SettingsGroupSpecs.ID_RIME_DATA_UPDATES
            assertEquals(if (merged) SettingsRoute.RimeDataUpdates else SettingsRoute.SettingsGroup(group.id), home.route)
            val children = group.entries(context)
            assertTrue(children.isNotEmpty())
            for (child in children) {
                val result = entries.single { it.titleRes == child.title }
                // 旧分组的两条链接仍打开独立子页；首页与搜索已改用合并页的区块。
                if (merged) {
                    val legacy = when (child.title) {
                        R.string.wanxiang_group -> SettingsRoute.RimeSchemeUpdates
                        R.string.settings_rime_section_data -> SettingsRoute.rimeData(context)
                        else -> error("未知旧区块 ${child.title}")
                    }
                    assertEquals(SettingsGroupAction.Route(legacy), child.action)
                    assertEquals(SettingsRoute.RimeDataUpdates, result.route)
                } else {
                    assertEquals((child.action as? SettingsGroupAction.Route)?.route, result.route)
                    assertEquals((child.action as? SettingsGroupAction.Launch)?.activityClass, result.activityClass)
                }
            }
        }
    }

    @Test
    fun `所有带 UI 的模型偏好均可搜索且定位键与标题匹配`() {
        val prefs = AppPrefs.getInstance()
        val theme = ThemePrefs(context.getSharedPreferences("coverage-theme", 0))
        val models = with(prefs) {
            listOf(keyboard, textEditing, candidates, clipboard, symbols, advanced, theme)
        }
        val ui = models.flatMap { it.managedPreferencesUi }
        assertTrue("只找到 ${ui.size} 条 UI 偏好", ui.size >= 110)
        // 历史上这四项只跳页，不额外增加定位行为。
        val pageOnly = setOf(R.string.expanded_candidate_grid_span_count, R.string.candidates_padding,
            R.string.key_horizontal_margin, R.string.key_vertical_margin)
        val expected = mutableMapOf<Int, String>()
        for (pref in ui) {
            val title = if (pref.key == theme.keyEffectCustomColor.key) R.string.key_effect_custom_color
                else pref.titleRes()
            val entry = entries.singleOrNull { it.titleRes == title } ?: error("未登记 ${pref.key}")
            if (title in pageOnly) assertNull(pref.key, entry.preferenceKey)
            else expected[title] = pref.key
        }
        // 手工挂载的行不在 managedPreferencesUi 内，按页面契约核对，不能只检查键在某处出现过。
        expected += mapOf(
            R.string.one_hand_keyboard_on_right to prefs.internal.oneHandOnRightPortrait.key,
            R.string.floating_keyboard_enabled to prefs.internal.floatingModeEnabled.key,
            R.string.floating_move_handle_auto_hide to prefs.internal.autoHideFloatingMoveHandle.key,
            R.string.one_hand_keyboard_enabled to prefs.internal.oneHandModeEnabled.key,
            R.string.auto_floating_landscape to prefs.internal.autoFloatingLandscape.key,
            R.string.custom_key_sound to prefs.keyboard.customKeySound.key,
            R.string.verbose_log to prefs.internal.verboseLog.key,
            R.string.rime_engine_log to prefs.internal.rimeEngineLog.key,
            R.string.direct_rime_preedit_mode to "PreeditMode",
            R.string.settings_rime_section_data to "UserDataDir",
            R.string.direct_rime_redeploy to "DeployAction",
            R.string.direct_rime_sync_user_dictionary to "SynchronizeAction",
            R.string.rime_clean_deploy to "rime_clean_deploy",
            R.string.wanxiang_group to "wanxiang_update",
            R.string.keyboard_category_editors to "keyboard_editors",
            R.string.numeric_layout_override_title to "tool_numeric_layout_override",
            R.string.web_editor_bridge_title to "tool_web_editor_bridge",
            R.string.settings_ui_mode_title to "settings_ui_mode",
            R.string.settings_ui_pure_black to SettingsUiPreferences.KEY_PURE_BLACK,
            R.string.settings_ui_follow_keyboard to SettingsUiPreferences.KEY_FOLLOW_KEYBOARD,
            R.string.settings_ui_dynamic_colors to "settings_ui_dynamic_colors",
            R.string.settings_ui_palette_title to "settings_ui_palette",
            R.string.settings_ui_recipe_title to "settings_ui_recipe",
            R.string.settings_ui_contrast_title to "settings_ui_contrast",
            R.string.settings_ui_motion_enter to SettingsUiMotionPreferences.KEY_ENTER,
            R.string.settings_ui_motion_return to SettingsUiMotionPreferences.KEY_RETURN,
            R.string.settings_ui_motion_duration to SettingsUiMotionPreferences.KEY_DURATION,
            R.string.settings_ui_motion_predictive to SettingsUiMotionPreferences.KEY_PREDICTIVE
        )
        for ((title, key) in expected) {
            assertEquals(context.getString(title), key, entries.singleOrNull { it.titleRes == title }?.preferenceKey)
        }
        for (entry in entries.filter { it.preferenceKey != null }) {
            assertEquals(entry.title(context), expected[entry.titleRes], entry.preferenceKey)
        }
    }

    @Test
    fun `手工挂载的定位键在目标页中实际存在`() {
        // 只进入 CREATED，构造 Preference 树，不启动页面的后台服务和滚动逻辑。
        val host = Robolectric.buildActivity(FragmentActivity::class.java)
        host.get().setTheme(SettingsUiPreferences.themeResource(context))
        host.create()
        try {
            val input = SettingsRoute.SettingsGroup(SettingsGroupSpecs.ID_INPUT)
            val pages = mapOf(
                input to SettingsGroupFragment().apply { arguments = bundleOf("id" to input.id) },
                SettingsRoute.RimeDataUpdates to RimeDataUpdatesFragment(),
                SettingsRoute.VirtualKeyboard to KeyboardSettingsFragment(),
                SettingsRoute.SettingsUiAppearance to SettingsUiAppearanceFragment(),
                SettingsRoute.SettingsUiMotion to SettingsUiMotionFragment()
            )
            for ((target, page) in pages) {
                host.get().supportFragmentManager.beginTransaction().add(page, null).commitNow()
                val keys = entries.filter { it.route == target }.mapNotNull { it.preferenceKey }
                assertTrue(target.toString(), keys.isNotEmpty())
                for (key in keys) {
                    assertTrue("$target 缺少 $key", page.findPreference<Preference>(key) != null)
                }
            }
        } finally {
            host.destroy()
        }
    }

    private fun ManagedPreferenceUi<*>.titleRes(): Int = when (this) {
        is ManagedPreferenceUi.Switch -> title
        is ManagedPreferenceUi.StringSet -> title
        is ManagedPreferenceUi.StringList<*> -> title
        is ManagedPreferenceUi.VoiceInputList -> title
        is ManagedPreferenceUi.EditTextInt -> title
        is ManagedPreferenceUi.EditTextString -> title
        is ManagedPreferenceUi.SeekBarInt -> title
        is ManagedPreferenceUi.TwinSeekBarInt -> title
        is ManagedThemePreferenceUi -> title
        else -> error("未审计的 UI 类型：$this")
    }
}
