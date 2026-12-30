/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.candidates

import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.widget.TextView

internal fun paintAt(view: TextView, position: Int): TextPaint = TextPaint(view.paint).apply {
    // Robolectric's Paint copy can lose the system typeface. Seed the base style
    // before applying spans so an unintended typeface override is still observable.
    typeface = view.typeface
    color = view.currentTextColor
    (view.text as? Spanned)?.getSpans(position, position + 1, CharacterStyle::class.java)?.forEach {
        it.updateDrawState(this)
    }
}
