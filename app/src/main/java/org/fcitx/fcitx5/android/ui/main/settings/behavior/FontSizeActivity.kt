/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.ui.main.settings.behavior

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.preference.PreferenceManager
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.fcitx.fcitx5.android.FcitxApplication
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.input.font.FontProviders
import org.fcitx.fcitx5.android.ui.common.SettingsSlider
import org.fcitx.fcitx5.android.ui.common.SettingsUiActivity
import org.fcitx.fcitx5.android.ui.main.settings.behavior.editor.EditorUi
import org.fcitx.fcitx5.android.utils.settingsColor
import splitties.dimensions.dp
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.wrapContent

class FontSizeActivity : SettingsUiActivity() {
    private val prefs by lazy {
        PreferenceManager.getDefaultSharedPreferences((application as FcitxApplication).directBootAwareContext)
    }

    private data class FontEntry(
        val key: String,
        @StringRes val titleRes: Int,
        val sample: String,
        val defaultFontSize: Float = 20f
    )

    private val entries by lazy {
        listOf(
            FontEntry("key_main_font", R.string.font_size_entry_key_main, getString(R.string.font_size_sample_main), 23f),
            FontEntry("key_alt_font", R.string.font_size_entry_key_alt, getString(R.string.font_size_sample_alt), 10.67f),
            FontEntry("cand_font", R.string.font_size_entry_candidate, getString(R.string.font_size_sample_candidate), 20f),
            FontEntry("comment_font", R.string.font_size_entry_comment, getString(R.string.font_size_sample_comment), 14f),
            FontEntry("popup_key_font", R.string.font_size_entry_popup_key, getString(R.string.font_size_sample_popup), 18f),
            FontEntry("preedit_font", R.string.font_size_entry_preedit, getString(R.string.font_size_sample_preedit), 18f)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val toolbar = MaterialToolbar(this)
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        entries.forEach { entry ->
            val row = TextView(this).apply {
                tag = entry.key
                textSize = 16f
                minimumHeight = dp(48)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setOnClickListener { openFontSizeEditor(entry, this) }
            }
            updateRow(entry, row)
            rows.addView(row, LinearLayout.LayoutParams(rows.matchParent, rows.wrapContent).apply { bottomMargin = dp(8) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(toolbar, matchParent, wrapContent)
            addView(ScrollView(context).apply { addView(rows) }, LinearLayout.LayoutParams(matchParent, 0, 1f))
        })
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun size(entry: FontEntry): Float = FontProviders.getFontSize(entry.key, entry.defaultFontSize)

    private fun updateRow(entry: FontEntry, row: TextView) {
        val value = getString(R.string.font_size_value, formatFontSize(size(entry)))
        row.text = getString(R.string.font_size_row, getString(entry.titleRes), value)
        EditorUi.tile(row, emphasized = false, customized = prefs.contains("${entry.key}_size"))
    }

    private fun openFontSizeEditor(entry: FontEntry, row: TextView) {
        val currentSize = size(entry)
        val minSize = 8f
        val maxSize = 72f

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(8))
        }

        val seekBar = SettingsSlider(this).apply {
            max = (maxSize - minSize).toInt()
            progress = (currentSize - minSize).toInt().coerceIn(0, max)
            setPadding(0, dp(16), 0, dp(8))
        }

        val sizeDisplay = TextView(this).apply {
            textSize = 24f
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
            text = getString(R.string.font_size_value, formatFontSize(currentSize))
        }
        // The slider moves in whole sp. Keep a fractional size such as the 10.67 sp default
        // until the user actually moves it, instead of truncating it on OK.
        var pendingSize = currentSize

        val previewText = TextView(this).apply {
            text = entry.sample
            textSize = currentSize
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
        }

        val hint = TextView(this).apply {
            text = getString(R.string.font_size_editor_hint, minSize.toInt(), maxSize.toInt())
            textSize = 12f
            setTextColor(settingsColor(android.R.attr.textColorSecondary))
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }

        container.addView(seekBar)
        container.addView(sizeDisplay)
        container.addView(previewText)
        container.addView(hint)

        seekBar.setOnSeekBarChangeListener(object : SettingsSlider.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SettingsSlider, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val newSize = minSize + progress
                pendingSize = newSize
                sizeDisplay.text = getString(R.string.font_size_value, formatFontSize(newSize))
                previewText.textSize = newSize
            }
            override fun onStartTrackingTouch(seekBar: SettingsSlider) {}
            override fun onStopTrackingTouch(seekBar: SettingsSlider) {}
        })

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.font_size_editor_title, getString(entry.titleRes)))
            .setView(ScrollView(this).apply { addView(container) })
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (pendingSize != currentSize) {
                    prefs.edit().putFloat("${entry.key}_size", pendingSize).apply()
                    updateRow(entry, row)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.reset) { _, _ ->
                prefs.edit().remove("${entry.key}_size").apply()
                updateRow(entry, row)
            }
            .show()
    }

    companion object {
        internal fun formatFontSize(size: Float): String {
            if (!size.isFinite()) return size.toString()
            return java.math.BigDecimal(size.toString())
                .setScale(2, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString()
        }
    }
}
