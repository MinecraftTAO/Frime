/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.ui.main.stats

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import org.fcitx.fcitx5.android.FcitxApplication
import org.fcitx.fcitx5.android.data.prefs.SettingsUiPreferences
import org.fcitx.fcitx5.android.ui.main.settings.behavior.editor.EditorApplicationShadow
import org.fcitx.fcitx5.android.utils.settingsColor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h800dp-mdpi", application = FcitxApplication::class,
    shadows = [EditorApplicationShadow::class])
class StatsVisualsTest {
    private fun host(dark: Boolean = false, fontScale: Float = 1f, block: (Activity, Context) -> Unit) {
        RuntimeEnvironment.setFontScale(fontScale)
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val context = SettingsUiPreferences.themedContext(activity, SettingsUiPreferences.read(activity).copy(
                mode = if (dark) SettingsUiPreferences.MODE_DARK else SettingsUiPreferences.MODE_LIGHT,
                palette = SettingsUiPreferences.PALETTE_COMPAT, followKeyboardTheme = false))
            block(activity, context)
        } finally { controller.get().finish(); controller.pause().stop().destroy(); RuntimeEnvironment.setFontScale(1f) }
    }

    private fun attach(activity: Activity, view: View, width: Int = 320, height: Int? = null) {
        if (view.parent == null) activity.setContentView(view)
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height ?: 2000, if (height == null) View.MeasureSpec.AT_MOST else View.MeasureSpec.EXACTLY))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        assertTrue(view.isAttachedToWindow)
    }

    private fun assertCloudGeometry(cloud: WordCloudView) {
        val words = cloud.layoutSnapshot()
        assertTrue("The cloud should place actual words", words.isNotEmpty())
        assertTrue(words.size <= 64)
        for ((index, word) in words.withIndex()) {
            assertTrue(word.bounds.toString(), RectF(0f, 0f, cloud.width.toFloat(), cloud.height.toFloat()).contains(word.bounds))
            assertTrue(word.textSize > 0)
            words.drop(index + 1).forEach { next ->
                assertFalse("${word.word} intersects ${next.word}", RectF.intersects(word.bounds, next.bounds))
            }
        }
    }

    @Test fun cloudIsDeterministicBoundedAndAccessibleWithoutRecordingOrderArtifacts() = host { activity, context ->
        val input = (0 until 90).associate { "词${(0x4E00 + it).toChar()}" to (it + 1L) }
        val cloud = WordCloudView(context).apply { accessibilityTitle = "字词频次"; setWords(input) }
        attach(activity, cloud, height = 280)
        assertCloudGeometry(cloud)
        val before = cloud.layoutSnapshot()
        cloud.setWords(input.entries.reversed().associate { it.toPair() })
        assertEquals(before, cloud.layoutSnapshot())
        assertTrue(cloud.contentDescription.toString().contains("词${(0x4E00 + 89).toChar()}: 90"))
        assertFalse(cloud.contentDescription.toString().contains("词一: 1\n"))
        assertEquals(64, cloud.contentDescription.toString().lineSequence().count { ": " in it })
        cloud.setWords(mapOf("" to 8L, "坏\n词" to 9L, "负数" to -1L, "零" to 0L))
        cloud.emptyText = "还没有字词记录"
        assertTrue(cloud.layoutSnapshot().isEmpty())
        assertTrue(cloud.contentDescription.toString().contains("还没有字词记录"))
    }

    @Test fun cloudWeightsAndInkSurviveDarkModeLargeTextAndNarrowRtlLayouts() {
        for ((name, dark, scale) in listOf(Triple("light", false, 1f), Triple("dark", true, 1f), Triple("large-rtl", false, 1.6f))) {
            host(dark, scale) { activity, context ->
                val cloud = WordCloudView(context).apply {
                    layoutDirection = if (scale > 1) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    setWords(linkedMapOf("输入" to 200L, "你好" to 80L, "生活" to 1L, "学习" to 30L,
                        "世界" to 22L, "中文" to 12L, "明天" to 9L, "键盘" to 6L, "𠮷" to 3L))
                }
                attach(activity, cloud, if (scale > 1) 240 else 320, 280)
                assertCloudGeometry(cloud)
                val words = cloud.layoutSnapshot().associateBy { it.word }
                assertTrue(words.getValue("输入").bold)
                assertTrue(words.getValue("输入").textSize > words.getValue("生活").textSize)
                val pixels = render(cloud)
                try {
                    val background = context.settingsColor(com.google.android.material.R.attr.colorSurfaceContainer)
                    val ink = IntArray(pixels.width * pixels.height)
                    pixels.getPixels(ink, 0, pixels.width, 0, 0, pixels.width, pixels.height)
                    assertTrue("The actual view must draw text", ink.count { it != background } > 100)
                    save(pixels, "word-cloud-$name")
                } finally { pixels.recycle() }
                attach(activity, cloud, 200, 220)
                assertCloudGeometry(cloud)
            }
        }
    }

    @Test fun distributionHandlesLargeCountsAndDrawsFromTheReadingDirection() = host { activity, context ->
        val chart = StatsChartView(context)
        chart.setDistribution(linkedMapOf("第一项" to Long.MAX_VALUE, "第二项" to Long.MAX_VALUE, "零" to 0L))
        attach(activity, chart)
        val bars = chart.barLayoutSnapshot()
        assertEquals(listOf("第一项", "第二项", "零"), bars.map { it.label })
        assertEquals(0.5f, bars[0].fraction, 0.0001f)
        assertEquals(0.5f, bars[1].fraction, 0.0001f)
        assertEquals(0f, bars[2].fraction, 0f)
        chart.setDistribution(linkedMapOf("单字" to 1L, "双字词" to 3L))
        attach(activity, chart)
        val y = (chart.barLayoutSnapshot().first().bounds.bottom - 10).toInt()
        val primary = context.settingsColor(androidx.appcompat.R.attr.colorPrimary)
        val ltr = render(chart)
        try { assertEquals(primary, ltr.getPixel(20, y)); assertNotEquals(primary, ltr.getPixel(300, y)); save(ltr, "distribution-ltr") }
        finally { ltr.recycle() }
        chart.layoutDirection = View.LAYOUT_DIRECTION_RTL
        attach(activity, chart)
        val rtl = render(chart)
        try { assertEquals(primary, rtl.getPixel(300, y)); assertNotEquals(primary, rtl.getPixel(20, y)); save(rtl, "distribution-rtl") }
        finally { rtl.recycle() }
    }

    @Test fun narrowLargeTextDistributionMovesLongValuesOntoTheirOwnLine() = host(fontScale = 1.6f) { activity, context ->
        val chart = StatsChartView(context).apply {
            setDistribution(linkedMapOf("完整分布名称" to Long.MAX_VALUE, "另一项" to 1L))
        }
        attach(activity, chart, width = 240)
        val first = chart.barLayoutSnapshot().first()
        assertTrue(first.stacked)
        assertTrue(first.bounds.height() >= 70)
        assertTrue(chart.contentDescription.toString().contains("完整分布名称"))
        render(chart).also { try { save(it, "distribution-large") } finally { it.recycle() } }
    }

    private fun render(view: View): Bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        canvas.drawColor(view.context.settingsColor(com.google.android.material.R.attr.colorSurfaceContainer))
        view.draw(canvas)
    }

    private fun save(bitmap: Bitmap, name: String) {
        val root = System.getenv("INPUT_STATS_PREVIEW_DIR") ?: return
        File(root, "$name.png").apply { parentFile!!.mkdirs() }.outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
