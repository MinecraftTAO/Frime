/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */

package org.fcitx.fcitx5.android.ui.main.settings.search

import android.app.Activity
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.ui.main.settings.SettingsRoute
import org.fcitx.fcitx5.android.ui.main.settings.behavior.FontSizeActivity
import org.fcitx.fcitx5.android.ui.main.settings.behavior.KeyboardGroupFragment
import org.fcitx.fcitx5.android.ui.main.settings.behavior.PopupEditorActivity
import org.fcitx.fcitx5.android.ui.main.settings.behavior.TextKeyboardLayoutEditorActivity
import org.fcitx.fcitx5.android.ui.main.settings.group.SettingsGroupAction
import org.fcitx.fcitx5.android.ui.main.settings.group.SettingsGroupEntry
import org.fcitx.fcitx5.android.ui.main.settings.group.SettingsGroupSpec
import org.fcitx.fcitx5.android.ui.main.settings.group.SettingsGroupSpecs
import org.fcitx.fcitx5.android.ui.main.settings.icon.IconThemeListActivity
import org.fcitx.fcitx5.android.ui.main.settings.voice.JsVoicePluginsActivity

/**
 * 一条可被搜索到的设置项。
 *
 * 设计取舍：这里是一张**静态目录**，而不是运行时反射遍历 PreferenceScreen。
 * 原因是本项目的设置项分散在三种载体上：ManagedPreference（AppPrefs/ThemePrefs）、
 * Fcitx 引擎动态生成的配置树、以及若干独立 Activity。静态目录能用同一套结构
 * 覆盖这三者，并且可以给条目补上「同义词 / 英文别名」，让用户搜「键盘高度」
 * 或「height」「jianti」都能命中——这是反射遍历做不到的。
 *
 * 分组入口与独立页面均在 [SettingsCatalog] 声明。
 */
data class SettingsSearchEntry(
    /** 条目标题，直接复用该设置项自己的字符串资源，避免两处文案漂移。 */
    @StringRes val titleRes: Int,
    /** 面包屑（所属层级），用于结果行副标题以及在无标题命中时兜底匹配。 */
    val pathRes: List<Int>,
    /** 同义词与英文别名，全部小写；仅参与匹配，不展示。 */
    val keywords: List<String> = emptyList(),
    /** 跳转目标之一：导航图内的路由。 */
    val route: SettingsRoute? = null,
    /** 跳转目标之二：独立 Activity（如图标主题列表）。 */
    val activityClass: Class<out Activity>? = null,
    /**
     * 目标页内要滚动定位到的偏好键。
     *
     * 为空表示「只跳页、不定位」——包括两类情况：目标是分组页/列表页（没有具体项），
     * 以及目标项是个纯动作（如「导出用户数据」，它没有偏好键可寻）。
     *
     * 键随条目声明，不从偏好存储读取。
     */
    val preferenceKey: String? = null
) {
    private var cachedLocale: String? = null
    private var cachedSearchText = ""

    internal fun searchText(context: Context, locale: String): String {
        if (cachedLocale != locale) {
            cachedSearchText = "${title(context)} ${path(context)} ${keywords.joinToString(" ")}".lowercase(Locale.ROOT)
            cachedLocale = locale
        }
        return cachedSearchText
    }

    /** 面包屑文本，如「Android · 虚拟键盘」。 */
    fun path(context: Context): String =
        pathRes.joinToString(" · ") { context.getString(it) }

    /** 标题文本。 */
    fun title(context: Context): String = context.getString(titleRes)

    /**
     * 是否命中查询串。命中范围＝标题 ∪ 面包屑 ∪ 别名。
     * 把面包屑也纳入匹配，是为了让「键盘」这类层级词能带出该页下的全部子项。
     *
     * 匹配规则本体在 [SettingsSearchQuery]（纯函数、有单测），这里只负责拼接待匹配文本。
     */
    fun matches(context: Context, query: String): Boolean =
        SettingsSearchQuery.matches(
            "${title(context)} ${path(context)} ${keywords.joinToString(" ")}",
            query
        )
}

object SettingsSearchIndex {
    fun entries(context: Context): List<SettingsSearchEntry> = SettingsCatalog.entries(context)

    /**
     * 按查询串过滤目录。
     *
     * [entries] 由调用方缓存并传入：目录是静态的，没必要每敲一个字都重建一遍。
     */
    fun filter(
        context: Context,
        entries: List<SettingsSearchEntry>,
        query: String
    ): List<SettingsSearchEntry> {
        val terms = SettingsSearchQuery.terms(query)
        if (terms.isEmpty()) return emptyList()
        val locale = ConfigurationCompat.getLocales(context.resources.configuration).toLanguageTags()
        return entries.filter { SettingsSearchQuery.matchesNormalized(it.searchText(context, locale), terms) }
    }
}

/** 声明顺序即搜索结果顺序。分组页另按 Placement.order 排列，不从面包屑推断归属。 */
internal object SettingsCatalog {
    private data class Group(val id: String, @DrawableRes val icon: Int, @StringRes val summary: Int)

    private data class Placement(
        val groupId: String,
        val order: Int,
        @DrawableRes val icon: Int,
        @StringRes val summary: Int? = null,
        @StringRes val sectionTitle: Int? = null,
        // 旧分组页仍跳独立子页；搜索则在合并后的 Rime 页内定位区块。
        val legacyRoute: ((Context) -> SettingsRoute)? = null
    )

    private class Item(
        @StringRes val title: Int,
        val pathRes: List<Int>,
        val keywords: List<String>,
        val route: SettingsRoute? = null,
        val activityClass: Class<out Activity>? = null,
        val preferenceKey: String? = null,
        val group: Group? = null,
        val placement: Placement? = null,
        val contextRoute: ((Context) -> SettingsRoute)? = null,
        @StringRes val keywordRes: Int? = null
    ) {
        private fun resolveRoute(context: Context): SettingsRoute? =
            contextRoute?.invoke(context) ?: route ?: group?.let { SettingsRoute.SettingsGroup(it.id) }

        fun search(context: Context) = SettingsSearchEntry(
            title, pathRes, keywordRes?.let { keywords + context.getString(it) } ?: keywords,
            resolveRoute(context), activityClass, preferenceKey
        )

        fun entry(context: Context): SettingsGroupEntry {
            val ui = requireNotNull(placement)
            val action = if (activityClass != null) {
                SettingsGroupAction.Launch(activityClass)
            } else {
                SettingsGroupAction.Route(ui.legacyRoute?.invoke(context) ?: requireNotNull(resolveRoute(context)))
            }
            return SettingsGroupEntry(title, ui.icon, ui.summary, action, ui.sectionTitle)
        }
    }

    private const val LAYOUT = KeyboardGroupFragment.GROUP_LAYOUT
    private const val BEHAVIOR = KeyboardGroupFragment.GROUP_BEHAVIOR
    private const val FEEDBACK = KeyboardGroupFragment.GROUP_FEEDBACK
    private const val TOOLBAR = KeyboardGroupFragment.GROUP_TOOLBAR
    private const val CANDIDATE = KeyboardGroupFragment.GROUP_CANDIDATE
    private const val VOICE = KeyboardGroupFragment.GROUP_VOICE

