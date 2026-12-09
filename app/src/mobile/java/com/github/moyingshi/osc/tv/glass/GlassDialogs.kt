package com.github.moyingshi.osc.tv.glass

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import com.github.moyingshi.osc.tv.R
import com.google.android.material.card.MaterialCardView

/**
 * True-refraction glass for dialog windows.
 *
 * A dialog lives in its own window, so the live per-surface capture cannot
 * see the activity behind it. Instead the host activity's decor view is
 * snapshotted once when the dialog starts (0.5x scale) and fed to a static
 * [GlassSurfaceView] behind the dialog panel. The snapshot stays correct
 * while the dialog is open because dialogs are modal: nothing behind them
 * moves. The panel's own translucent fill still paints on top of the glass,
 * so the panel keeps its designed tint.
 *
 * Plain AlertDialogs (LightDialog / WebHtvAlertDialogBuilder) do not go
 * through a DialogFragment and are not covered here; they keep the API 31+
 * window background blur plus their translucent panel.
 */
object GlassDialogs {

    private const val SNAPSHOT_SCALE = 0.5f
    private const val DEFAULT_RADIUS_DP = 24f

    private val RETRY_KEY = R.id.glass_dialog_retry_tag

    /** Attaches snapshot glass behind the panel of [dialog], if possible. */
    @JvmStatic
    fun attach(dialog: Dialog) {
        if (!GlassSurface.isEnabled()) return
        val window = dialog.window ?: return
        val decor = window.decorView as? ViewGroup ?: return
        val content = decor.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (GlassSurface.isGlass(content)) return
        if (content.childCount == 0) {
            // AlertController installs the panel during show(); retry once on
            // the next frame instead of failing silently.
            if (content.getTag(RETRY_KEY) == null) {
                content.setTag(RETRY_KEY, true)
                content.post { attach(dialog) }
            }
            return
        }
        val activity = dialog.ownerActivity ?: return
        if (GlassSurface.isVideoBackdrop(activity)) return
        val snapshot = captureSnapshot(activity) ?: return
        val panel = content.getChildAt(0)
        val glass = GlassSurfaceView(content.context)
        glass.cornerRadiusDp = panelRadiusDp(panel)
        // No overlay of our own: the panel's translucent fill paints on top.
        glass.setOverlay(Color.TRANSPARENT)
        GlassSurface.markGlass(content)
        content.addView(
            glass, 0,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        glass.bindStatic(snapshot, SNAPSHOT_SCALE, decor)
    }

    /** Draws the activity decor view into a downscaled bitmap. */
    private fun captureSnapshot(activity: Activity): Bitmap? {
        val decor = activity.window?.decorView as? View ?: return null
        if (decor.width <= 0 || decor.height <= 0) return null
        val width = (decor.width * SNAPSHOT_SCALE).toInt()
        val height = (decor.height * SNAPSHOT_SCALE).toInt()
        if (width <= 0 || height <= 0) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(SNAPSHOT_SCALE, SNAPSHOT_SCALE)
        try {
            decor.draw(canvas)
        } catch (e: Exception) {
            return null
        }
        return bitmap
    }

    /** The panel's corner radius in dp, from its background or card radius. */
    private fun panelRadiusDp(panel: View): Float {
        val density = panel.resources.displayMetrics.density
        if (panel is MaterialCardView && panel.radius > 0) return panel.radius / density
        val radiusPx = drawableRadiusPx(panel.background)
        if (radiusPx > 0) return radiusPx / density
        return DEFAULT_RADIUS_DP
    }

    private fun drawableRadiusPx(drawable: Drawable?): Float {
        var current = drawable ?: return -1f
        repeat(2) {
            when (current) {
                is GradientDrawable -> {
                    val radius = current.cornerRadius
                    return if (radius > 0) radius else -1f
                }
                is RippleDrawable -> {
                    current = current.getDrawable(0) ?: return -1f
                }
                is StateListDrawable -> {
                    if (current.stateCount == 0) return -1f
                    current = current.getStateDrawable(0) ?: return -1f
                }
                else -> return -1f
            }
        }
        return -1f
    }
}
