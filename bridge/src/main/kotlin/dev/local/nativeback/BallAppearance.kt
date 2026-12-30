package dev.local.nativeback

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.WindowManager
import dev.local.nativeback.GestureStyle.Option.*
import java.lang.reflect.Method
import kotlin.math.roundToInt

internal data class BallColors(val fill: Int, val ink: Int)

internal fun ballColors(context: Context, style: GestureStyle): BallColors {
    val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    if (style.liquid()) {
        return if (style.lightGlass(night)) BallColors(Color.WHITE, Color.BLACK)
               else BallColors(Color.BLACK, Color.WHITE)
    }
    return when (style.get(PALETTE)) {
        1 -> if (night) BallColors(Color.WHITE, Color.BLACK) else BallColors(Color.BLACK, Color.WHITE)
        2 -> {
            val tone = style.rgb()
            BallColors(tone, if (Color.luminance(tone) > .179f) Color.BLACK else Color.WHITE)
        }
        else -> BallColors(
            context.getColor(if (night) android.R.color.system_secondary_container_dark
                else android.R.color.system_secondary_fixed_dim),
            context.getColor(if (night) android.R.color.system_on_secondary_container_dark
                else android.R.color.system_on_secondary_fixed)
        )
    }
}

/** A single blur region bound to the indicator's ViewRoot. No window-wide blur or pixels read back. */
internal class BallBlur private constructor(private val drawable: Drawable, private val corners: Method,
    private val radius: Method) {
    private var lastEdge = -1
    private var lastFar = -1
    private var lastRadius = -1
    fun hide() { if (drawable.isVisible) drawable.setVisible(false, false) }
    fun draw(canvas: Canvas, width: Float, halfHeight: Float, edge: Float, far: Float, pixels: Int, alpha: Float): Boolean {
        if (width <= 0f || halfHeight <= 0f || alpha <= .01f || pixels <= 0 || !canvas.isHardwareAccelerated) {
            hide()
            return false
        }
        return try {
            if (lastRadius != pixels) {
                radius.invoke(drawable, pixels)
                lastRadius = pixels
            }
            val a = edge.coerceAtLeast(0f).roundToInt()
            val b = far.coerceAtLeast(0f).roundToInt()
            if (a != lastEdge || b != lastFar) {
                corners.invoke(drawable, a.toFloat(), b.toFloat(), b.toFloat(), a.toFloat())
                lastEdge = a
                lastFar = b
            }
            val h = halfHeight.roundToInt()
            drawable.setBounds(0, -h, width.roundToInt(), h)
            drawable.alpha = (alpha * 255).roundToInt().coerceIn(0, 255)
            if (!drawable.isVisible) drawable.setVisible(true, false)
            drawable.draw(canvas)
            true
        } catch (_: Exception) { hide(); false }
    }
    companion object {
        fun attach(view: View): BallBlur? = runCatching {
            if (!view.isAttachedToWindow ||
                view.context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled != true)
                return null
            val root = View::class.java.getMethod("getViewRootImpl").invoke(view) ?: return null
            val drawable = root.javaClass.getMethod("createBackgroundBlurDrawable").invoke(root) as Drawable
            drawable.setVisible(false, false)
            val type = drawable.javaClass
            type.getMethod("setColor", Int::class.javaPrimitiveType).invoke(drawable, Color.TRANSPARENT)
            val f = Float::class.javaPrimitiveType
            BallBlur(drawable, type.getMethod("setCornerRadius", f, f, f, f),
                type.getMethod("setBlurRadius", Int::class.javaPrimitiveType))
        }.getOrNull()
    }
}
