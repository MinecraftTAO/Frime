/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import org.fcitx.fcitx5.android.data.theme.IconTheme
import org.fcitx.fcitx5.android.input.action.ButtonRegistry
import org.fcitx.fcitx5.android.input.keyboard.MacroStep
import org.fcitx.fcitx5.android.input.voice.js.JsAppButtonBinding
import org.fcitx.fcitx5.android.ui.main.settings.assistant.layout.LayoutAssistantPatch
import org.fcitx.fcitx5.android.ui.main.settings.icon.getDefaultIconResForSlot
import org.fcitx.fcitx5.android.input.status.StatusAreaEntry
import org.junit.Assert.*
import org.junit.Test

class ButtonsLayoutConfigTest {
    @Test fun staticActionsHaveUniqueIdsAndCompleteIconAndAssistantCatalogs() {
        val ids = ButtonRegistry.entries.map { it.action.id }
        val all = ids + ButtonRegistry.system.keys
        assertEquals(all.size, all.toSet().size)
        assertEquals(ids.toSet(), LayoutAssistantPatch.appIds)
        assertTrue("text_processing" in LayoutAssistantPatch.appIds)
        val slots = ButtonRegistry.entries.flatMap { (action) ->
            listOfNotNull(action.iconSlot, action.iconSlotAlt, action.iconSlotActive)
        } + ButtonRegistry.appIcons.values.map { it.slot }
        assertEquals(slots.size, slots.toSet().size)
        assertEquals(slots.toSet(), IconTheme.TOOLBAR_SLOTS.toSet())
        slots.forEach { assertNotEquals(it, 0, getDefaultIconResForSlot(it)) }
    }

    @Suppress("DEPRECATION")
    @Test fun unifiedAndLegacyDefaultsKeepTheirDistinctOrders() {
        val toolbar = listOf("undo", "redo", "cursor_move", "floating_toggle", "clipboard")
        val status = listOf("theme", "reload_config", "virtual_keyboard", "one_handed_keyboard")
        assertEquals(toolbar, KawaiiBarButtonsConfig.default().buttons.map { it.id })
        assertEquals(status, StatusAreaButtonsConfig.default().buttons.map { it.id })
        val config = ButtonsLayoutConfig.default()
        assertEquals(toolbar + "theme_toggle", config.kawaiiBarButtons.map { it.id })
        assertEquals(listOf("theme", "icon_theme") + status.drop(1), config.statusAreaButtons.map { it.id })
        assertEquals(listOf("input_method_options"), ButtonRegistry.fixedStatus.map { it.id })
        assertTrue(ButtonRegistry.configurable.none { it.id in ButtonRegistry.fixedIds })
    }

    @Test fun oldMixedLayoutSurvivesSnapshotDecodingAndPasswordFiltering() {
        val parser = UserJsonConfigStore.parser
        val json = parser.parseToJsonElement("""{
            "kawaiiBarButtons":[{"id":"more"},{"id":"group_1","tapFirst":true,"members":[
                {"id":"voice_input"},{"id":"js_app:js:today-foxy/today","icon":"file:today.png"}]}],
            "statusAreaButtons":[{"id":"custom_1","macroSteps":[{"type":"app_action","id":"undo"}]},
                {"id":"voice_input"},{"id":"input_method_options"}]
        }""")
        val layout = parser.decodeFromJsonElement<ButtonsLayoutConfig>(json)
        val folder = layout.kawaiiBarButtons.visibleButtons(password = false).single()
        assertTrue(folder.tapFirst)
        assertEquals("voice_input", folder.cover.id)
        val filtered = layout.kawaiiBarButtons.visibleButtons(password = true).single()
        assertFalse(filtered.tapFirst)
        assertEquals("file:today.png", filtered.members.single().icon)
        assertEquals(JsAppButtonBinding.Target("js:today-foxy", "today"), JsAppButtonBinding.decode(filtered.cover.id))
        assertEquals(listOf("custom_1", "voice_input"), layout.statusAreaButtons.visibleButtons(false).map { it.id })
        assertEquals(listOf(MacroStep.AppAction("undo")), layout.statusAreaButtons.visibleButtons(true).single().macroSteps)
    }

    @Test fun unresolvedFirstMemberKeepsTheStatusFolderAccessibleWithoutRedirectingATap() {
        val first = ConfigurableButton("custom_cleared", text = "清")
        val folder = ConfigurableButton("group", members = listOf(first, ConfigurableButton("undo")), tapFirst = true)
        val entry = StatusAreaEntry.Folder(folder, "Folder", null)
        assertNull(entry.tapTarget)
        assertEquals("清", entry.displayText)
        assertEquals("undo", entry.button.members.last().id)
    }

