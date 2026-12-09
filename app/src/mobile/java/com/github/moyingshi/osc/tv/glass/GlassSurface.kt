package com.github.moyingshi.osc.tv.glass

import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.annotation.ColorInt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.github.moyingshi.osc.tv.R
import com.github.moyingshi.osc.tv.setting.Setting
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import java.util.WeakHashMap

/**
 * True-refraction glass for a single mobile View surface.
 *
 * This is the same route the bottom nav already uses ([GlassNavBar] /
 * [FloatingNavBar]): a [ComposeView] draws a live capture of the content
 * behind the surface through Kyant's [drawBackdrop] (blur + lens +
 * colorControls + highlight). The only difference is that the capture here
 * is per-surface and generic: the source is the activity content root (so
 * the wallpaper [CustomWallView] is included) and the anchor is the surface
 * itself, whose whole subtree is excluded from its own backdrop.
 *
 * The liquid-glass switch ([Setting.isLiquidGlass]) gates everything: when
 * it is off, no glass view is attached and the original background stays.
 * Toggling the switch recreates the activity ([RefreshEvent.theme]), so all
 * parameters are read once at attach time.
 */
object GlassSurface {

    /**
     * View tag key marking a view (or subtree) that is already glass.
     * [View.setTag] requires an application-specific resource id as the
     * key; a [View.generateViewId] value is a small runtime int and throws
     * IllegalArgumentException at runtime (v119 startup crash).
     */
    private val TAG_KEY = R.id.glass_surface_tag

    /** Extra sampling margin around a surface, so blur/lens have real content at the edge. */
    internal const val MARGIN_DP = 32f

    /**
     * Scroll-pause coordination for live captures. A fling re-captures the
     * whole content root into a bitmap for every visible glass surface on
     * every frame, which drops frames on the settings page (many glass
     * rows). While any list is scrolling, [GlassSurfaceCapture.capture]
     * returns early; when scrolling settles, every live capture refreshes
     * once, so the frame the user stops on always shows the newest backdrop.
     *
     * One generation counter covers every scroller in the window: each
     * scroll event bumps it and reschedules the idle check, so the check
     * only resumes when no scroll event arrived within [SCROLL_IDLE_DELAY_MS].
     * All calls run on the main thread (scroll callbacks and pre-draw are
     * main-thread), so plain fields are enough.
     */
    private var scrollPaused = false
    private var scrollGeneration = 0
    private var scheduledGeneration = 0
    private const val SCROLL_IDLE_DELAY_MS = 120L
    private val mainHandler = Handler(Looper.getMainLooper())
    private val idleCheck = Runnable {
        if (scheduledGeneration != scrollGeneration) return@Runnable
        scrollPaused = false
        refreshAllCaptures()
        refreshAllNavCaptures()
    }

    /** Live captures, weak so a destroyed surface never keeps its activity alive. */
    private val liveCaptures = WeakHashMap<GlassSurfaceCapture, Boolean>()

    /** Live bottom-bar captures: same pause/refresh as [liveCaptures], separate type. */
    private val liveNavCaptures = WeakHashMap<GlassBackdropCapture, Boolean>()

    /** One scroll watcher per content root (keyed weak by the root). */
    private val scrollWatchers = WeakHashMap<ViewGroup, ViewTreeObserver>()

    /** Called on every scroll event from any scroller: pause captures until scrolling settles. */
    @JvmStatic
    fun noteScroll() {
        scrollPaused = true
        scrollGeneration++
        scheduledGeneration = scrollGeneration
        mainHandler.removeCallbacks(idleCheck)
        mainHandler.postDelayed(idleCheck, SCROLL_IDLE_DELAY_MS)
    }

    @JvmStatic
    fun isScrollPaused(): Boolean = scrollPaused

    @JvmStatic
    fun registerCapture(capture: GlassSurfaceCapture) {
        liveCaptures[capture] = true
    }

    @JvmStatic
    fun unregisterCapture(capture: GlassSurfaceCapture) {
        liveCaptures.remove(capture)
    }

