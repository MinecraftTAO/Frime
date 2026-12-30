/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.action

import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.input.voice.js.JsAppButtonBinding.Target

/** Static metadata only: safe to read before unlock, without loading plugins or preferences. */
internal object ButtonRegistry {
    enum class Area { Toolbar, Status }

    // The action itself owns identity, resources, slots and runtime behavior. Null order hides
    // a row from that picker without invalidating saved actions (e.g. settings_input_methods).
    data class Entry(
        val action: ButtonAction,
        val macroOrder: Int?,
        val toolbar: Boolean = false,
        val statusOrder: Int? = null,
        val fixed: Boolean = false,
        val defaultArea: Area? = null,
        val legacyDefault: Boolean = false,
        val macroLabel: Int = action.defaultLabelRes,
        val layoutAllowed: Boolean = true,
    )

    val entries = listOf(
        Entry(UndoAction, macroOrder = 22, toolbar = true, defaultArea = Area.Toolbar, legacyDefault = true),
        Entry(RedoAction, macroOrder = 23, toolbar = true, defaultArea = Area.Toolbar, legacyDefault = true),
        Entry(CursorMoveAction, macroOrder = 13, toolbar = true, defaultArea = Area.Toolbar, legacyDefault = true),
        Entry(FloatingToggleAction, macroOrder = 14, toolbar = true, defaultArea = Area.Toolbar, legacyDefault = true),
        Entry(SplitKeyboardAction, macroOrder = 15, toolbar = true),
        Entry(ClipboardAction, macroOrder = 8, toolbar = true, defaultArea = Area.Toolbar, legacyDefault = true),
        Entry(VoiceInputAction, macroOrder = 9, toolbar = true),
        Entry(AiAssistantAction, macroOrder = 10, toolbar = true),
        Entry(TextProcessingAction, macroOrder = 11, toolbar = true, statusOrder = 9),
        Entry(JsToolsAction, macroOrder = 12, toolbar = true),
        Entry(ThemeToggleAction, macroOrder = 2, toolbar = true, defaultArea = Area.Toolbar),
        Entry(RandomThemeAction, macroOrder = 3, toolbar = true, statusOrder = 3),
        Entry(LanguageSwitchAction, macroOrder = 16, statusOrder = 1),
        Entry(ThemeAction, macroOrder = 1, statusOrder = 2, defaultArea = Area.Status, legacyDefault = true),
        Entry(IconThemeAction, macroOrder = 4, statusOrder = 4, defaultArea = Area.Status),
        Entry(InputMethodOptionsAction, macroOrder = 21, statusOrder = 5, fixed = true),
        Entry(ReloadConfigAction, macroOrder = 19, statusOrder = 6, defaultArea = Area.Status, legacyDefault = true),
        Entry(VirtualKeyboardAction, macroOrder = 5, statusOrder = 7, defaultArea = Area.Status, legacyDefault = true),
        Entry(OneHandedKeyboardAction, macroOrder = 20, statusOrder = 8, defaultArea = Area.Status, legacyDefault = true),
        Entry(BrowseUserDataDirAction, macroOrder = 7),
        Entry(SettingsGlobalOptionsAction, macroOrder = 24),
        Entry(SettingsInputMethodsAction, macroOrder = null),
        Entry(SettingsCandidatesWindowAction, macroOrder = 25),
        Entry(SettingsClipboardSettingsAction, macroOrder = 26),
        Entry(SettingsSymbolSettingsAction, macroOrder = 27),
        Entry(SettingsInputStatsAction, macroOrder = 28),
        Entry(SettingsJsPluginsAction, macroOrder = 29),
        Entry(SettingsSchemeUpdatesAction, macroOrder = 30),
        Entry(SettingsDataBackupAction, macroOrder = 31),
        Entry(SettingsAdvancedAction, macroOrder = 32),
        Entry(SettingsDeveloperAction, macroOrder = 33),
        Entry(SettingsAboutAction, macroOrder = 34),
        Entry(SettingsLicenseAction, macroOrder = 35),
        Entry(EditTextKeyboardLayoutAction, macroOrder = 36),
        Entry(TextKeyboardLayoutFileSelectAction, macroOrder = 37),
        Entry(TextKeyboardLayoutProfilesAction, macroOrder = 38),
        Entry(SwitchInputMethodAction, macroOrder = 17),
        Entry(RimeSchemaMenuAction, macroOrder = 18),
        Entry(MoreAction, macroOrder = 6, fixed = true, macroLabel = R.string.macro_editor_app_action_more),
    )
    val byId = entries.associateBy { it.action.id }
    val toolbar = entries.filter { it.toolbar }.map { it.action }
    val status = entries.filter { it.statusOrder != null }.sortedBy { it.statusOrder }.map { it.action }
    val fixedStatus = status.filter { byId.getValue(it.id).fixed }
    val configurable = (toolbar + status).distinctBy { it.id }.filterNot { byId.getValue(it.id).fixed }
    val layoutIds = entries.filter { it.layoutAllowed }.map { it.action.id }.toSet()
    val macroIds = entries.filter { it.macroOrder != null }.sortedBy { it.macroOrder }.map { it.action.id } +
        MacroRoute.entries.filter { it.offered }.map { it.id }

