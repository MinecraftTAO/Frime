/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.candidates

import androidx.preference.PreferenceManager
import org.fcitx.fcitx5.android.FcitxApplication
import org.fcitx.fcitx5.android.input.font.FontProviders
import org.junit.rules.ExternalResource

class CandidateFontSizes : ExternalResource() {
    private val prefs by lazy {
        PreferenceManager.getDefaultSharedPreferences(FcitxApplication.getInstance().directBootAwareContext)
    }
    private lateinit var original: Map<String, Float?>

    override fun before() {
        original = listOf("cand_font_size", "comment_font_size").associateWith { prefs.all[it] as? Float }
        publish(20f, 12f)
    }

    fun publish(body: Float = 28f, comment: Float = 18f) {
        prefs.edit().putFloat("cand_font_size", body).putFloat("comment_font_size", comment).apply()
        FontProviders.markNeedsRefresh()
    }

    override fun after() {
        prefs.edit().apply {
            original.forEach { (key, value) ->
                if (value == null) remove(key) else putFloat(key, value)
            }
        }.apply()
        FontProviders.markNeedsRefresh()
    }
}