    /** Re-runs the capture once for every live surface (called on scroll idle). */
    @JvmStatic
    fun refreshAllCaptures() {
        val captures = liveCaptures.keys.toList()
        for (capture in captures) capture.refresh()
    }

    @JvmStatic
    fun registerNavCapture(capture: GlassBackdropCapture) {
        liveNavCaptures[capture] = true
    }

    @JvmStatic
    fun unregisterNavCapture(capture: GlassBackdropCapture) {
        liveNavCaptures.remove(capture)
    }

    /** Re-runs the capture once for the bottom bar (called on scroll idle). */
    @JvmStatic
    fun refreshAllNavCaptures() {
        val captures = liveNavCaptures.keys.toList()
        for (capture in captures) capture.refresh()
    }

    /**
     * One scroll watcher per content root. ViewTreeObserver scroll-changed
     * fires for ScrollView/NestedScrollView (they scroll via scrollTo),
     * which the RecyclerView listener in [GlassBinder] does not cover.
     * Additive only: it never replaces an app scroll listener
     * (TmdbDetailActivity and VodFragment set their own
     * OnScrollChangeListeners on specific views).
     */
    @JvmStatic
    fun ensureScrollWatcher(root: ViewGroup) {
        val current = root.viewTreeObserver
        if (scrollWatchers[root] === current) return
        scrollWatchers[root] = current
        current.addOnScrollChangedListener { noteScroll() }
    }

    @JvmStatic
    fun isEnabled(): Boolean = Setting.isLiquidGlass()

    /**
     * True when the given context belongs to the player: the backdrop there
     * is video, and a View capture draws nothing for a SurfaceView, so a
     * glass surface would turn black. Those surfaces keep the existing
     * window background blur instead.
     */
    @JvmStatic
    fun isVideoBackdrop(context: Context): Boolean {
        var current: Context? = context
        while (current != null) {
            if (current is com.github.moyingshi.osc.tv.ui.activity.PlaybackActivity) return true
            current = if (current is ContextWrapper) current.baseContext else null
        }
        return false
    }

    /** The effect parameters, read from the user's liquid-glass settings. */
    @JvmStatic
    fun config(): LiquidGlassConfig = LiquidGlassConfig(
        navbarEnabled = true,
        controlsEnabled = true,
        blurDp = Setting.getGlassBlur().toFloat(),
        distortionDp = Setting.getGlassDistortion().toFloat(),
        translucency = Setting.getGlassTranslucency() / 100f,
        dispersion = Setting.isGlassDispersion()
    )