    /** 复用同一份面包屑列表，避免每行都建一个新 List。 */
    private val P_ANDROID = listOf(R.string.settings_search_group_android)
    private val P_KEYBOARD = listOf(R.string.settings_search_group_android, R.string.settings_group_keyboard)
    private val P_THEME = listOf(R.string.settings_search_group_android, R.string.theme)
    private val P_ADVANCED = listOf(R.string.settings_search_group_android, R.string.advanced)
    private val P_DATA = listOf(R.string.settings_search_group_android, R.string.settings_group_data)
    private val P_APPEARANCE =
        listOf(R.string.settings_search_group_android, R.string.settings_group_appearance)
    private val P_CONVENIENCE =
        listOf(R.string.settings_search_group_android, R.string.settings_group_convenience)
    private val P_INPUT =
        listOf(R.string.settings_search_group_android, R.string.settings_group_input)
    /** 「中州韵引擎」：首页的引擎设置与方案更新入口。 */
    private val P_RIME =
        listOf(R.string.settings_search_group_android, R.string.settings_home_category_rime_engine)
    private val P_RIME_MERGED = P_RIME + R.string.settings_home_rime_data_updates
    private val P_RIME_DATA = P_RIME_MERGED + R.string.settings_rime_section_data
    private val P_SCHEME = P_RIME_MERGED + R.string.wanxiang_group
    private val P_CANDIDATES =
        listOf(R.string.settings_search_group_android, R.string.candidates_window)

    private fun keyboard(group: Int) = SettingsRoute.KeyboardGroup(group)

