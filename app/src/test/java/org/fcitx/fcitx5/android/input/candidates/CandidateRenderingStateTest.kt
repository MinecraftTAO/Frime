/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.input.candidates

import android.app.Activity
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.view.View
import android.view.ViewGroup
import org.fcitx.fcitx5.android.FcitxApplication
import org.fcitx.fcitx5.android.core.CandidateWord
import org.fcitx.fcitx5.android.data.theme.ThemePreset
import org.fcitx.fcitx5.android.input.AutoScaleTextView
import org.fcitx.fcitx5.android.input.candidates.floating.LabeledCandidateItemUi
import org.fcitx.fcitx5.android.input.font.FontProviders
import org.fcitx.fcitx5.android.ui.main.settings.behavior.editor.EditorApplicationShadow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], application = FcitxApplication::class, shadows = [EditorApplicationShadow::class])
class CandidateRenderingStateTest {
    @get:Rule val sizes = CandidateFontSizes()

    @Test fun plainHighlightKeepsTextAndUpdatesColors() = fixture { ui, text ->
        for (comment in listOf("", " \t\n")) {
            ui.updateCandidate(CandidateWord("1", "candidate", comment))
            layout(ui)
            val original = text.text
            assertFalse(text.isLayoutRequested)
            for (active in listOf(true, false, true)) {
                ui.setActive(active)
                assertFalse("Color changes must not invalidate text metrics", text.isLayoutRequested)
                assertFalse("Highlight background must not invalidate layout", ui.root.isLayoutRequested)
                assertSame("Highlight must retain the displayed text and spans", original, text.text)
                assertEquals(
                    if (active) ui.theme.genericActiveForegroundColor else ui.theme.candidateTextColor,
                    text.currentTextColor,
                )
            }
        }
    }

    @Test fun commentedHighlightRetainsMeasuredBoundsWithoutRelayout() = fixture { ui, text ->
        ui.updateCandidate(CandidateWord("1", "body", "comment", true))
        layout(ui)
        val width = text.measuredWidth
        val original = text.text
        for (active in listOf(true, false, true)) {
            ui.setActive(active)
            assertSame(original, text.text)
            assertFalse(text.isLayoutRequested)
            assertFalse(ui.root.isLayoutRequested)
            assertEquals(width, text.measuredWidth)
            val expected = if (active) ui.theme.genericActiveForegroundColor else ui.theme.candidateCommentColor
            assertEquals(expected, paintAt(text, 5).color)
            assertEquals(text.typeface, paintAt(text, 5).typeface)
        }
    }

    @Test fun commentAndBlankTransitionsKeepBodyAndCommentColors() = fixture { ui, text ->
        for (comment in listOf("", "comment", " \t", "comment", "")) {
            for (active in listOf(false, true, false)) {
                ui.setActive(active)
                ui.updateCandidate(CandidateWord("1", "body", comment, true))
                assertEquals(if (comment.isBlank()) "body" else "body comment", text.text.toString())
                val foreground = if (active) ui.theme.genericActiveForegroundColor else ui.theme.candidateTextColor
                assertEquals(foreground, paintAt(text, 0).color)
                if (comment.isNotBlank()) {
                    val commentPaint = paintAt(text, 5)
                    assertEquals(
                        if (active) ui.theme.genericActiveForegroundColor else ui.theme.candidateCommentColor,
                        commentPaint.color,
                    )
                    assertEquals(text.typeface, commentPaint.typeface)
                }
            }
        }
    }

    @Test fun plainFontSizeRefreshInvalidatesMetricsAndKeepsContent() = fixture { ui, text ->
        ui.updateCandidate(CandidateWord("1", "MMMMMMMM", ""))
        layout(ui)
        val original = text.text
        sizes.publish(28f, 18f)
        ui.refreshFontSizesIfNeeded()
        assertEquals(28f * text.resources.displayMetrics.scaledDensity, text.textSize, 0.01f)
        assertEquals(original.toString(), text.text.toString())
        assertTrue("Size changes must still remeasure", text.isLayoutRequested)
    }

    @Test fun commentFontSizeRefreshRebuildsMetricsEvenWithUnchangedText() = fixture { ui, text ->
        ui.updateCandidate(CandidateWord("1", "body", "comment", true))
        val before = text.text
        sizes.publish(20f, 18f)
        ui.refreshFontSizesIfNeeded()
        assertEquals(before.toString(), text.text.toString())
        val commentPaint = paintAt(text, 5)
        assertEquals(text.typeface, commentPaint.typeface)
        assertEquals(FontProviders.commentFontSizePx(text.context).toFloat(), commentPaint.textSize, 0.01f)
    }

    @Test fun floatingCandidateReappliesSizesOnlyOnGenerationChange() = fixture { ui, _ ->
        var setups = 0
        val floating = LabeledCandidateItemUi(ui.ctx, ui.theme, {
            setups++
            textSize = FontProviders.getFontSize("cand_font", 20f)
        }, 0f)
        val word = CandidateWord("", "body", "comment", true)
        val text = floating.root
        val systemTypeface = text.typeface
        floating.update(word, false)
        floating.update(word, true)
        assertEquals(1, setups)
        val oldCommentSize = paintAt(text, 5).textSize
        sizes.publish()
        floating.update(word, true)
        assertEquals(2, setups)
        assertEquals(28f * text.resources.displayMetrics.scaledDensity, text.textSize, 0.01f)
        val comment = paintAt(text, 5)
        assertTrue(comment.textSize > oldCommentSize)
        assertEquals(systemTypeface, comment.typeface)
    }

    private fun fixture(block: (CandidateItemUi, AutoScaleTextView) -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val ui = CandidateItemUi(controller.get(), ThemePreset.MaterialLight)
            controller.get().setContentView(ui.root)
            val text = (ui.root.getChildAt(0) as ViewGroup).getChildAt(0) as AutoScaleTextView
            block(ui, text)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun layout(ui: CandidateItemUi) {
        ui.root.measure(View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY))
        ui.root.layout(0, 0, 500, 100)
    }

    private fun paintAt(text: android.widget.TextView, position: Int): TextPaint = TextPaint(text.paint).apply {
        color = text.currentTextColor
        (text.text as? Spanned)?.getSpans(position, position + 1, CharacterStyle::class.java)?.forEach {
            it.updateDrawState(this)
        }
    }
}
