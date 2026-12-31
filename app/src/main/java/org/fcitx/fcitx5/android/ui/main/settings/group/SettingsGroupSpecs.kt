/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2026 Fcitx5 for Android Contributors
 */

package org.fcitx.fcitx5.android.ui.main.settings.group

import android.app.Activity
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.ui.main.settings.SettingsRoute
import org.fcitx.fcitx5.android.ui.main.settings.behavior.TextKeyboardLayoutProfileManagerActivity
import org.fcitx.fcitx5.android.ui.main.settings.search.SettingsCatalog

/** 分组内一条目的跳转目标。 */
sealed interface SettingsGroupAction {
    data class Route(val route: SettingsRoute) : SettingsGroupAction
    data class Launch(val activityClass: Class<out Activity>) : SettingsGroupAction
}

/** 分组内一条设置入口。 */
data class SettingsGroupEntry(
    @StringRes val title: Int,
    @DrawableRes val icon: Int,
    @StringRes val summary: Int? = null,
    val action: SettingsGroupAction,
    @StringRes val sectionTitle: Int? = null,
    val singleLineSummary: Boolean = false
) {
    companion object {
        fun route(
            @StringRes title: Int,
            @DrawableRes icon: Int,
            route: SettingsRoute,
            @StringRes summary: Int? = null,
            @StringRes sectionTitle: Int? = null,
            singleLineSummary: Boolean = false
        ) = SettingsGroupEntry(title, icon, summary, SettingsGroupAction.Route(route), sectionTitle,
            singleLineSummary)

        fun activity(
            @StringRes title: Int,
            @DrawableRes icon: Int,
            activityClass: Class<out Activity>,
            @StringRes summary: Int? = null,
            @StringRes sectionTitle: Int? = null,
            singleLineSummary: Boolean = false
        ) = SettingsGroupEntry(title, icon, summary, SettingsGroupAction.Launch(activityClass),
            sectionTitle, singleLineSummary)
    }
}

/**
 * 设置首页的一级分组。
 *
 * 设计说明：分组页用**一张规格表 + 一个通用 Fragment** 实现，而不是为每个分组
 * 各写一个 Fragment——分组的全部内容就是「若干条带图标的跳转入口」，没有各自
 * 独有的状态或逻辑，建多个几乎相同的类只会增加维护面。
 *
 * 分组成立的标准是「用户想调某样东西时会怎么找」，而不是「代码里存在哪个类」。
 * 注意「键盘」一组没有出现在这里：它直接复用既有的 VirtualKeyboard 页
 * （那边已是五个子分组的列表），另建一个分组页只会产生两个重复入口。
 */
data class SettingsGroupSpec(
    val id: String,
    @StringRes val title: Int,
    @StringRes val summary: Int,
    @DrawableRes val icon: Int,
    /** 条目在页面上的显示顺序。需要 Context 是因为 rime 配置页的标题要参与路由参数。 */
    val entries: (Context) -> List<SettingsGroupEntry>
)

object SettingsGroupSpecs {

    /** Additional tool in the existing keyboard editors group; the quick selector stays. */
    val keyboardLayoutManager = SettingsGroupEntry.activity(
        R.string.text_keyboard_layout_manage_title,
        R.drawable.ic_baseline_keyboard_24,
        TextKeyboardLayoutProfileManagerActivity::class.java
    )

    const val ID_INPUT = "input"
    const val ID_APPEARANCE = "appearance"
    const val ID_CONVENIENCE = "convenience"
    const val ID_RIME_DATA_UPDATES = "rime-data-updates"

    internal val all: List<SettingsGroupSpec> get() = SettingsCatalog.groups

    fun find(id: String): SettingsGroupSpec? = all.firstOrNull { it.id == id }
}
