/* SPDX-License-Identifier: LGPL-2.1-or-later */
package org.fcitx.fcitx5.android.ui.main.stats

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.View
import org.fcitx.fcitx5.android.utils.settingsColor
import java.text.NumberFormat

class StatsChartView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private data class BarText(val text: String, val textSize: Float, val x: Float, val baseline: Float)
    internal data class Bar(val label: String, val count: Long, val fraction: Float, val bounds: RectF, val stacked: Boolean)
    private data class Entry(val label: String, val count: Long)
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var entries = emptyList<Entry>()
    private var bars = emptyList<Bar>()
    private var barDetails = emptyList<BarText>()
    var emptyText: CharSequence = ""
        set(value) { field = value; updateAccessibility(); invalidate() }
    var accessibilityTitle: CharSequence = ""
        set(value) { field = value; updateAccessibility() }

    fun setDistribution(values: Map<String, Long>) {
        entries = validCounts(values).entries.take(64).map { Entry(it.key, it.value) }
        changed()
    }

    internal fun barLayoutSnapshot() = bars.map { it.copy(bounds = RectF(it.bounds)) }

    private fun validCounts(values: Map<String, Long>) = values.filter { (label, count) ->
        label.isNotBlank() && label.length <= 128 && label.none(Char::isISOControl) && count >= 0
    }

    private fun changed() { updateAccessibility(); arrange(); requestLayout(); invalidate() }

    private fun updateAccessibility() {
        val number = NumberFormat.getIntegerInstance()
        val details = if (entries.isEmpty()) emptyText.toString()
            else entries.joinToString("\n") { "${it.label}: ${number.format(it.count)}" }
        contentDescription = listOf(accessibilityTitle.toString(), details).filter(String::isNotBlank).joinToString("\n")
    }

    private fun lineHeight() = maxOf(dp(52), 36 * resources.displayMetrics.scaledDensity)
    private fun barHeight(entry: Entry, availableWidth: Float): Pair<Float, Boolean> {
        paint.typeface = Typeface.DEFAULT
        paint.textSize = 13 * resources.displayMetrics.scaledDensity
        val numberWidth = paint.measureText(NumberFormat.getIntegerInstance().format(entry.count) + " · 100%")
        val stacked = numberWidth + minOf(paint.measureText(entry.label), dp(60)) + dp(12) > availableWidth
        return (if (stacked) maxOf(lineHeight(), paint.fontSpacing * 2 + dp(26)) else lineHeight()) to stacked
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val naturalWidth = dp(320).toInt()
        val wantedWidth = resolveSize(naturalWidth, widthMeasureSpec)
        val availableWidth = (wantedWidth - paddingLeft - paddingRight - 2 * dp(2)).coerceAtLeast(0f)
        val body = if (entries.isEmpty()) lineHeight() else entries.sumOf { barHeight(it, availableWidth).first.toDouble() }.toFloat()
        val wanted = (body + paddingTop + paddingBottom + dp(16)).toInt()
        setMeasuredDimension(wantedWidth, resolveSize(wanted, heightMeasureSpec))
        arrange()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { arrange() }
    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        // This callback also runs while View resolves relative padding. Reading padding
        // here would re-enter that resolution; the next measurement rebuilds geometry.
        requestLayout(); invalidate()
    }
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        changed()
    }

    private fun arrange() {
        bars = emptyList(); barDetails = emptyList()
        val availableWidth = (measuredWidth - paddingLeft - paddingRight - 2 * dp(2)).coerceAtLeast(0f)
        if (availableWidth <= 0) return
        var top = paddingTop + dp(8)
        val total = entries.sumOf { it.count.toDouble() }
        bars = entries.map { entry ->
            val (rowHeight, stacked) = barHeight(entry, availableWidth)
            val box = RectF(paddingLeft + dp(2), top, measuredWidth - paddingRight - dp(2), top + rowHeight)
            top = box.bottom
            Bar(entry.label, entry.count, if (total > 0) (entry.count / total).toFloat() else 0f, box, stacked)
        }
        barDetails = bars.map { layoutBarDetail(it) }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bars.isNotEmpty()) drawBars(canvas)
        else drawEmpty(canvas)
    }

    private fun drawBars(canvas: Canvas) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val palette = intArrayOf(context.settingsColor(androidx.appcompat.R.attr.colorPrimary),
            context.settingsColor(com.google.android.material.R.attr.colorSecondary), context.settingsColor(com.google.android.material.R.attr.colorTertiary))
        bars.forEachIndexed { index, bar ->
            paint.typeface = Typeface.DEFAULT
            paint.textSize = 13 * resources.displayMetrics.scaledDensity
            paint.color = context.settingsColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
            val detail = barDetails[index]
            paint.textSize = detail.textSize
            val detailWidth = paint.measureText(detail.text)
            paint.textSize = 13 * resources.displayMetrics.scaledDensity
            val labelWidth = if (bar.stacked) bar.bounds.width() else bar.bounds.width() - detailWidth - dp(12)
            val label = TextUtils.ellipsize(bar.label, paint, labelWidth.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
            val baseline = bar.bounds.top - paint.fontMetrics.ascent
            canvas.drawText(label, if (rtl) bar.bounds.right - paint.measureText(label) else bar.bounds.left, baseline, paint)
            paint.textSize = detail.textSize
            canvas.drawText(detail.text, detail.x, detail.baseline, paint)
            val track = RectF(bar.bounds.left, bar.bounds.bottom - dp(14), bar.bounds.right, bar.bounds.bottom - dp(6))
            paint.color = context.settingsColor(com.google.android.material.R.attr.colorSurfaceContainerHighest)
            canvas.drawRoundRect(track, dp(4), dp(4), paint)
            val fill = RectF(track)
            if (rtl) fill.left = fill.right - fill.width() * bar.fraction else fill.right = fill.left + fill.width() * bar.fraction
            paint.color = palette[index % palette.size]
            canvas.drawRoundRect(fill, dp(4), dp(4), paint)
        }
    }

    private fun percentFormatter() = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }
    private fun minimumFrequencyTextSize() = 10 * resources.displayMetrics.scaledDensity

    private fun layoutBarDetail(bar: Bar): BarText {
        paint.typeface = Typeface.DEFAULT
        paint.textSize = 13 * resources.displayMetrics.scaledDensity
        val baseline = bar.bounds.top - paint.fontMetrics.ascent + if (bar.stacked) paint.fontSpacing else 0f
        val percentage = percentFormatter().format(bar.fraction)
        val raw = "${NumberFormat.getIntegerInstance().format(bar.count)} · $percentage"
        val detail = TextUtils.ellipsize(raw, paint, bar.bounds.width().coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
        val ink = Rect()
        paint.getTextBounds(detail, 0, detail.length, ink)
        val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) bar.bounds.left - minOf(0, ink.left)
            else bar.bounds.right - maxOf(paint.measureText(detail), ink.right.toFloat())
        return BarText(detail, paint.textSize, x, baseline)
    }

    private fun drawEmpty(canvas: Canvas) {
        paint.typeface = Typeface.DEFAULT
        paint.textSize = 14 * resources.displayMetrics.scaledDensity
        paint.color = context.settingsColor(com.google.android.material.R.attr.colorOnSurfaceVariant)
        val label = TextUtils.ellipsize(emptyText, paint, (width - paddingLeft - paddingRight).toFloat().coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
        canvas.drawText(label, (width - paint.measureText(label)) / 2, (height - paint.ascent() - paint.descent()) / 2, paint)
    }

    private fun dp(value: Int) = value * resources.displayMetrics.density
}