    /**
     * The overlay tint for a surface whose original fill is [fillColor]:
     * the same colour with its alpha scaled by (1 - translucency), the same
     * rule [com.github.moyingshi.osc.tv.theme.ThemeTokens.glass] uses, so the
     * refraction shows through while the surface keeps its colour identity.
     */
    @JvmStatic
    @ColorInt
    fun overlayFor(@ColorInt fillColor: Int): Int {
        val factor = 1f - Setting.getGlassTranslucency() / 100f
        val alpha = Math.round(((fillColor ushr 24) and 0xFF) * factor)
        return (fillColor and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
    }

    /** Resolves a theme colour attribute (appcompat R.attr for colorPrimary etc.). */
    @JvmStatic
    @ColorInt
    fun resolveColorAttr(context: Context, attrRes: Int): Int {
        val value = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, value, true)) value.data else Color.TRANSPARENT
    }

    /** Marks a view as glass (its whole subtree is skipped by captures). */
    @JvmStatic
    fun markGlass(view: View) {
        view.setTag(TAG_KEY, true)
    }

    @JvmStatic
    fun isGlass(view: View): Boolean = view.getTag(TAG_KEY) != null

    /**
     * Attaches a live glass layer to [host] (a ViewGroup surface such as a
     * settings row or group card): inserts a [GlassSurfaceView] as its first
     * child, clears the host background (its fill is replaced by the glass
     * overlay) and moves the press ripple to the foreground so feedback is
     * kept. Returns the glass view, or null when the switch is off.
     *
     * [fillColor] is the surface's original fill; [selectedFillColor] is the
     * fill used while the host is selected (chips), or null when the host has
     * no selected state.
     */
    @JvmStatic
    @JvmOverloads
    fun attach(
        host: ViewGroup,
        cornerRadiusDp: Float,
        @ColorInt fillColor: Int,
        @ColorInt selectedFillColor: Int? = null,
        ripple: Boolean = true
    ): GlassSurfaceView? {
        if (!isEnabled()) return null
        if (isGlass(host)) return findGlassView(host)
        val glass = GlassSurfaceView(host.context)
        glass.cornerRadiusDp = cornerRadiusDp
        glass.setOverlay(fillColor, selectedFillColor)
        glass.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        markGlass(host)
        host.addView(glass, 0)
        host.background = null
        if (ripple) host.foreground = rippleForeground(host.context, cornerRadiusDp)
        glass.bindLive(host)
        return glass
    }

    /**
     * Wraps a single View (a small square button, a chip) in a FrameLayout
     * that carries the glass layer behind it, keeping the view's original
     * layout params and position in its parent. Returns the wrapper (or the
     * view itself when the switch is off).
     */
    @JvmStatic
    @JvmOverloads
    fun wrap(
        view: View,
        cornerRadiusDp: Float,
        @ColorInt fillColor: Int,
        @ColorInt selectedFillColor: Int? = null
    ): View {
        if (!isEnabled()) return view
        val parent = view.parent as? ViewGroup ?: return view
        val index = parent.indexOfChild(view)
        val params = view.layoutParams
        parent.removeView(view)
        val wrapper = FrameLayout(view.context)
        wrapper.layoutParams = params
        markGlass(wrapper)
        val glass = GlassSurfaceView(view.context)
        glass.cornerRadiusDp = cornerRadiusDp
        glass.setOverlay(fillColor, selectedFillColor)
        // The glass must not take part in the wrapper's wrap_content
        // measurement: a MATCH_PARENT glass child makes a WRAP_CONTENT
        // wrapper fill the available space, which squeezes weight siblings
        // to zero — that is how the settings config rows lost their title
        // and address text and the two square buttons merged into one wide
        // box. Start the glass at 0 and size it to the wrapper once laid
        // out; the wrapper then sizes to the wrapped view alone.
        wrapper.addView(glass, ViewGroup.LayoutParams(0, 0))
        // Keep the wrapped view's own size mode (WRAP_CONTENT stays
        // WRAP_CONTENT); MATCH_PARENT inside the wrapper is what stretched
        // the button to the wrapper's width.
        val viewWidth = params?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT
        val viewHeight = params?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT
        view.layoutParams = FrameLayout.LayoutParams(viewWidth, viewHeight, Gravity.CENTER)
        view.background = null
        view.foreground = rippleForeground(view.context, cornerRadiusDp)
        wrapper.addView(view)
        parent.addView(wrapper, index)
        glass.bindLive(wrapper)
        wrapper.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val w = v.width
            val h = v.height
            val lp = glass.layoutParams
            if (lp != null && (lp.width != w || lp.height != h)) {
                lp.width = w
                lp.height = h
                glass.layoutParams = lp
            }
        }
        return wrapper
    }

    /** Finds the glass child previously attached to [host], if any. */
    @JvmStatic
    fun findGlassView(host: ViewGroup): GlassSurfaceView? {
        for (i in 0 until host.childCount) {
            val child = host.getChildAt(i)
            if (child is GlassSurfaceView) return child
        }
        return null
    }

    /** A ripple with only a rounded mask (no fill): press feedback over glass. */
    @JvmStatic
    fun rippleForeground(context: Context, cornerRadiusDp: Float): RippleDrawable {
        val mask = GradientDrawable()
        mask.shape = GradientDrawable.RECTANGLE
        mask.cornerRadius = cornerRadiusDp * context.resources.displayMetrics.density
        mask.setColor(Color.WHITE)
        val rippleColor = resolveColorAttr(context, androidx.appcompat.R.attr.colorControlHighlight)
        return RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask)
    }

    /** The activity content root that owns the wallpaper and the surfaces. */
    @JvmStatic
    fun contentRootOf(anchor: View): ViewGroup? {
        val decor = anchor.rootView as? ViewGroup ?: return null
        return decor.findViewById<ViewGroup>(android.R.id.content)
    }

    /**
     * Tracks a FloatingActionButton with a sibling glass circle. A FAB cannot
     * host a child, so the glass lives next to it in the same parent (just
     * below it in z-order) and mirrors the FAB's position, size, scale, alpha
     * and visibility every pre-draw. The caller must set the FAB's background
     * tint to transparent so the glass shows through. Returns the glass view,
     * or null when the switch is off (or already tracked).
     */
    @JvmStatic
    fun trackFab(parent: ViewGroup, fab: View, @ColorInt fillColor: Int): GlassSurfaceView? {
        if (!isEnabled()) return null
        if (isGlass(fab)) return null
        val glass = GlassSurfaceView(parent.context)
        glass.circular = true
        glass.setOverlay(fillColor)
        markGlass(fab)
        val index = parent.indexOfChild(fab).coerceAtLeast(0)
        parent.addView(
            glass, index,
            ViewGroup.LayoutParams(0, 0)
        )
        // The parent may not be attached yet (initView runs before the
        // window attach), so register the pre-draw listener when the glass
        // view itself attaches instead of right now.
        val listener = ViewTreeObserver.OnPreDrawListener {
            syncFabGlass(fab, glass)
            true
        }
        glass.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                parent.viewTreeObserver.addOnPreDrawListener(listener)
                syncFabGlass(fab, glass)
            }

            override fun onViewDetachedFromWindow(v: View) {
                if (parent.viewTreeObserver.isAlive) {
                    parent.viewTreeObserver.removeOnPreDrawListener(listener)
                }
            }
        })
        glass.bindLive(fab)
        return glass
    }

    private fun syncFabGlass(fab: View, glass: GlassSurfaceView) {
        if (!fab.isAttachedToWindow) return
        val width = fab.width
        val height = fab.height
        if (width <= 0 || height <= 0) return
        val params = glass.layoutParams
        if (params != null && (params.width != width || params.height != height)) {
            params.width = width
            params.height = height
            glass.layoutParams = params
        }
        // The glass is laid out at (0, 0); position it over the FAB.
        glass.x = fab.left.toFloat()
        glass.y = fab.top.toFloat()
        glass.scaleX = fab.scaleX
        glass.scaleY = fab.scaleY
        glass.alpha = fab.alpha
        if (glass.visibility != fab.visibility) glass.visibility = fab.visibility
    }
}