    @Test fun folderRetainsBindingAndNeverRedirectsAHiddenFirstAction() {
        val voice = ConfigurableButton("voice_input")
        val app = ConfigurableButton("js_app:js:example/tool", icon = "file:tool.png")
        val folder = ConfigurableButton("group_1", members = listOf(voice, app), tapFirst = true)
        val saved = ButtonsLayoutConfig(listOf(folder), emptyList(), kawaiiBarPosition = 27)
        val restored = Json.decodeFromString<ButtonsLayoutConfig>(Json.encodeToString(saved))
        assertEquals(saved, restored)
        assertEquals(listOf(folder), restored.displayedKawaiiBarButtons())
        val visible = restored.displayedKawaiiBarButtons(password = true).single()
        assertEquals(listOf(app), visible.members)
        assertFalse(visible.tapFirst)
        assertTrue(ButtonsLayoutConfig(emptyList(), listOf(folder)).displayedKawaiiBarButtons().isEmpty())
    }

    @Test fun invalidMembersNeverExposeFixedControlsOrNestedFolders() {
        val button = ConfigurableButton("undo")
        val inner = ConfigurableButton("group_2", members = listOf(button))
        val folder = ConfigurableButton("group_1", members = listOf(inner, ConfigurableButton("hide_keyboard"),
            ConfigurableButton("input_method_options"), button, button))
        assertEquals(listOf(button), listOf(folder).visibleButtons().single().members)
        assertTrue(listOf(folder.copy(members = listOf(inner))).visibleButtons().isEmpty())
    }

    @Test fun removingTheDayNightControlSurvivesSavingAndReloading() {
        val config = ButtonsLayoutConfig.default().let { original ->
            original.copy(kawaiiBarButtons = original.kawaiiBarButtons.filterNot { it.id == "theme_toggle" })
        }
        val restored = Json.decodeFromString<ButtonsLayoutConfig>(Json.encodeToString(config))
        assertEquals(listOf("undo", "redo", "cursor_move", "floating_toggle", "clipboard"),
            restored.displayedKawaiiBarButtons().map { it.id })
    }

    @Test fun movingTheDayNightControlToStatusDoesNotCreateAnotherToolbarIcon() {
        val config = ButtonsLayoutConfig.default().let { original ->
            original.copy(kawaiiBarButtons = original.kawaiiBarButtons.filterNot { it.id == "theme_toggle" },
                statusAreaButtons = original.statusAreaButtons + ConfigurableButton("theme_toggle", text = "☀"))
        }
        val restored = Json.decodeFromString<ButtonsLayoutConfig>(Json.encodeToString(config))
        assertFalse(restored.displayedKawaiiBarButtons().any { it.id == "theme_toggle" })
        assertEquals(1, restored.statusAreaButtons.count { it.id == "theme_toggle" })
        assertEquals("☀", restored.statusAreaButtons.last().text)
    }

    @Test fun newDefaultsIncludeTheControlAndLegacyMoreDoesNotReplaceSavedButtons() {
        assertEquals(1, ButtonsLayoutConfig.default().displayedKawaiiBarButtons().count { it.id == "theme_toggle" })
        val configured = listOf(ConfigurableButton("clipboard", text = "剪"), ConfigurableButton("theme_toggle", text = "☀"))
        val config = ButtonsLayoutConfig(configured + ConfigurableButton("more"), emptyList())
        assertEquals(configured, config.displayedKawaiiBarButtons())
        assertTrue(config.copy(kawaiiBarButtons = emptyList()).displayedKawaiiBarButtons().isEmpty())
    }

    @Test fun retiredVoiceSwitchMigrationPersistsTheButtonOnce() {
        val file = java.io.File.createTempFile("buttons-layout-", ".json").apply { delete() }
        try {
            assertTrue(migrateLegacyVoiceInputButton(file))
            val migrated = Json.decodeFromString<ButtonsLayoutConfig>(file.readText())
            assertEquals(ButtonsLayoutConfig.default().kawaiiBarButtons + ConfigurableButton("voice_input"),
                migrated.kawaiiBarButtons)
            assertTrue(migrated.hasVoiceInputButton())
            val written = file.readText()
            assertTrue(migrateLegacyVoiceInputButton(file))
            assertEquals(written, file.readText())
        } finally {
            file.delete()
        }
    }

    @Test fun retiredVoiceSwitchMigrationPreservesConfiguredVoiceButtonAndMalformedFiles() {
        val configured = ButtonsLayoutConfig.default().let {
            it.copy(statusAreaButtons = it.statusAreaButtons + ConfigurableButton("voice_input", text = "语"))
        }
        val file = java.io.File.createTempFile("buttons-layout-", ".json").apply {
            writeText(Json.encodeToString(configured))
        }
        try {
            assertTrue(migrateLegacyVoiceInputButton(file))
            assertEquals(configured, Json.decodeFromString<ButtonsLayoutConfig>(file.readText()))
        } finally {
            file.delete()
        }

        val malformed = java.io.File.createTempFile("buttons-layout-", ".json").apply { writeText("{") }
        try {
            assertFalse(migrateLegacyVoiceInputButton(malformed))
            assertEquals("{", malformed.readText())
        } finally {
            malformed.delete()
        }
    }
}