    private val items = listOf(
        Item(
            R.string.stats_title, P_CONVENIENCE,
            listOf("统计", "字词云", "词云", "字云", "速度", "statistics", "word cloud"),
            activityClass = org.fcitx.fcitx5.android.ui.main.stats.InputStatsActivity::class.java,
            placement = Placement(
                SettingsGroupSpecs.ID_CONVENIENCE, 4, R.drawable.ic_baseline_list_alt_24,
                summary = R.string.stats_summary
            )
        ),

        Item(
            R.string.settings_home_rime_data_updates, P_RIME,
            listOf("rime data", "方案资源", "数据部署", "update and deploy", "方案与资源更新"),
            route = SettingsRoute.RimeDataUpdates,
            group = Group(
                SettingsGroupSpecs.ID_RIME_DATA_UPDATES, R.drawable.ic_baseline_sync_24, R.string.settings_home_rime_data_updates_summary
            )
        ),
        Item(
            R.string.settings_rime_section_data, P_RIME_MERGED,
            listOf("rime", "中州韵引擎设置", "Rime 数据与部署", "用户数据目录", "导入方案", "干净部署", "clean deploy"),
            route = SettingsRoute.RimeDataUpdates, preferenceKey = "UserDataDir",
            placement = Placement(
                SettingsGroupSpecs.ID_RIME_DATA_UPDATES, 1, R.drawable.ic_settings_folder_manage,
                summary = R.string.rime_data_management_summary,
                legacyRoute = { SettingsRoute.rimeData(it) }
            )
        ),
        Item(
            R.string.direct_rime_redeploy, P_RIME_DATA, listOf("重新部署", "增量部署", "deploy"),
            route = SettingsRoute.RimeDataUpdates, preferenceKey = "DeployAction"
        ),
        Item(
            R.string.direct_rime_sync_user_dictionary, P_RIME_DATA, listOf("同步用户词典", "用户词库", "sync"),
            route = SettingsRoute.RimeDataUpdates, preferenceKey = "SynchronizeAction"
        ),
        Item(
            R.string.rime_clean_deploy, P_RIME_DATA, listOf("干净部署", "清理", "build", "clean deploy"),
            route = SettingsRoute.RimeDataUpdates, preferenceKey = "rime_clean_deploy"
        ),
        Item(
            R.string.direct_rime_preedit_mode, P_INPUT, listOf("preedit", "候选预览", "编码"),
            route = SettingsRoute.SettingsGroup(SettingsGroupSpecs.ID_INPUT), preferenceKey = "PreeditMode"
        ),
        Item(
            R.string.use_single_rime_session, P_INPUT,
            listOf(
                "single session", "session", "会话", "单一会话", "跨应用", "复用", "上下文",
                "方案", "开关", "schema", "rime", "中州韵"
            ),
            route = SettingsRoute.SettingsGroup(SettingsGroupSpecs.ID_INPUT),
            preferenceKey = "use_single_rime_session"
        ),
        Item(
            R.string.start_in_chinese_mode, P_INPUT,
            listOf(
                "start in chinese", "default chinese", "chinese mode", "默认中文", "启动中文",
                "每次", "英文模式", "ASCII", "ascii_mode", "中英文", "rime", "中州韵"
            ),
            route = SettingsRoute.SettingsGroup(SettingsGroupSpecs.ID_INPUT),
            preferenceKey = "start_in_chinese_mode"
        ),
        Item(
            R.string.rime_resource_imports, P_RIME, listOf("词库管理", "方案词库与资源", "滤镜数据", "辅助码数据", "resource imports"),
            activityClass = org.fcitx.fcitx5.android.ui.main.settings.im.RimeResourceImportsActivity::class.java
        ),
        Item(
            R.string.rime_engine_variants_title, P_RIME,
            listOf("rime engine", "引擎变体", "中州韵引擎变体", "引擎切换", "librime", "evo", "so", "插件引擎"),
            activityClass = org.fcitx.fcitx5.android.ui.main.settings.im.RimeEngineManagerActivity::class.java
        ),
        Item(
            R.string.user_dictionaries, P_RIME,
            listOf("用户词管理", "用户学习词与同步", "用户词典", "备份词典", "导入用户词", "导出用户词", "同步 ID", "user dictionaries"),
            activityClass = org.fcitx.fcitx5.android.ui.main.settings.im.RimeUserDictionariesActivity::class.java
        ),
        Item(
            R.string.rime_assistant_title, P_RIME_DATA,
            listOf("rime ai", "ai assistant", "rime助手", "配置助手", "方案诊断", "yaml", "custom"),
            activityClass = org.fcitx.fcitx5.android.ui.main.settings.assistant.rime.RimeAssistantActivity::class.java
        ),
        Item(
            R.string.rime_schema_selector_title, P_RIME,
            listOf("启用的输入方案", "方案选项", "EVO", "schema", "input types", "输入类型", "双拼", "自然码", "小鹤",
                "键盘套装", "候选数量", "page_size", "辅助码", "模糊音", "prisms"),
            contextRoute = { SettingsRoute.inputSchemes(it) }
        ),
        Item(
            R.string.wanxiang_group, P_RIME_MERGED,
            listOf("rime scheme updates", "方案更新", "万象更新", "自定义更新"),
            route = SettingsRoute.RimeDataUpdates, preferenceKey = "wanxiang_update",
            placement = Placement(
                SettingsGroupSpecs.ID_RIME_DATA_UPDATES, 0, R.drawable.ic_baseline_sync_24,
                summary = R.string.settings_home_rime_scheme_updates_summary,
                legacyRoute = { SettingsRoute.RimeSchemeUpdates }
            )
        ),


        /* ===== 首页一级分组本身 ===== */
        Item(
            R.string.settings_group_input, P_ANDROID,
            listOf("input", "输入", "候选"),
            group = Group(
                SettingsGroupSpecs.ID_INPUT, R.drawable.ic_status_rime, R.string.settings_group_input_summary
            )
        ),
        Item(
            R.string.settings_group_appearance, P_ANDROID,
            listOf("appearance", "外观", "waiguan", "主题", "美化"),
            group = Group(
                SettingsGroupSpecs.ID_APPEARANCE, R.drawable.ic_baseline_palette_24, R.string.settings_group_appearance_summary
            )
        ),
        Item(
            R.string.settings_group_convenience, P_ANDROID,
            listOf("convenience", "便捷", "bianjie", "工具"),
            group = Group(
                SettingsGroupSpecs.ID_CONVENIENCE, R.drawable.ic_clipboard, R.string.settings_group_convenience_summary
            )
        ),
        Item(
            R.string.text_editing, P_CONVENIENCE,
            listOf("text editing", "文本编辑", "编辑器", "foxy", "滑动", "触控板"),
            route = SettingsRoute.TextEditing,
            placement = Placement(
                SettingsGroupSpecs.ID_CONVENIENCE, 1, R.drawable.ic_cursor_move
            )
        ),
        Item(
            R.string.text_editing_style, P_CONVENIENCE,
            listOf("text editing style", "编辑风格", "默认风格", "Foxy滑动风格"),
            route = SettingsRoute.TextEditing,
            preferenceKey = "text_editing_style"
        ),
        Item(
            R.string.text_editing_cursor_step, P_CONVENIENCE,
            listOf("cursor step", "光标步长", "触控板步长", "dp"),
            route = SettingsRoute.TextEditing,
            preferenceKey = "text_editing_cursor_step_dp"
        ),
        Item(
            R.string.text_editing_cursor_long_press_delay, P_CONVENIENCE,
            listOf("long press delay", "长按延迟", "选取延迟", "ms"),
            route = SettingsRoute.TextEditing,
            preferenceKey = "text_editing_cursor_long_press_delay"
        ),
        Item(
            R.string.keyboard_modes_title, P_KEYBOARD,
            listOf("floating", "one hand", "split", "浮动", "单手", "分体", "fudong", "danshou", "fenti", "拖动"),
            route = SettingsRoute.KeyboardModes
        ),
        Item(
            R.string.floating_keyboard_enabled, P_KEYBOARD,
            listOf("floating", "浮动键盘", "fudong"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "floating_mode_enabled"
        ),
        Item(
            R.string.auto_floating_landscape, P_KEYBOARD,
            listOf("auto floating", "landscape floating", "横屏浮动", "横屏自动浮动", "hengping"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "auto_floating_landscape"
        ),
        Item(
            R.string.floating_move_handle_auto_hide, P_KEYBOARD,
            listOf("auto hide move handle", "floating handle", "自动隐藏", "移动把手"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "auto_hide_floating_move_handle"
        ),
        Item(
            R.string.one_hand_keyboard_enabled, P_KEYBOARD,
            listOf("one hand", "单手键盘", "danshou"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "one_hand_mode_enabled"
        ),
        Item(
            R.string.one_hand_keyboard_on_right, P_KEYBOARD,
            listOf("one hand right", "靠右", "左手", "右手"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "one_hand_on_right_portrait"
        ),

        /* ===== Android：主题与外观 ===== */
        Item(
            R.string.theme, P_ANDROID,
            listOf("theme", "zhuti", "配色", "夜间", "dark", "亮色", "暗色"),
            route = SettingsRoute.Theme,
            placement = Placement(
                SettingsGroupSpecs.ID_APPEARANCE, 0, R.drawable.ic_baseline_palette_24,
                sectionTitle = R.string.settings_section_keyboard_appearance
            )
        ),
        Item(
            R.string.settings_ui_appearance, P_APPEARANCE,
            listOf("settings theme", "界面主题", "设置主题", "monet", "动态色", "md3", "material 3"),
            route = SettingsRoute.SettingsUiAppearance,
            placement = Placement(
                SettingsGroupSpecs.ID_APPEARANCE, 3, R.drawable.ic_baseline_palette_24,
                summary = R.string.settings_ui_appearance_summary,
                sectionTitle = R.string.settings_section_settings_ui
            )
        ),
        Item(
            R.string.settings_ui_mode_title, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("dark mode", "light mode", "夜间", "深色", "浅色"),
            route = SettingsRoute.SettingsUiAppearance,
            preferenceKey = "settings_ui_mode"
        ),
        Item(
            R.string.settings_ui_pure_black, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("amoled", "oled", "black", "黑色"),
            route = SettingsRoute.SettingsUiAppearance,
            preferenceKey = "settings_ui_pure_black"
        ),
        Item(
            R.string.settings_ui_follow_keyboard, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("keyboard theme colors", "键盘取色", "跟随主题", "和谐配色"),
            route = SettingsRoute.SettingsUiAppearance,
            preferenceKey = "settings_ui_follow_keyboard_theme"
        ),
        Item(
            R.string.settings_ui_dynamic_colors, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("monet", "dynamic color", "壁纸配色"),
            route = SettingsRoute.SettingsUiAppearance,
            preferenceKey = "settings_ui_dynamic_colors"
        ),
        Item(
            R.string.settings_ui_palette_title, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("palette", "accent", "手动配色", "色系"),
            route = SettingsRoute.SettingsUiAppearance,
            preferenceKey = "settings_ui_palette"
        ),
        Item(
            R.string.settings_ui_recipe_title, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("palette style", "cmf", "tonal", "色彩风格"),
            route = SettingsRoute.SettingsUiAppearance,
            preferenceKey = "settings_ui_recipe"
        ),
        Item(
            R.string.settings_ui_contrast_title, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("contrast", "可读性"),
            route = SettingsRoute.SettingsUiAppearance,
            preferenceKey = "settings_ui_contrast"
        ),
        Item(
            R.string.settings_ui_motion_title, P_APPEARANCE + R.string.settings_ui_appearance,
            listOf("animation", "motion", "gesture", "predictive back", "动画", "手势", "预测性返回"),
            route = SettingsRoute.SettingsUiMotion
        ),
        Item(
            R.string.settings_ui_motion_enter,
            P_APPEARANCE + listOf(R.string.settings_ui_appearance, R.string.settings_ui_motion_title),
            listOf("enter animation", "页面切换", "滑入", "MD3", "共享轴", "视差", "推拉"),
            route = SettingsRoute.SettingsUiMotion,
            preferenceKey = "settings_ui_motion_enter"
        ),
        Item(
            R.string.settings_ui_motion_return,
            P_APPEARANCE + listOf(R.string.settings_ui_appearance, R.string.settings_ui_motion_title),
            listOf("return animation", "back animation", "滑出", "共享轴", "视差", "推拉"),
            route = SettingsRoute.SettingsUiMotion,
            preferenceKey = "settings_ui_motion_return"
        ),
        Item(
            R.string.settings_ui_motion_duration,
            P_APPEARANCE + listOf(R.string.settings_ui_appearance, R.string.settings_ui_motion_title),
            listOf("animation duration", "动画时长", "快慢"),
            route = SettingsRoute.SettingsUiMotion,
            preferenceKey = "settings_ui_motion_duration"
        ),
        Item(
            R.string.settings_ui_motion_predictive,
            P_APPEARANCE + listOf(R.string.settings_ui_appearance, R.string.settings_ui_motion_title),
            listOf("predictive back", "gesture", "返回手势"),
            route = SettingsRoute.SettingsUiMotion,
            preferenceKey = "settings_ui_motion_predictive"
        ),
        Item(
            R.string.icon_theme, P_ANDROID,
            listOf("icon", "tubiao", "图标", "图标包"),
            activityClass = IconThemeListActivity::class.java,
            placement = Placement(
                SettingsGroupSpecs.ID_APPEARANCE, 1, R.drawable.ic_icon_theme_24,
                sectionTitle = R.string.settings_section_keyboard_appearance
            )
        ),
        Item(
            R.string.key_radius, P_THEME,
            listOf("radius", "圆角", "yuanjiao", "corner"),
            route = SettingsRoute.Theme,
            preferenceKey = "key_radius"
        ),
        Item(
            R.string.key_horizontal_margin, P_THEME,
            listOf("horizontal margin", "按键横向边距", "键间距", "左右间距"),
            route = SettingsRoute.Theme
        ),
        Item(
            R.string.key_vertical_margin, P_THEME,
            listOf("vertical margin", "按键纵向边距", "上下间距", "行距"),
            route = SettingsRoute.Theme
        ),
        Item(
            R.string.preedit_radius, P_THEME,
            listOf("preedit", "预编辑", "编码区", "输入区", "圆角", "radius", "corner"),
            route = SettingsRoute.Theme,
            preferenceKey = "preedit_radius"
        ),
        Item(
            R.string.toolbar_radius, P_THEME,
            listOf(
                "toolbar radius", "toolbar corner", "top corner", "工具栏圆角", "工具栏上方圆角",
                "顶部圆角", "工具栏", "圆角", "radius"
            ),
            route = SettingsRoute.Theme,
            preferenceKey = "toolbar_radius"
        ),
        Item(
            R.string.key_border, P_THEME,
            listOf("border", "边框", "biankuang", "描边", "stroke"),
            route = SettingsRoute.Theme,
            preferenceKey = "key_border"
        ),
        Item(
            R.string.key_border_stroke, P_THEME,
            listOf("stroke", "描边", "边框描边", "biankuangmiaobian"),
            route = SettingsRoute.Theme,
            preferenceKey = "key_border_stroke"
        ),
        Item(
            R.string.key_jelly_enable, P_THEME, listOf("柔性反馈", "按键果冻"),
            route = SettingsRoute.Theme, preferenceKey = "key_jelly_enabled",
        ),
        Item(
            R.string.key_jelly_scale, P_THEME, listOf("柔性反馈", "按键果冻"),
            route = SettingsRoute.Theme, preferenceKey = "key_jelly_scale",
        ),
        Item(
            R.string.key_jelly_duration, P_THEME, listOf("柔性反馈", "按键果冻"),
            route = SettingsRoute.Theme, preferenceKey = "key_jelly_duration",
        ),
        Item(
            R.string.key_jelly_tilt, P_THEME, listOf("柔性反馈", "按键果冻"),
            route = SettingsRoute.Theme, preferenceKey = "key_jelly_tilt",
        ),
        Item(
            R.string.key_jelly_bg_squash, P_THEME, listOf("柔性反馈", "按键果冻"),
            route = SettingsRoute.Theme, preferenceKey = "key_jelly_bg_squash",
        ),
        Item(
            R.string.special_key_oval_shape, P_THEME,
            listOf("oval", "圆形按键", "椭圆", "操作按键", "gboard"),
            route = SettingsRoute.Theme,
            preferenceKey = "special_key_oval_shape"
        ),
        Item(
            R.string.text_editing_button_radius, P_THEME,
            listOf("text editing", "文本编辑按钮", "编辑按钮圆角"),
            route = SettingsRoute.Theme,
            preferenceKey = "text_editing_button_radius"
        ),
        Item(
            R.string.clipboard_entry_radius, P_THEME,
            listOf("clipboard radius", "剪贴板圆角", "条目圆角"),
            route = SettingsRoute.Theme,
            preferenceKey = "clipboard_entry_radius"
        ),
        Item(
            R.string.candidate_bar_highlight_radius, P_THEME,
            listOf("candidate bar highlight", "候选栏高亮圆角", "候选高亮圆角", "工具栏候选圆角", "houxuanlan"),
            route = SettingsRoute.Theme,
            preferenceKey = "candidate_bar_highlight_radius"
        ),
        Item(
            R.string.aux_bar_radius, P_THEME,
            listOf("aux", "辅助栏", "辅助选择栏", "音节", "圆角", "radius", "corner"),
            route = SettingsRoute.Theme,
            preferenceKey = "aux_bar_radius"
        ),
        Item(
            R.string.candidate_bar_highlight_inset, P_THEME,
            listOf("candidate bar highlight padding", "候选栏高亮边距", "高亮边距", "工具栏候选边距"),
            route = SettingsRoute.Theme,
            preferenceKey = "candidate_bar_highlight_inset"
        ),
        Item(
            R.string.key_ripple_mode, P_THEME,
            listOf("enable key ripple effect", "spreading ripple", "in-key ripple", "按键内水波纹", "扩散水波纹", "启用按键水波纹特效", "shuibowen", "波纹", "涟漪"),
            route = SettingsRoute.Theme,
            preferenceKey = "key_ripple_mode"
        ),
        Item(
            R.string.key_effect_enable, P_THEME, listOf("打字特效", "按键特效"),
            route = SettingsRoute.Theme, preferenceKey = "key_effect_enabled",
        ),
        Item(
            R.string.key_effect_style, P_THEME, listOf("打字特效", "按键特效"),
            route = SettingsRoute.Theme, preferenceKey = "key_effect_style",
        ),
        Item(
            R.string.key_effect_speed, P_THEME, listOf("打字特效", "按键特效"),
            route = SettingsRoute.Theme, preferenceKey = "key_effect_speed",
        ),
        Item(
            R.string.key_effect_density, P_THEME, listOf("打字特效", "按键特效"),
            route = SettingsRoute.Theme, preferenceKey = "key_effect_density",
        ),
        Item(
            R.string.key_effect_custom_color_enabled, P_THEME, listOf("打字特效", "按键特效"),
            route = SettingsRoute.Theme, preferenceKey = "key_effect_custom_color_enabled",
        ),
        Item(
            R.string.key_effect_custom_color, P_THEME, listOf("打字特效", "按键特效"),
            route = SettingsRoute.Theme, preferenceKey = "key_effect_custom_color",
        ),
        Item(
            R.string.wide_key_face_icons, P_THEME,
            listOf("wide key icons", "svg", "iconSlot", "宽图标", "键面图标", "双字母"),
            route = SettingsRoute.Theme,
            preferenceKey = "wide_key_face_icons"
        ),
        Item(
            R.string.move_main_text_for_alt_label, P_THEME,
            listOf("main text", "主字符", "主标签", "副标签", "居中", "按键文字", "center"),
            route = SettingsRoute.Theme,
            preferenceKey = "move_main_text_for_alt_label"
        ),
        Item(
            R.string.show_key_alt_labels, P_THEME,
            listOf(
                "alt label", "show alt label", "副标签", "显示副标签", "隐藏副标签",
                "按键副标签", "fubiaoqian", "swipe label"
            ),
            route = SettingsRoute.Theme,
            preferenceKey = "show_key_alt_labels"
        ),
        Item(
            R.string.alt_label_on_side, P_THEME,
            listOf("alt label", "swipe label", "副标签", "侧边", "侧边显示", "fubiaoqian"),
            route = SettingsRoute.Theme,
            preferenceKey = "alt_label_on_side"
        ),
        Item(
            R.string.alt_label_side, P_THEME,
            listOf("alt label side", "副标签侧边位置", "左侧", "右侧", "left", "right"),
            route = SettingsRoute.Theme,
            preferenceKey = "alt_label_side"
        ),
        Item(
            R.string.punctuation_position, P_THEME,
            listOf("punctuation", "标点", "biaodian", "符号位置"),
            route = SettingsRoute.Theme,
            preferenceKey = "punctuation_position"
        ),
        Item(
            R.string.navbar_background, P_THEME,
            listOf("navbar", "导航栏", "daohanglan"),
            route = SettingsRoute.Theme,
            preferenceKey = "navbar_background"
        ),
        Item(
            R.string.follow_system_day_night_theme, P_THEME,
            listOf("dark mode", "夜间", "yejian", "跟随系统", "深色"),
            route = SettingsRoute.Theme,
            preferenceKey = "follow_system_dark_mode"
        ),
        Item(
            R.string.light_mode_theme, P_THEME,
            listOf("light theme", "亮色", "liangse", "日间"),
            route = SettingsRoute.Theme,
            preferenceKey = "light_mode_theme"
        ),
        Item(
            R.string.dark_mode_theme, P_THEME,
            listOf("dark theme", "暗色", "anse", "夜间"),
            route = SettingsRoute.Theme,
            preferenceKey = "dark_mode_theme"
        ),

        /* ===== Android：虚拟键盘 ===== */
        Item(
            R.string.settings_group_keyboard, P_ANDROID,
            listOf("keyboard", "jianpan", "键盘"),
            route = SettingsRoute.VirtualKeyboard
        ),
        Item(
            R.string.keyboard_category_layout, P_KEYBOARD,
            listOf("layout", "尺寸", "chicun", "高度", "边距", "大小"),
            route = keyboard(LAYOUT)
        ),
        Item(
            R.string.keyboard_height, P_KEYBOARD,
            listOf("height", "高度", "gaodu"),
            route = keyboard(LAYOUT),
            preferenceKey = "keyboard_height_percent"
        ),
        Item(
            R.string.keyboard_side_padding, P_KEYBOARD,
            listOf("side padding", "两侧边距", "边距", "宽度"),
            route = keyboard(LAYOUT),
            preferenceKey = "keyboard_side_padding"
        ),
        Item(
            R.string.keyboard_bottom_padding, P_KEYBOARD,
            listOf("bottom padding", "底部边距", "底部"),
            route = keyboard(LAYOUT),
            preferenceKey = "keyboard_bottom_padding"
        ),
        Item(
            R.string.expand_keypress_area, P_KEYBOARD,
            listOf("expand", "扩展", "按键范围", "边缘"),
            route = keyboard(LAYOUT),
            preferenceKey = "expand_keypress_area"
        ),
        Item(
            R.string.split_keyboard_enabled, P_KEYBOARD,
            listOf("split", "分体", "fenti", "折叠屏", "平板", "双手"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "split_keyboard_enabled"
        ),
        Item(
            R.string.split_keyboard_calibration_title, P_KEYBOARD,
            listOf("calibration", "校准", "阈值", "中缝", "gap"),
            route = SettingsRoute.KeyboardModes
        ),
        Item(
            R.string.split_keyboard_use_landscape_layout, P_KEYBOARD,
            listOf("landscape", "横屏", "分体横屏", "折叠屏尺寸"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "split_keyboard_use_landscape_layout"
        ),
        Item(
            R.string.split_keyboard_duplicate_middle, P_KEYBOARD,
            listOf("duplicate middle", "mirror", "中间键", "复制中间键", "双侧", "g v", "靠边字母"),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "split_keyboard_duplicate_middle"
        ),
        Item(
            R.string.split_keyboard_align_halves, P_KEYBOARD,
            listOf(
                "align", "centre", "center", "squeeze", "narrow", "gap",
                "对齐", "中缝", "居中", "压缩", "变窄", "键宽", "键宽度"
            ),
            route = SettingsRoute.KeyboardModes,
            preferenceKey = "split_keyboard_align_halves"
        ),

        Item(
            R.string.keyboard_category_behavior, P_KEYBOARD,
            listOf("behavior", "按键行为", "anjian"),
            route = keyboard(BEHAVIOR)
        ),
        Item(
            R.string.popup_on_key_press, P_KEYBOARD,
            listOf("popup", "弹出", "tiaochu", "放大"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "popup_on_key_press"
        ),
        Item(
            R.string.keyboard_long_press_delay, P_KEYBOARD,
            listOf("long press", "长按", "chang'an", "延迟", "delay"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "keyboard_long_press_delay"
        ),
        Item(
            R.string.swipe_symbol_behavior, P_KEYBOARD,
            listOf("swipe", "划动", "huadong", "上划", "下划", "符号"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "swipe_symbol_behavior"
        ),
        Item(
            R.string.stroke_gesture_enabled, P_KEYBOARD,
            listOf("stroke", "gesture", "笔画", "划动", "横竖撇捺折", "轨迹"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "stroke_gesture_enabled"
        ),
        Item(
            R.string.stroke_gesture_sensitivity, P_KEYBOARD,
            listOf("stroke", "gesture", "sensitivity", "笔画", "划动", "灵敏度", "误触", "起笔距离"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "stroke_gesture_sensitivity"
        ),
        Item(
            R.string.keep_keyboard_letters_uppercase, P_KEYBOARD,
            listOf("uppercase", "大写", "daxie"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "keep_keyboard_letters_uppercase"
        ),
        Item(
            R.string.reset_keyboard_on_focus_change, P_KEYBOARD,
            listOf("focus", "焦点", "jiaodian", "切换"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "reset_keyboard_on_focus_change"
        ),
        Item(
            R.string.space_long_press_behavior, P_KEYBOARD,
            listOf("space", "空格", "kongge", "长按"),
            keywordRes = R.string.space_behavior_input_method_picker,
            route = keyboard(BEHAVIOR),
            preferenceKey = "space_long_press_behavior"
        ),
        Item(
            R.string.space_key_label_mode, P_KEYBOARD,
            listOf("space label", "空格标签", "子模式", "submode"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "space_key_label_mode"
        ),
        Item(
            R.string.space_swipe_move_cursor, P_KEYBOARD,
            listOf("cursor", "光标", "guangbiao", "划动空格"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "space_swipe_move_cursor"
        ),
        Item(
            R.string.space_swipe_editor_caret, P_KEYBOARD,
            listOf("cursor", "光标", "编辑器", "输入框", "划动空格"),
            route = keyboard(BEHAVIOR),
            preferenceKey = "space_swipe_editor_caret"
        ),

        Item(
            R.string.keyboard_category_feedback, P_KEYBOARD,
            listOf("feedback", "反馈", "fankui", "振动", "音效", "触感"),
            route = keyboard(FEEDBACK)
        ),
        Item(
            R.string.button_haptic_feedback, P_KEYBOARD,
            listOf("haptic", "振动", "zhendong", "触感"),
            route = keyboard(FEEDBACK),
            preferenceKey = "haptic_on_keypress"
        ),
        Item(
            R.string.button_up_haptic_feedback, P_KEYBOARD,
            listOf("haptic up", "松开振动", "抬起"),
            route = keyboard(FEEDBACK),
            preferenceKey = "haptic_on_keyup"
        ),
        Item(
            R.string.haptic_on_repeat, P_KEYBOARD,
            listOf("repeat", "重复振动", "连击振动", "长按重复"),
            route = keyboard(FEEDBACK),
            preferenceKey = "haptic_on_repeat"
        ),
        Item(
            R.string.button_vibration_milliseconds, P_KEYBOARD,
            listOf("vibration", "振动时长", "时长", "毫秒"),
            route = keyboard(FEEDBACK),
            preferenceKey = "button_vibration_press_milliseconds"
        ),
        Item(
            R.string.button_vibration_amplitude, P_KEYBOARD,
            listOf("amplitude", "振幅", "振动幅度", "强度"),
            route = keyboard(FEEDBACK),
            preferenceKey = "button_vibration_press_amplitude"
        ),
        Item(
            R.string.button_sound, P_KEYBOARD,
            listOf("sound", "音效", "按键音", "anjianyin"),
            route = keyboard(FEEDBACK),
            preferenceKey = "sound_on_keypress"
        ),
        Item(
            R.string.button_sound_volume, P_KEYBOARD,
            listOf("volume", "音量", "yinliang"),
            route = keyboard(FEEDBACK),
            preferenceKey = "button_sound_volume"
        ),
        Item(
            R.string.custom_key_sound, P_KEYBOARD,
            listOf("custom sound", "自定义按键音", "导入音频"),
            route = keyboard(FEEDBACK),
            preferenceKey = "custom_key_sound"
        ),

        Item(
            R.string.keyboard_category_toolbar, P_KEYBOARD,
            listOf("toolbar", "工具栏", "gongjulan"),
            route = keyboard(TOOLBAR)
        ),
        Item(
            R.string.inline_suggestions, P_KEYBOARD,
            listOf("suggestion", "自动填充", "内嵌建议", "联想"),
            route = keyboard(TOOLBAR),
            preferenceKey = "inline_suggestions"
        ),
        // 用户想"让工具栏更高/按钮更大"时会来搜这些词。
        // 注意同义词里**保留**了「候选栏」「候选项」「候选大小」这类说法：用户想放大候选项时
        // 直觉上会这么搜，而这里的正解是先把它调高（给字腾出高度），再去「字体大小」调大
        // `cand_font`——工具栏百分比本身不再改候选字号（见 ToolbarMetrics 类注释）。
        Item(
            R.string.toolbar_height_percent, P_KEYBOARD,
            listOf(
                "toolbar size", "工具栏", "工具栏大小", "gongjulan", "size",
                "候选栏", "候选项", "候选字", "候选大小", "放大", "houxuan"
            ),
            route = keyboard(TOOLBAR),
            preferenceKey = "toolbar_height_percent"
        ),
        Item(
            R.string.toolbar_candidate_animation, P_KEYBOARD + R.string.keyboard_category_toolbar,
            listOf("工具栏动画", "候选栏动画", "滑动切换", "toolbar animation"),
            route = keyboard(TOOLBAR),
            preferenceKey = "toolbar_candidate_animation"
        ),
        // 候选栏样式已从「工具栏」拆出，2026-09-29 起只从「输入与候选」进入
        // （键盘页不再挂它，避免同一目标两条路径）。
        Item(
            R.string.keyboard_category_candidate, P_INPUT,
            listOf("candidate", "候选", "候选栏", "houxuan"),
            route = keyboard(CANDIDATE),
            placement = Placement(
                SettingsGroupSpecs.ID_INPUT, 0, R.drawable.ic_baseline_list_alt_24
            )
        ),
        Item(
            R.string.horizontal_candidate_style, P_INPUT,
            listOf("horizontal candidate", "候选栏样式", "候选宽度"),
            route = keyboard(CANDIDATE),
            preferenceKey = "horizontal_candidate_style"
        ),
        Item(
            R.string.highlight_first_candidate, P_INPUT,
            listOf("highlight", "高亮", "gaoliang", "第一个候选"),
            route = keyboard(CANDIDATE),
            preferenceKey = "highlight_first_candidate"
        ),
        Item(
            R.string.show_candidate_index_badge, P_INPUT,
            listOf("candidate index", "candidate number", "候选序号", "候选项序号", "角标"),
            route = keyboard(CANDIDATE),
            preferenceKey = "show_candidate_index_badge"
        ),
        Item(
            R.string.candidate_index_badge_position, P_INPUT,
            listOf("candidate badge position", "候选角标位置", "角标位置", "左上", "右上", "右下", "左下"),
            route = keyboard(CANDIDATE),
            preferenceKey = "candidate_index_badge_position"
        ),
        Item(
            R.string.candidate_index_badge_content, P_INPUT,
            listOf("candidate badge content", "角标内容", "从0开始", "从1开始", "选词标签", "alternative_select_labels", "select_labels"),
            route = keyboard(CANDIDATE),
            preferenceKey = "candidate_index_badge_content"
        ),
        Item(
            R.string.expanded_candidate_style, P_INPUT,
            listOf("expanded candidate", "展开候选", "候选列表"),
            route = keyboard(CANDIDATE),
            preferenceKey = "expanded_candidate_style"
        ),
        Item(
            R.string.expanded_candidate_grid_span_count, P_INPUT,
            listOf("grid span", "展开候选列数", "格子列数", "列数", "宫格"),
            route = keyboard(CANDIDATE)
        ),
        Item(
            R.string.horizontal_candidate_overflow_scroll, P_INPUT,
            listOf("candidate scroll", "候选滚动", "长候选", "候选词过长", "横向滚动"),
            route = keyboard(CANDIDATE),
            preferenceKey = "horizontal_candidate_overflow_scroll"
        ),
        // 语音是一种输入方式，已从工具栏组拆出。
        Item(
            R.string.keyboard_category_voice, P_INPUT,
            listOf("voice", "语音", "yuyin", "话筒"),
            route = keyboard(VOICE),
            placement = Placement(
                SettingsGroupSpecs.ID_INPUT, 2, R.drawable.ic_baseline_keyboard_voice_24
            )
        ),
        Item(
            R.string.preferred_voice_input, P_INPUT + R.string.keyboard_category_voice,
            listOf("voice input", "首选语音", "语音服务"),
            route = keyboard(VOICE),
            preferenceKey = "preferred_voice_input"
        ),
        Item(
            R.string.js_voice_plugins_title, P_CONVENIENCE,
            listOf(
                "js voice", "voice plugin", "api key", "import", "custom plugin",
                "JS 插件设置", "AI 助手", "LLM", "大模型", "端点", "润色", "翻译",
                "语音插件", "语音密钥", "导入插件", "自定义插件", "语音",
                "yuyin chajian", "daoru chajian", "qwen", "doubao", "通义", "千问", "豆包", "asr"
            ),
            activityClass = JsVoicePluginsActivity::class.java,
            placement = Placement(
                SettingsGroupSpecs.ID_CONVENIENCE, 3, R.drawable.ic_baseline_extension_24,
                summary = R.string.js_voice_plugins_summary
            )
        ),
        Item(
            R.string.edit_buttons, P_KEYBOARD,
            listOf("buttons", "编辑按钮", "按钮", "anniu", "排序"),
            route = keyboard(TOOLBAR)
        ),

        Item(
            R.string.keyboard_category_editors, P_KEYBOARD,
            listOf("editors", "自定义", "键盘布局自定义", "键盘自定义", "增强选项", "工具"),
            route = SettingsRoute.VirtualKeyboard,
            preferenceKey = "keyboard_editors"
        ),
        // 「弹出字符设定」2026-09-29 又移到「键盘 → 键盘布局自定义」：它编辑的是长按按键
        // 弹出的字符映射，属于键盘的内容定义，不是外观。
        // 两项都是 Activity，搜索结果直接拉起编辑器本身，不经分组页中转（少一层点击）。
        Item(
            R.string.font_size, P_APPEARANCE,
            listOf("font size", "字号", "zihao", "按键字号", "候选字号"),
            activityClass = FontSizeActivity::class.java,
            placement = Placement(
                SettingsGroupSpecs.ID_APPEARANCE, 2, R.drawable.ic_baseline_text_format_24,
                sectionTitle = R.string.settings_section_keyboard_appearance
            )
        ),
        Item(
            R.string.edit_popup_preset, P_KEYBOARD,
            listOf("popup preset", "弹出字符", "长按候选", "长按字符"),
            activityClass = PopupEditorActivity::class.java
        ),
        Item(
            R.string.edit_text_keyboard_layout, P_KEYBOARD,
            listOf("layout editor", "键盘定义", "布局编辑", "自定义键盘"),
            activityClass = TextKeyboardLayoutEditorActivity::class.java
        ),
        Item(
            SettingsGroupSpecs.keyboardLayoutManager.title, P_KEYBOARD,
            listOf("layout manager", "布局管理", "布局文件", "profile",
                "键盘定义配置", "切换配置"),
            activityClass = (SettingsGroupSpecs.keyboardLayoutManager.action as SettingsGroupAction.Launch).activityClass
        ),
        Item(
            R.string.numeric_layout_override_title, P_KEYBOARD,
            listOf("numeric", "数字键盘", "shuzi", "数字布局"),
            route = SettingsRoute.VirtualKeyboard,
            preferenceKey = "tool_numeric_layout_override"
        ),
        Item(
            R.string.web_editor_bridge_title, P_KEYBOARD,
            listOf("web editor", "在线编辑器", "网页编辑", "浏览器"),
            route = SettingsRoute.VirtualKeyboard,
            preferenceKey = "tool_web_editor_bridge"
        ),

        /* ===== Android：候选窗口 ===== */
        Item(
            R.string.candidates_window, P_ANDROID,
            listOf("candidates", "候选", "houxuan", "候选窗口"),
            route = SettingsRoute.CandidatesWindow,
            placement = Placement(
                SettingsGroupSpecs.ID_INPUT, 1, R.drawable.ic_baseline_tune_24
            )
        ),
        // 纯动作项（一次性写入一组数值），没有偏好键可定位，位置固定在页面首位。
        Item(
            R.string.candidates_preset_title, P_CANDIDATES,
            listOf("preset", "预设", "yishe", "紧凑", "标准", "宽松", "快捷"),
            route = SettingsRoute.CandidatesWindow
        ),
        Item(
            R.string.code_choice_readable, P_ANDROID,
            listOf("EVO", "pinyin", "九键", "14键", "拼音筛选", "可读标签", "输入编码"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "code_choice_readable"
        ),
        Item(
            R.string.show_candidates_window, P_ANDROID,
            listOf("candidates mode", "显示候选窗口", "悬浮候选"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "show_candidates_window"
        ),
        Item(
            R.string.candidates_font_size, P_ANDROID,
            listOf("font size", "候选字体", "字号"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "candidates_window_font_size"
        ),
        Item(
            R.string.candidates_window_radius, P_ANDROID,
            listOf("radius", "候选圆角", "圆角"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "candidates_window_radius"
        ),
        Item(
            R.string.candidates_position, P_ANDROID,
            listOf("position", "候选位置", "位置"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "virtual_keyboard_candidates_position"
        ),
        Item(
            R.string.physical_keyboard_candidates_position, P_ANDROID,
            listOf("position", "physical keyboard", "候选位置", "实体键盘", "跟随光标"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "physical_keyboard_candidates_position"
        ),
        Item(
            R.string.candidates_window_padding, P_ANDROID,
            listOf("padding", "候选边距", "内边距"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "candidates_window_padding"
        ),
        // 候选项内边距属于 AppPrefs.Candidates，由候选窗口页渲染，不在「键盘 · 候选栏样式」里。
        Item(
            R.string.candidates_padding, P_CANDIDATES,
            listOf("candidate padding", "候选项内边距", "候选间距"),
            route = SettingsRoute.CandidatesWindow
        ),
        Item(
            R.string.candidates_orientation, P_ANDROID,
            listOf("orientation", "方向", "fangxiang", "横排", "竖排", "候选排列"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "candidates_window_orientation"
        ),
        Item(
            R.string.candidates_window_min_width, P_ANDROID,
            listOf("min width", "最小宽度", "宽度", "kuandu"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "candidates_window_min_width"
        ),
        Item(
            R.string.candidate_highlight_radius, P_ANDROID,
            listOf("highlight", "高亮圆角", "选中圆角", "gaoliang"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "candidate_highlight_radius"
        ),
        Item(
            R.string.candidate_jelly_enabled, P_CANDIDATES, listOf("候选窗果冻", "柔性形变", "回弹"),
            route = SettingsRoute.CandidatesWindow, preferenceKey = "candidate_jelly_enabled",
        ),
        Item(
            R.string.candidate_jelly_move_enabled, P_CANDIDATES, listOf("候选窗果冻", "柔性形变", "回弹"),
            route = SettingsRoute.CandidatesWindow, preferenceKey = "candidate_jelly_move_enabled",
        ),
        Item(
            R.string.candidate_jelly_strength, P_CANDIDATES, listOf("候选窗果冻", "柔性形变", "回弹"),
            route = SettingsRoute.CandidatesWindow, preferenceKey = "candidate_jelly_strength",
        ),
        Item(
            R.string.candidate_jelly_duration, P_CANDIDATES, listOf("候选窗果冻", "柔性形变", "回弹"),
            route = SettingsRoute.CandidatesWindow, preferenceKey = "candidate_jelly_duration",
        ),
        Item(
            R.string.physical_keyboard_horizontal_candidate_bar, P_ANDROID,
            listOf("physical keyboard", "物理键盘", "外接键盘", "水平候选栏"),
            route = SettingsRoute.CandidatesWindow,
            preferenceKey = "physical_keyboard_horizontal_candidate_bar"
        ),

        /* ===== Android：剪贴板 ===== */
        Item(
            R.string.clipboard, P_ANDROID,
            listOf("clipboard", "剪贴板", "jiantieban", "粘贴"),
            route = SettingsRoute.Clipboard,
            placement = Placement(
                SettingsGroupSpecs.ID_CONVENIENCE, 0, R.drawable.ic_clipboard
            )
        ),
        Item(
            R.string.clipboard_listening, P_ANDROID,
            listOf("clipboard history", "记录剪贴板", "历史记录"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_enable"
        ),
        Item(
            R.string.clipboard_limit_local, P_ANDROID,
            listOf("limit", "上限", "条数", "历史上限"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_limit_local"
        ),
        Item(
            R.string.clipboard_suggestion, P_ANDROID,
            listOf("suggestion", "剪贴板提示", "推荐"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_suggestion"
        ),
        Item(
            R.string.clipboard_mask_sensitive, P_ANDROID,
            listOf("sensitive", "敏感", "mingan", "隐私", "密码"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_mask_sensitive"
        ),
        Item(
            R.string.clipboard_extract_url, P_ANDROID,
            listOf("url", "link", "网址", "链接", "提取"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_extract_url"
        ),
        Item(
            R.string.clipboard_extract_email, P_ANDROID,
            listOf("email", "mail", "电邮", "邮箱", "提取"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_extract_email"
        ),
        Item(
            R.string.clipboard_extract_ip, P_ANDROID,
            listOf("ip", "address", "地址", "提取"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_extract_ip"
        ),
        Item(
            R.string.clipboard_extract_number, P_ANDROID,
            listOf("number", "phone", "数字", "号码", "手机号", "提取"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_extract_number"
        ),
        Item(
            R.string.clipboard_return_after_paste, P_ANDROID,
            listOf("return", "粘贴后返回", "返回"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_return_after_paste"
        ),
        Item(
            R.string.clipboard_hide_favorites_in_all, P_ANDROID,
            listOf("clipboard favorites", "pinned", "剪贴板收藏", "隐藏收藏", "置顶"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_hide_favorites_in_all"
        ),
        Item(
            R.string.clipboard_limit_remote, P_ANDROID,
            listOf("remote limit", "远端上限", "同步上限", "远端条数"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_limit_remote"
        ),
        Item(
            R.string.clipboard_limit_media, P_ANDROID,
            listOf("media limit", "媒体上限", "图片上限", "媒体条数"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_limit_media"
        ),
        Item(
            R.string.clipboard_suggestion_timeout, P_ANDROID,
            listOf("timeout", "超时", "chaoshi", "提示时长"),
            route = SettingsRoute.Clipboard,
            preferenceKey = "clipboard_item_timeout"
        ),
        Item(
            R.string.clipboard_sync_settings, P_ANDROID,
            listOf("sync", "同步", "tongbu", "服务器", "局域网", "设备"),
            route = SettingsRoute.Clipboard
        ),

        /* ===== Android：表情和符号 ===== */
        Item(
            R.string.emoji_and_symbols, P_ANDROID,
            listOf("emoji", "symbol", "表情", "符号", "biaoqing", "颜文字", "kaomoji"),
            route = SettingsRoute.Symbol,
            placement = Placement(
                SettingsGroupSpecs.ID_CONVENIENCE, 2, R.drawable.ic_baseline_emoji_symbols_24
            )
        ),
        Item(
            R.string.hide_unsupported_emojis, P_ANDROID,
            listOf("unsupported emoji", "隐藏不支持", "表情兼容"),
            route = SettingsRoute.Symbol,
            preferenceKey = "hide_unsupported_emojis"
        ),
        Item(
            R.string.default_emoji_skin_tone, P_ANDROID,
            listOf("skin tone", "肤色", "fuse", "表情肤色"),
            route = SettingsRoute.Symbol,
            preferenceKey = "default_emoji_skin_tone"
        ),
        Item(
            R.string.symbol_panel_style, P_ANDROID,
            listOf(
                "panel style", "layout", "gboard", "foxy", "sidebar", "bottom bar",
                "面板风格", "风格", "布局", "左侧分组栏", "底部栏", "底栏"
            ),
            route = SettingsRoute.Symbol,
            preferenceKey = "symbol_panel_style"
        ),
        Item(
            R.string.rank_recent_symbols, P_ANDROID,
            listOf("recent symbols", "frequency", "符号调频", "最近使用"),
            route = SettingsRoute.Symbol,
            preferenceKey = "rank_recent_symbols"
        ),
        Item(
            R.string.symbol_catalog_symbols_title, P_ANDROID,
            listOf("catalog", "数据源", "符号库", "自定义符号"),
            route = SettingsRoute.Symbol
        ),
        Item(
            R.string.symbol_catalog_emoji_title, P_ANDROID,
            listOf("catalog", "数据源", "表情库", "自定义表情"),
            route = SettingsRoute.Symbol
        ),
        Item(
            R.string.symbol_catalog_kaomoji_title, P_ANDROID,
            listOf("catalog", "数据源", "颜文字库"),
            route = SettingsRoute.Symbol
        ),

        /* ===== Android：数据与备份 ===== */
        Item(
            R.string.settings_group_data, P_ANDROID,
            listOf("data", "backup", "数据", "备份", "导入导出"),
            route = SettingsRoute.DataBackup
        ),
        Item(
            R.string.export_user_data, P_DATA,
            listOf("export", "导出", "daochu", "备份"),
            route = SettingsRoute.DataBackup
        ),
        Item(
            R.string.import_user_data, P_DATA,
            listOf("import", "导入", "daoru", "恢复"),
            route = SettingsRoute.DataBackup
        ),
        Item(
            R.string.browse_user_data_dir, P_DATA,
            listOf("data dir", "用户数据目录", "文件", "目录"),
            route = SettingsRoute.DataBackup
        ),
        Item(
            R.string.webdav_sync_title,
            P_RIME + R.string.user_dictionaries,
            listOf("webdav", "用户词库", "同步", "sync", "坚果云", "nutstore", "nextcloud", "备份", "backup"),
            activityClass = org.fcitx.fcitx5.android.ui.main.settings.behavior.webdav.WebDavSyncActivity::class.java
        ),

        Item(
            R.string.scheme_update_title, P_SCHEME,
            listOf("rime", "Rime方案更新", "自定义更新", "本地方案", "批量更新", "zip", "custom update"),
            activityClass = org.fcitx.fcitx5.android.ui.main.rimeupdate.RimeSchemeUpdateActivity::class.java
        ),
        Item(
            R.string.wanxiang_update, P_SCHEME,
            listOf("wanxiang", "万象", "EVO", "DLM", "方案更新", "词库更新", "模型下载"),
            activityClass = org.fcitx.fcitx5.android.ui.main.wanxiang.WanxiangUpdateActivity::class.java
        ),
        Item(
            R.string.wanxiang_advanced, P_SCHEME,
            listOf("wanxiang settings", "万象高级设置", "拼写方案", "辅助码", "模糊音", "万象补丁"),
            activityClass = org.fcitx.fcitx5.android.ui.main.wanxiang.WanxiangAdvancedActivity::class.java
        ),

        /* ===== Android：高级 ===== */
        Item(
            R.string.advanced, P_ANDROID,
            listOf("advanced", "高级", "gaoji", "其它", "其他"),
            route = SettingsRoute.Advanced
        ),
        Item(
            R.string.ignore_sys_cursor, P_ADVANCED,
            listOf("cursor", "系统光标", "光标位置"),
            route = SettingsRoute.Advanced,
            preferenceKey = "ignore_system_cursor"
        ),
        Item(
            R.string.disable_animation, P_ADVANCED,
            listOf("animation", "动画", "donghua", "禁用动画"),
            route = SettingsRoute.Advanced,
            preferenceKey = "disable_animation"
        ),
        Item(
            R.string.ignore_system_window_insets, P_ADVANCED,
            listOf("insets", "边衬区", "windowinsets", "系统窗口"),
            route = SettingsRoute.Advanced,
            preferenceKey = "ignore_system_window_insets"
        ),
        Item(
            R.string.vivo_keypress_workaround, P_ADVANCED,
            listOf("vivo", "origin", "xiaomi", "miui", "小米", "按键检测", "重复触发", "兼容"),
            route = SettingsRoute.Advanced,
            preferenceKey = "vivo_keypress_workaround"
        ),
        Item(
            R.string.keyboard_height_percent_base, P_ADVANCED,
            listOf("height base", "高度基准", "屏幕尺寸", "真实尺寸", "计算基准"),
            route = SettingsRoute.Advanced,
            preferenceKey = "keyboard_height_percent_base"
        ),

        /* ===== 其它 ===== */
        Item(
            R.string.developer, P_ADVANCED,
            listOf("developer", "开发者", "kaifazhe", "调试"),
            route = SettingsRoute.Developer
        ),
        Item(
            R.string.real_time_logs, P_ADVANCED,
            listOf("log", "日志", "rizhi"),
            route = SettingsRoute.Developer
        ),
        // 「详细记录日志」的标题在 DeveloperFragment 里用 setTitle 直接设置（偏好本体定义在
        // AppPrefs.Internal，没有走 R.string 元数据），单独核对其定位键。
        Item(
            R.string.verbose_log, P_ADVANCED,
            listOf("verbose", "详细日志", "xiangxirizhi", "诊断", "排查"),
            route = SettingsRoute.Developer,
            preferenceKey = "verbose_log"
        ),
        Item(
            R.string.rime_engine_log, P_ADVANCED,
            listOf("rime", "librime", "engine log", "引擎日志", "yinqingrizhi", "INFO", "WARNING"),
            route = SettingsRoute.Developer,
            preferenceKey = "rime_engine_log"
        ),
        Item(
            R.string.direct_rime_restart_engine, P_ADVANCED,
            listOf("restart", "重启", "chongqi"),
            route = SettingsRoute.Developer
        ),
        Item(
            R.string.about, P_ANDROID,
            listOf("about", "关于", "guanyu", "版本"),
            route = SettingsRoute.About
        ),
        Item(
            R.string.faq, listOf(R.string.about),
            listOf("faq", "常见问题", "帮助", "疑问"),
            route = SettingsRoute.About
        ),
        Item(
            R.string.license, listOf(R.string.about),
            listOf("license", "许可", "xuke", "开源协议"),
            route = SettingsRoute.License
        )
    )

    // 只保留静态元数据；本地化关键词和导航参数在使用时按当前 Context 解析。
    val groups: List<SettingsGroupSpec> = items.mapNotNull { item ->
        val group = item.group ?: return@mapNotNull null
        val children = items.filter { it.placement?.groupId == group.id }.sortedBy { it.placement?.order }
        SettingsGroupSpec(group.id, item.title, group.summary, group.icon) { context ->
            children.map { it.entry(context) }
        }
    }

    fun entries(context: Context): List<SettingsSearchEntry> = items.map { it.search(context) }
}