/** Draw-phase state for one glass surface (mirrors GlassNavState's strip state). */
class GlassSurfaceState {
    var image: ImageBitmap? by mutableStateOf(null)
    var imageOffset: IntOffset by mutableStateOf(IntOffset.Zero)
    /** Draw scale of [image]: 1 for live captures, 1/snapshotScale for snapshots. */
    var imageScale: Float by mutableStateOf(1f)
    var overlay: ComposeColor by mutableStateOf(ComposeColor.Transparent)
    var fallback: ComposeColor by mutableStateOf(ComposeColor.Transparent)

    /** Plain fields (not state): the base/selected overlay fills. */
    var baseOverlay: ComposeColor = ComposeColor.Transparent
    var selectedOverlay: ComposeColor? = null
}

/**
 * A ComposeView that renders one surface's true-refraction glass.
 *
 * Two modes: live (a [GlassSurfaceCapture] feeds it every pre-draw) and
 * static (a one-shot snapshot bitmap, for dialog windows whose activity
 * content lives in another window).
 */
class GlassSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    val state = GlassSurfaceState()

    var cornerRadiusDp: Float by mutableStateOf(16f)
    var circular: Boolean by mutableStateOf(false)

    private var config: LiquidGlassConfig = GlassSurface.config()
    private var capture: GlassSurfaceCapture? = null
    private var staticSnapshot: StaticSnapshot? = null
    private var staticListener: ViewTreeObserver.OnPreDrawListener? = null

    // ComposeView is final, so the refraction content lives in a plain child
    // ComposeView that fills this FrameLayout (the same usage GlassNavBar
    // already has: a ComposeView instance + setContent, never subclassed).
    private val composeView = ComposeView(context)

    init {
        addView(
            composeView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        composeView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // Never sample itself: a glass view must be skipped by every live
        // capture, including the FAB tracker where the glass is a sibling
        // of the FAB rather than a child of a glass-tagged host.
        GlassSurface.markGlass(this)
        composeView.setContent { GlassSurfaceContent(state, cornerRadiusDp, circular, config) }
    }

    /** Sets the overlay fills (base + optional selected); alpha is scaled by translucency. */
    fun setOverlay(@ColorInt fillColor: Int, @ColorInt selectedFillColor: Int? = null) {
        state.baseOverlay = ComposeColor(GlassSurface.overlayFor(fillColor))
        state.selectedOverlay = selectedFillColor?.let { ComposeColor(GlassSurface.overlayFor(it)) }
        state.overlay = state.baseOverlay
        state.fallback = state.baseOverlay
    }

    /**
     * Explicit selection state (chips drive this from the adapter). This
     * overrides [View.setSelected], so the View flag is kept in sync too.
     */
    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        state.overlay = if (selected) state.selectedOverlay ?: state.baseOverlay else state.baseOverlay
    }

    /** Live mode: capture the content behind [anchor] every pre-draw. */
    fun bindLive(anchor: View) {
        capture = GlassSurfaceCapture(anchor, state)
        if (isAttachedToWindow) capture?.start()
    }

    /**
     * Static mode: render a snapshot bitmap of another window. [scale] is the
     * snapshot's scale relative to the origin window (0.5 for dialog
     * snapshots); the image is drawn scaled back up, so the offset stays in
     * unscaled pixels: image pixel p lands at p / scale + offset.
     */
    fun bindStatic(snapshot: Bitmap, scale: Float, snapshotOrigin: View) {
        staticSnapshot = StaticSnapshot(snapshot.asImageBitmap(), scale, snapshotOrigin)
        state.image = staticSnapshot?.image
        state.imageScale = 1f / scale
        if (isAttachedToWindow) startStaticListener()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        capture?.start()
        if (staticSnapshot != null) startStaticListener()
    }

    override fun onDetachedFromWindow() {
        capture?.stop()
        stopStaticListener()
        super.onDetachedFromWindow()
    }

    private fun startStaticListener() {
        if (staticListener != null) return
        val snapshot = staticSnapshot ?: return
        val listener = ViewTreeObserver.OnPreDrawListener {
            val selfLoc = IntArray(2)
            val originLoc = IntArray(2)
            getLocationOnScreen(selfLoc)
            snapshot.origin.getLocationOnScreen(originLoc)
            // Unscaled pixels: the image is drawn scaled up by 1/scale, so
            // the offset that aligns the snapshot with the screen is the raw
            // origin-to-self delta.
            val offset = IntOffset(originLoc[0] - selfLoc[0], originLoc[1] - selfLoc[1])
            if (state.imageOffset != offset) state.imageOffset = offset
            true
        }
        staticListener = listener
        viewTreeObserver.addOnPreDrawListener(listener)
    }

    private fun stopStaticListener() {
        val listener = staticListener ?: return
        staticListener = null
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(listener)
    }

    private class StaticSnapshot(
        val image: ImageBitmap,
        val scale: Float,
        val origin: View
    )
}

