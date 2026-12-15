package ar.instinct.ar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView

/**
 * The address bar of a browser window: a rounded pill with a lock at its leading edge and the
 * address of the page in it.
 *
 * It sits in a band at the top of the window's content rectangle with the page below it, which is
 * how the reference's browser window is laid out: tabs, then the address, then the page. The bar is
 * left to right even though the interface is Arabic, because an address is, and because that is
 * where the lock reads as a lock rather than as decoration.
 */
class AddressBarView(context: Context) : FrameLayout(context) {

    private val lock = LockGlyph(context)
    private val label = TextView(context)

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        label.apply {
            textSize = 12.5f
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setPadding(dp(28), 0, dp(10), 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            textDirection = View.TEXT_DIRECTION_LTR
        }
        lock.layoutParams = LayoutParams(dp(15), dp(15), Gravity.CENTER_VERTICAL or Gravity.LEFT).apply {
            leftMargin = dp(8)
        }
        addView(lock)
        addView(label)
        show("", light = true)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /** Shows the address of the page on screen, in the material of the chrome around it. */
    fun show(url: String, light: Boolean) {
        val host = hostOf(url)
        if (host.isNotEmpty() && host != label.text) Log.i(TAG, "address $host")
        label.text = host
        label.setTextColor(if (light) 0xFF1B1B1F.toInt() else 0xFFF2F2F4.toInt())
        lock.tint(if (light) 0xFF6E6E76.toInt() else 0xFFB9B9C0.toInt())
        background = GradientDrawable().apply {
            cornerRadius = dp(15).toFloat()
            setColor(if (light) 0xFFEDEDF1.toInt() else 0xFF1D1D22.toInt())
            setStroke(1, if (light) 0x1F000000 else 0x33FFFFFF)
        }
    }

    /** The part of an address a browser shows: the host, without the scheme or the path. */
    private fun hostOf(url: String): String {
        if (url.isBlank()) return ""
        val withoutScheme = url.substringAfter("://", url)
        val host = withoutScheme.substringBefore('/').substringBefore('?')
        return if (host.isBlank()) url else host
    }

    private companion object {
        const val TAG = "InstinctAddress"
    }

    /** A small padlock: a body and a shackle, drawn rather than typed as a character. */
    private class LockGlyph(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0xFF6E6E76.toInt()
        }
        private val body = RectF()

        fun tint(color: Int) {
            paint.color = color
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val bodyW = w * 0.62f
            val bodyH = h * 0.46f
            body.set((w - bodyW) / 2f, h - bodyH, (w + bodyW) / 2f, h)
            canvas.drawRoundRect(body, 1.6f, 1.6f, paint)
            val shackle = RectF(body.left + bodyW * 0.16f, body.top - bodyH * 0.95f, body.right - bodyW * 0.16f, body.top + bodyH * 0.35f)
            canvas.drawArc(shackle, 180f, 180f, false, paint)
        }
    }
}
