/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.font

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import org.fcitx.fcitx5.android.FcitxApplication

/** Only size overrides are configurable. Android handles glyph fallback. */
object FontProviders : SharedPreferences.OnSharedPreferenceChangeListener {
    const val DEFAULT_COMMENT_FONT_SIZE = 14f
    const val DEFAULT_CANDIDATE_FONT_SIZE = 20f
    private val keys = setOf("key_main_font_size", "key_alt_font_size",
        "cand_font_size", "comment_font_size", "popup_key_font_size", "preedit_font_size")
    private val generation = AtomicLong()
    private val refreshPending = AtomicBoolean()
    val fontGeneration: Long get() = generation.get()

    private val prefs by lazy {
        PreferenceManager.getDefaultSharedPreferences(FcitxApplication.getInstance().directBootAwareContext)
            .also { it.registerOnSharedPreferenceChangeListener(this) }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?) {
        if (key == null || key in keys) markNeedsRefresh()
    }

    fun markNeedsRefresh() {
        generation.incrementAndGet()
        refreshPending.set(true)
    }

    fun checkAndClearRefreshFlag() = refreshPending.getAndSet(false)

    private fun size(key: String): Float? = try {
        prefs.getFloat(key, Float.NaN).takeIf { it in 8f..72f }
    } catch (_: ClassCastException) {
        null
    }

    fun getFontSize(key: String, default: Float): Float = size("${key}_size") ?: default

    fun hasCustomFontSizes() = keys.any { size(it) != null }

    fun commentFontSizePx(context: Context): Int =
        (getFontSize("comment_font", DEFAULT_COMMENT_FONT_SIZE) *
            context.resources.displayMetrics.scaledDensity).roundToInt()
}