/**
 * Live capture of the region behind one surface, generalised from
 * [GlassBackdropCapture]: the source is the activity content root, the
 * anchor is the surface itself. Everything in the anchor's subtree and every
 * view tagged as glass is skipped, so glass never samples itself.
 */
class GlassSurfaceCapture(
    private val anchor: View,
    private val state: GlassSurfaceState
) {
    private var bitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private var source: ViewGroup? = null
    private var lastSelected: Boolean = false

    private val marginPx: Int =
        (GlassSurface.MARGIN_DP * anchor.context.resources.displayMetrics.density).toInt()

    private val listener = ViewTreeObserver.OnPreDrawListener {
        capture()
        true
    }

    fun start() {
        val root = GlassSurface.contentRootOf(anchor) ?: return
        source = root
        GlassSurface.registerCapture(this)
        GlassSurface.ensureScrollWatcher(root)
        root.viewTreeObserver.addOnPreDrawListener(listener)
    }

    fun stop() {
        GlassSurface.unregisterCapture(this)
        val root = source ?: return
        source = null
        if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnPreDrawListener(listener)
        bitmap = null
        canvas = null
    }

    /** Re-runs the capture once (scroll-idle refresh); a no-op while paused. */
    fun refresh() {
        capture()
    }

    private fun capture() {
        val root = source ?: return
        if (GlassSurface.isScrollPaused()) return
        if (!anchor.isAttachedToWindow || anchor.visibility != View.VISIBLE) return
        if (anchor.width <= 0 || anchor.height <= 0) return
        // Selection follows the anchor (list rows select themselves).
        if (anchor.isSelected != lastSelected) {
            lastSelected = anchor.isSelected
            state.overlay = if (lastSelected) state.selectedOverlay ?: state.baseOverlay else state.baseOverlay
        }
        val anchorLoc = IntArray(2)
        val sourceLoc = IntArray(2)
        anchor.getLocationInWindow(anchorLoc)
        root.getLocationInWindow(sourceLoc)
        val left = anchorLoc[0] - sourceLoc[0] - marginPx
        val top = anchorLoc[1] - sourceLoc[1] - marginPx
        val width = anchor.width + marginPx * 2
        val height = anchor.height + marginPx * 2
        if (left + width <= 0 || top + height <= 0) return
        if (left >= root.width || top >= root.height) return
        var bmp = bitmap
        if (bmp == null || bmp.width != width || bmp.height != height) {
            bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap = bmp
            canvas = Canvas(bmp)
        }
        val c = canvas ?: return
        try {
            bmp.eraseColor(Color.TRANSPARENT)
            c.save()
            c.translate(-left.toFloat(), -top.toFloat())
            c.clipRect(0f, 0f, width.toFloat(), height.toFloat())
            drawExcluding(root, c)
            c.restore()
        } catch (e: Exception) {
            return
        }
        state.imageOffset = IntOffset(-marginPx, -marginPx)
        state.image = bmp.asImageBitmap()
    }

    /** Draws [view] (and its descendants) unless it is the anchor or glass-tagged. */
    private fun drawExcluding(view: View, canvas: Canvas) {
        if (view === anchor || GlassSurface.isGlass(view)) return
        if (view.visibility != View.VISIBLE) return
        if (view is ViewGroup) {
            view.background?.draw(canvas)
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                canvas.save()
                canvas.translate(child.left.toFloat(), child.top.toFloat())
                drawExcluding(child, canvas)
                canvas.restore()
            }
        } else {
            view.draw(canvas)
        }
    }
}

@Composable
private fun GlassSurfaceContent(
    state: GlassSurfaceState,
    cornerRadiusDp: Float,
    circular: Boolean,
    config: LiquidGlassConfig
) {
    val backdrop = rememberCanvasBackdrop {
        val image = state.image
        if (image != null) {
            val scale = state.imageScale
            drawImage(
                image,
                dstOffset = state.imageOffset,
                dstSize = androidx.compose.ui.unit.IntSize(
                    (image.width * scale).toInt(), (image.height * scale).toInt()
                )
            )
        } else {
            drawRect(state.fallback)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBackdrop(
                backdrop = backdrop,
                shape = { if (circular) CircleShape else RoundedCornerShape(cornerRadiusDp.dp) },
                effects = {
                    colorControls(
                        brightness = config.contentBrightness,
                        contrast = config.contentContrast,
                        saturation = config.contentSaturation
                    )
                    blur(config.blurDp.dp.toPx())
                    lens(
                        config.distortionDp.dp.toPx(),
                        config.distortionDp.dp.toPx(),
                        chromaticAberration = config.dispersion
                    )
                },
                highlight = { Highlight.Default },
                onDrawSurface = { drawRect(state.overlay) }
            )
    )
}
