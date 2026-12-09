package com.github.moyingshi.osc.tv.glass

import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.github.moyingshi.osc.tv.R
import com.google.android.material.card.MaterialCardView
import java.util.ArrayDeque
import java.util.WeakHashMap

/**
 * Attaches true-refraction glass to every matching View surface under a
 * root, mirroring [com.github.moyingshi.osc.tv.theme.ThemeBinder]: one
 * breadth-first walk, a descendant-count watcher that re-walks when new
 * content arrives, and a RecyclerView attach listener for bound items.
 *
 * Matched surfaces (their compiled fill becomes the glass overlay tint):
 * - background `shape_setting_row_card` (settings rows, home search bar): 16dp
 * - background `shape_item` (square buttons, list rows): 4dp
 * - background `shape_item_round` (pill rows): 28dp
 * - [MaterialCardView] whose card colour is `setting_card_bg` (settings
 *   group cards): the card's own radius
 *
 * Single Views (a bare TextView chip, an ImageView button) cannot host the
 * glass child and are skipped here; they are wrapped explicitly where they
 * live ([GlassSurface.wrap], [TypeAdapter]).
 *
 * A no-op when the liquid-glass switch is off: nothing is attached and the
 * original backgrounds stay untouched.
 */
object GlassBinder {

    private val EXEMPT_CLASS_MARKERS = arrayOf(
        "surface", "texture", "video", "player", "danmaku", "subtitle",
        "karaoke", "wall", "logo", "rating", "media"
    )

    // Weak keys: a destroyed activity/fragment root must not be kept alive
    // by the watcher registry (the listener itself lives on the root).
    private val ROOTS = WeakHashMap<View, IntArray>()
    private val WATCHED = WeakHashMap<RecyclerView, RecyclerView.OnChildAttachStateChangeListener>()

    @JvmStatic
    fun bind(root: View) {
        if (!GlassSurface.isEnabled()) return
        if (GlassSurface.isVideoBackdrop(root.context)) return
        val context = root.context
        val matchers = Matchers(
            rowCard = ContextCompat.getDrawable(context, R.drawable.shape_setting_row_card),
            item = ContextCompat.getDrawable(context, R.drawable.shape_item),
            itemRound = ContextCompat.getDrawable(context, R.drawable.shape_item_round),
            cardBg = ContextCompat.getColor(context, R.color.setting_card_bg),
            itemFill = ContextCompat.getColorStateList(context, R.color.selector_item)
        )
        walk(root, matchers)
        watchRoot(root, matchers)
    }

    private class Matchers(
        val rowCard: Drawable?,
        val item: Drawable?,
        val itemRound: Drawable?,
        val cardBg: Int,
        val itemFill: android.content.res.ColorStateList?
    ) {
        val rowCardState = rowCard?.constantState
        val itemState = item?.constantState
        val itemRoundState = itemRound?.constantState
        val itemDefault: Int = itemFill?.defaultColor ?: 0x26000000
        val itemSelected: Int = itemFill?.getColorForState(
            intArrayOf(android.R.attr.state_selected), itemDefault
        ) ?: itemDefault
    }

    private fun walk(root: View, matchers: Matchers) {
        val queue = ArrayDeque<View>()
        queue.add(root)
        while (!queue.isEmpty()) {
            val view = queue.poll() ?: continue
            if (isExempt(view)) continue
            if (view is ComposeView) continue
            bindView(view, matchers)
            if (view is RecyclerView) watchChildren(view, matchers)
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
            }
        }
    }

    private fun bindView(view: View, matchers: Matchers) {
        if (view !is ViewGroup) return
        if (GlassSurface.isGlass(view)) return
        val background = view.background
        val density = view.resources.displayMetrics.density
        if (background != null) {
            when (background.constantState) {
                matchers.rowCardState -> {
                    GlassSurface.attach(view, 16f, matchers.cardBg)
                    return
                }
                matchers.itemState -> {
                    GlassSurface.attach(view, 4f, matchers.itemDefault, matchers.itemSelected)
                    return
                }
                matchers.itemRoundState -> {
                    GlassSurface.attach(view, 28f, matchers.itemDefault, matchers.itemSelected)
                    return
                }
            }
        }
        if (view is MaterialCardView) {
            val cardColor = view.cardBackgroundColor?.defaultColor
            if (cardColor != null && cardColor == matchers.cardBg) {
                view.setCardBackgroundColor(android.graphics.Color.TRANSPARENT)
                GlassSurface.attach(view, view.radius / density, matchers.cardBg)
            }
        }
    }

    private fun isExempt(view: View): Boolean {
        val name = view.javaClass.name.lowercase()
        return EXEMPT_CLASS_MARKERS.any { name.contains(it) }
    }

    /**
     * Fragments and async content attach after the Activity bind points. The
     * root is re-walked only when its descendant count actually changed,
     * which keeps the scroll path free of repeated traversals.
     */
    private fun watchRoot(root: View, matchers: Matchers) {
        if (ROOTS.containsKey(root)) return
        val state = intArrayOf(countDescendants(root))
        ROOTS[root] = state
        root.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            if (state[0] == countDescendants(view)) return@addOnLayoutChangeListener
            state[0] = countDescendants(view)
            walk(view, matchers)
        }
    }

    private fun countDescendants(view: View): Int {
        if (view !is ViewGroup) return 1
        var count = 1
        for (i in 0 until view.childCount) count += countDescendants(view.getChildAt(i))
        return count
    }

    private fun watchChildren(recyclerView: RecyclerView, matchers: Matchers) {
        if (WATCHED.containsKey(recyclerView)) return
        val listener = object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) {
                walk(view, matchers)
            }

            override fun onChildViewDetachedFromWindow(view: View) {
                // The glass view stops its own capture on detach; the tag
                // stays so a recycled item is not attached twice.
            }
        }
        WATCHED[recyclerView] = listener
        recyclerView.addOnChildAttachStateChangeListener(listener)
        // Scrolling pauses every live glass capture until the list settles
        // (GlassSurface.noteScroll); onScrolled fires on every scroll delta,
        // including flings and programmatic scrolls.
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                GlassSurface.noteScroll()
            }
        })
    }
}