    fun macroLabel(id: String): Int? = byId[id]?.macroLabel ?: MacroRoute.fromId(id)?.label

    // The deprecated split layouts predate theme_toggle and icon_theme. New defaults
    // must not leak into the legacy migration path.
    fun defaults(area: Area, legacy: Boolean = false) = entries
        .filter { it.defaultArea == area && (!legacy || it.legacyDefault) }
        .map { it.action.id }

    data class SystemButton(val id: String, val icon: Int, val label: Int) {
        val slot = "system.$id"
    }
    val toggle = SystemButton("toolbar_toggle", MoreAction.defaultIcon, R.string.status_area)
    val hide = SystemButton("hide_keyboard", R.drawable.ic_baseline_arrow_drop_down_24, R.string.hide_keyboard)
    val system = listOf(toggle, hide).associateBy { it.id }
    val fixedIds = system.keys + entries.filter { it.fixed }.map { it.action.id }

    data class AppIcon(val slot: String, val icon: Int)
    private fun app(plugin: String, id: String, icon: Int) = Target(plugin, id) to AppIcon("toolbar.js_app.$id", icon)
    val appIcons = mapOf(
        app("js:youdao-free-translate", "youdao_translate", R.drawable.ic_youdao_24),
        app("js:bilibili-translate", "bilibili_translate", R.drawable.ic_bilibili_24),
        app("js:zdic-foxy", "zdic_lookup", R.drawable.ic_zdic_24),
        app("js:baidu-baike-foxy", "baidu_baike", R.drawable.ic_baidu_baike_24),
        app("js:today-foxy", "today", R.drawable.ic_today_24),
    )
    val toolbarIcons = buildMap {
        ButtonRegistry.entries.forEach { (action) ->
            action.iconSlot?.let { put(it, action.defaultIcon) }
            action.iconSlotAlt?.let { put(it, action.defaultIconAlt ?: action.defaultIcon) }
            action.iconSlotActive?.let { put(it, action.defaultIcon) }
            if (action == JsToolsAction) appIcons.values.forEach { put(it.slot, it.icon) }
        }
    }
}

/** Non-button macro destinations, all credential-protected and excluded from layout patches. */
internal enum class MacroRoute(val id: String, val label: Int, val offered: Boolean = true) {
    Addons("addon_list", R.string.rime_settings, offered = false),
    Buttons("edit_buttons", R.string.edit_buttons),
    Calibration("split_keyboard_calibration", R.string.split_keyboard_calibration_title),
    WebEditor("web_editor_bridge", R.string.web_editor_bridge_title);

    companion object {
        fun fromId(id: String) = entries.find { it.id == id }
    }
}
