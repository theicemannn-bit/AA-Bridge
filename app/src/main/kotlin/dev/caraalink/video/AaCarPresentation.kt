package dev.caraalink.video

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import dev.caraalink.web.SplitLayout
import dev.caraalink.web.WebPane
import dev.caraalink.web.WebTarget

/**
 * Car-side view for a live Android Auto session: the decoded video,
 * letterboxed to its real resolution, with touches forwarded live
 * (down/move/up) rather than replayed as a synthesized stroke -- AA expects
 * real-time touch, not a single gesture like phone mirroring does.
 */
class AaCarPresentation(
    context: Context,
    display: Display,
    private var videoWidth: Int,
    private var videoHeight: Int,
    /**
     * What we told AA to pad the frame with (see AaServiceDiscovery's
     * autoMargin()) -- confirmed from mrmees/open-android-auto's own docs
     * (docs/video-resolution.md, GPL-3.0, facts only): the phone renders
     * its UI into a CENTERED sub-region of the frame and fills the margin
     * itself with black, and the head unit is expected to crop that black
     * out, not just scale the whole (content+black) frame to fit. We were
     * doing the latter -- scaling the full frame shrinks the actual
     * content more than necessary, which is the "could be sized bigger"
     * extra black space reported live. Zero when autoCrop/margins aren't
     * in use (e.g. FILL mode, which sends no margin at all).
     */
    private var widthMargin: Int = 0,
    private var heightMargin: Int = 0,
    private val onSurface: (Surface?) -> Unit,
    private val onTouch: (pointers: List<Triple<Int, Int, Int>>, actionIndex: Int, action: Int) -> Unit,
    /** Right-hand pane to open straight away, or null for AA filling the screen. */
    private val initialWeb: WebTarget? = null,
    /** Called when the user closes the web pane from inside it, so the caller can forget it. */
    private val onWebClosed: () -> Unit = {},
    /** Asks the owner (CarDisplay) to open a target, so the choice survives a rebuilt presentation. */
    private val onRequestWeb: (WebTarget) -> Unit = {},
) : Presentation(context, display) {

    private var surface: Surface? = null
    private var textureRef: TextureView? = null
    private var areaRef: FrameLayout? = null
    private val touchLogger = dev.caraalink.diagnostics.DiagnosticLogger(context, "aa-touch")
    private val webLogger = dev.caraalink.diagnostics.DiagnosticLogger(context, "car-web")
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var splitLayout: SplitLayout? = null
    private var webHost: FrameLayout? = null
    private var webPane: WebPane? = null
    private var rootView: FrameLayout? = null
    private var keyboard: dev.caraalink.web.CarKeyboard? = null
    private var dock: dev.caraalink.web.CarDock? = null
    private var sheet: dev.caraalink.web.AppSheet? = null
    private var lastTarget: WebTarget? = null
    private var fullscreenView: android.view.View? = null
    private var fullscreenCallback: android.webkit.WebChromeClient.CustomViewCallback? = null
    private var fractionBeforeFullscreen = 0.5f
    private var dragLine: View? = null
    private var dragFraction = 0.5f

    /** A drag never squashes a pane to nothing; presets may still go all the way. */
    private val minDrag = 0.12f
    private val maxDrag = 0.88f

    /** Logged 15 s after opening, so a capture shows AA's frame rate with the pane actually running. */
    private val webPerfLog = object : Runnable {
        override fun run() {
            webLogger.log("web split 15s: ${dev.caraalink.diagnostics.PerfStats.summary()}")
        }
    }

    /**
     * Fires once the split has stopped moving.
     *
     * AA cannot change resolution mid-session, so picking up the pane's shape means reconnecting.
     * Doing that on every drag frame would be a black screen instead of a split, so it waits for
     * the layout to settle and then reports the pane AA should be laid out for.
     */
    private val splitSettle = Runnable {
        val split = splitLayout ?: return@Runnable
        if (!split.webVisible) {
            // Closing is not final: a driver often closes and reopens within a few seconds. Report
            // it immediately and AA reconnects to the full panel and back again -- two black
            // screens for one round trip.
            main.removeCallbacks(closeSplitReport)
            main.postDelayed(closeSplitReport, 2500)
            return@Runnable
        }
        val usable = split.width - dp(SplitLayout.DIVIDER_DP)
        val height = split.height
        if (usable <= 0 || height <= 0) return@Runnable
        val aaWidth = (usable * split.fraction).toInt()
        // Below this the pane cannot show Android Auto at all -- "web full screen" is exactly this
        // case, fraction 0. Reporting a 1-pixel pane made the phone negotiate margins for a sliver,
        // which killed the session and sent it into a reconnect loop. Say "hidden" instead and leave
        // the running session alone until the pane comes back.
        val visible = aaWidth >= dp(MIN_AA_DP)
        dev.caraalink.aa.AaReconnectBus.onSplitSettled?.invoke(aaWidth.coerceAtLeast(1), height, visible)
    }

    private val closeSplitReport = Runnable {
        val split = splitLayout ?: return@Runnable
        if (!split.webVisible) dev.caraalink.aa.AaReconnectBus.onSplitSettled?.invoke(0, 0, false)
    }

    private fun scheduleSplitSettle() {
        main.removeCallbacks(closeSplitReport)
        main.removeCallbacks(splitSettle)
        // Long enough that the driver can nudge the divider twice without paying two reconnects.
        main.postDelayed(splitSettle, 1_500)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        rootView = root
        val area = FrameLayout(context)
        areaRef = area
        val texture = TextureView(context)
        textureRef = texture
        // The handshake can take a while; say so until the first frame lands instead of showing black.
        val starting = TextView(context).apply {
            setText(dev.caraalink.R.string.car_starting)
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(videoWidth, videoHeight)
                surface = Surface(st).also(onSurface)
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                onSurface(null)
                surface?.release()
                surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                if (starting.visibility != View.GONE) starting.visibility = View.GONE
            }
        }
        // Multi-touch (pinch/rotate): AA's TouchEvent.touch_location is a
        // repeated field (confirmed from mrmees/open-android-auto's
        // docs/protocol-reference.md, GPL-3.0, field numbers only) -- every
        // currently-down finger goes in one message, with actionIndex saying
        // which one triggered this particular down/up/move.
        var lastMoveAt = 0L
        texture.setOnTouchListener { v, ev ->
            val action = when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> 0
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> 1
                MotionEvent.ACTION_MOVE -> {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastMoveAt < 30) return@setOnTouchListener true
                    lastMoveAt = now
                    2
                }
                else -> return@setOnTouchListener true
            }
            // AA expects touch already remapped into the CONTENT region's
            // own coordinate space (0..contentWidth, 0..contentHeight), not
            // the full frame -- confirmed from mrmees/open-android-auto's
            // docs/video-resolution.md (GPL-3.0, facts only): "Touches in
            // the content region map to full AA coordinate space
            // (0-remoteWidth x 0-remoteHeight)", remoteWidth/Height being
            // the content dimensions, margins split evenly. We were sending
            // full-FRAME coordinates (margin baked in) unchanged -- off by
            // exactly half the margin on whichever axis has one, which is
            // exactly the "touch registers lower" symptom (half of a 360px
            // heightMargin = 180px low).
            val contentWidth = (videoWidth - widthMargin).coerceAtLeast(1)
            val contentHeight = (videoHeight - heightMargin).coerceAtLeast(1)
            val pointers = (0 until ev.pointerCount).map { i ->
                val fullX = (ev.getX(i) / v.width * videoWidth).toInt()
                val fullY = (ev.getY(i) / v.height * videoHeight).toInt()
                val x = (fullX - widthMargin / 2).coerceIn(0, contentWidth - 1)
                val y = (fullY - heightMargin / 2).coerceIn(0, contentHeight - 1)
                Triple(x, y, ev.getPointerId(i))
            }
            // Owner reports touch registering lower than where they press,
            // for AA specifically -- the render/crop math checks out on
            // paper (touch and render use the identical scale+offset), so
            // rather than guess again, log the actual numbers: raw view
            // coords, view size, and the resulting video-pixel coords. Next
            // capture, compare the logged (x,y) for a tap on a known AA
            // button against that button's real on-screen position.
            if (action == 0) {
                touchLogger.log("DOWN rawX=${ev.getX(0)} rawY=${ev.getY(0)} viewW=${v.width} viewH=${v.height} " +
                    "videoW=$videoWidth videoH=$videoHeight widthMargin=$widthMargin heightMargin=$heightMargin " +
                    "-> mappedX=${pointers[0].first} mappedY=${pointers[0].second}")
            }
            onTouch(pointers, ev.actionIndex, action)
            true
        }
        area.clipChildren = true
        area.addView(texture, FrameLayout.LayoutParams(0, 0, Gravity.CENTER))
        area.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val aw = r - l
            val ah = b - t
            if (aw <= 0 || ah <= 0) return@addOnLayoutChangeListener
            // AA has no resolution matching CarbitLink's 2.67:1 panel (confirmed:
            // the car reports 1920x720, AA only offers 16:9-family sizes), so one
            // of these two tradeoffs is unavoidable. FIT (min) letterboxes/
            // pillarboxes with nothing cropped; FILL (max) covers the whole
            // panel and relies on `area.clipChildren` to cut off the overflow.
            // With a margin in use, the real content region is smaller than
            // the full frame -- scale against THAT so the content (not the
            // content-plus-AA's-own-black-padding) fills the available
            // space; the margin portion then extends past the screen edge
            // and gets clipped by area.clipChildren, cropping the black out
            // exactly as the protocol doc describes.
            val contentWidth = (videoWidth - widthMargin).coerceAtLeast(1)
            val contentHeight = (videoHeight - heightMargin).coerceAtLeast(1)
            // Never crop just because a split is open. Forcing Fill here meant that dragging the
            // pane narrower sliced the edges off Android Auto's own UI -- the picture was "filling"
            // the panel by losing content. Fit is the honest default and the owner's own setting
            // still decides; the reconnect on a real aspect change is what removes the bars.
            val fill = dev.caraalink.settings.AppSettings.aaFillMode(context) == dev.caraalink.settings.AppSettings.AaFillMode.FILL
            val scale = if (fill) {
                maxOf(aw.toFloat() / contentWidth, ah.toFloat() / contentHeight)
            } else {
                minOf(aw.toFloat() / contentWidth, ah.toFloat() / contentHeight)
            }
            val w = (videoWidth * scale).toInt()
            val h = (videoHeight * scale).toInt()
            val lp = texture.layoutParams as FrameLayout.LayoutParams
            if (lp.width != w || lp.height != h) {
                lp.width = w
                lp.height = h
                texture.post { texture.layoutParams = lp }
            }
        }
        // The AA pane stays exactly as it was; the split is a container around it that can also
        // hold a web pane. With no web pane the split lays AA out at full width and costs one
        // measure pass -- no extra views, no WebView instance.
        val split = SplitLayout(context)
        splitLayout = split
        split.fraction = dev.caraalink.settings.AppSettings.splitFraction(context)
        split.webFirst = dev.caraalink.settings.AppSettings.splitWebFirst(context)
        split.addView(area, ViewGroup.LayoutParams(0, 0))
        split.addView(buildDivider(), ViewGroup.LayoutParams(0, 0))
        val host = FrameLayout(context)
        webHost = host
        split.addView(host, ViewGroup.LayoutParams(0, 0))
        initialWeb?.let { target ->
            val pane = buildPane(target)
            webPane = pane
            host.addView(
                pane,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            split.webVisible = true
            main.postDelayed(webPerfLog, 15_000)
        }
        area.addView(
            starting,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(
            split,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        // The line that follows the finger while the divider is dragged. Nothing is resized until
        // the finger lifts, so a drag costs no layout passes and cannot make AA stutter.
        val line = View(context).apply {
            setBackgroundColor(Color.parseColor("#FF8FD3D0"))
            elevation = dp(12).toFloat()
            visibility = View.GONE
        }
        dragLine = line
        root.addView(line, FrameLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT))

        // One dock, one sheet. Everything the split can do lives here instead of in a strip of
        // small buttons that had to fit a narrow pane and never did.
        val sheet = dev.caraalink.web.AppSheet(context)
        sheet.onPick = { target ->
            onRequestWeb(target)
            sheet.close()
        }
        sheet.onPreset = { share ->
            applyPreset(share)
            sheet.close()
        }
        sheet.onSwap = {
            val current = splitLayout
            if (current != null) {
                current.webFirst = !current.webFirst
                dev.caraalink.settings.AppSettings.setSplitWebFirst(context, current.webFirst)
                scheduleSplitSettle()
            }
            sheet.close()
        }
        sheet.onKeyboard = {
            toggleKeyboard()
            sheet.close()
        }
        sheet.onHideDock = {
            minimizeDock()
            sheet.close()
        }
        sheet.onShowBar = {
            webPane?.revealBar()
            sheet.close()
        }
        sheet.onDismiss = { sheet.close() }
        this.sheet = sheet
        root.addView(
            sheet,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val dock = dev.caraalink.web.CarDock(context)
        dock.onOpen = { showSheet() }
        dock.onMoved = { x, y ->
            dev.caraalink.settings.AppSettings.setDockPosition(context, x, y)
        }
        this.dock = dock
        root.addView(dock, FrameLayout.LayoutParams(dp(64), dp(64)))
        // Minimised is not hidden: a small tab stays on screen and a tap brings it back.
        dock.setMinimized(dev.caraalink.settings.AppSettings.dockMinimized(context))
        dock.onMinimized = { minimized ->
            dev.caraalink.settings.AppSettings.setDockMinimized(context, minimized)
        }
        root.post {
            dock.placeWithin(
                root.width,
                root.height,
                dev.caraalink.settings.AppSettings.dockX(context),
                dev.caraalink.settings.AppSettings.dockY(context),
            )
        }
        // The panel can change size (a reconnect, a different car), which would otherwise leave the
        // dock at coordinates that are no longer on screen.
        root.addOnLayoutChangeListener { _, _, _, r, b, _, _, oldR, oldB ->
            if (r != oldR || b != oldB) {
                dock.placeWithin(
                    r,
                    b,
                    dev.caraalink.settings.AppSettings.dockX(context),
                    dev.caraalink.settings.AppSettings.dockY(context),
                )
            }
        }

        dev.caraalink.diagnostics.PerfStats.attachHud(context, root)
        setContentView(root)
    }

    private fun showSheet() {
        val split = splitLayout ?: return
        sheet?.open(split.fraction, split.webFirst)
    }

    /**
     * 1 = Android Auto only, 0 = web only.
     *
     * A ratio chosen with nothing open would be a no-op, so it opens the last target instead --
     * otherwise the buttons look broken when the pane is closed.
     */
    private fun applyPreset(share: Float) {
        val split = splitLayout ?: return
        if (share >= 0.999f) {
            closeWeb()
            return
        }
        if (!split.webVisible) {
            val target = lastTarget ?: WebTarget.YOUTUBE
            onRequestWeb(target)
        }
        split.fraction = share.coerceIn(0f, 0.999f)
        dev.caraalink.settings.AppSettings.setSplitFraction(context, split.fraction)
        scheduleSplitSettle()
    }

    private fun minimizeDock() {
        dev.caraalink.settings.AppSettings.setDockMinimized(context, true)
        dock?.setMinimized(true)
    }

    /**
     * HTML5 fullscreen from the page itself.
     *
     * The lifted view goes into the web pane's own host, not the screen: fullscreen means "this
     * page fills the space it was given", not "this page takes over the head unit". Covering the
     * whole screen would throw away the split the driver chose, and Android Auto with it.
     */
    private fun handleHtmlFullscreen(
        view: android.view.View?,
        callback: android.webkit.WebChromeClient.CustomViewCallback?,
    ) {
        val host = webHost ?: return
        if (view == null) {
            fullscreenView?.let { previous -> (previous.parent as? ViewGroup)?.removeView(previous) }
            fullscreenView = null
            fullscreenCallback = null
            return
        }
        // A page that asks for full screen twice without hiding in between used to be answered by
        // silently dropping the second request -- leaving the WebView convinced it was never
        // hidden, and the next exit threw on the main thread. Hide the old one properly first.
        fullscreenView?.let { previous ->
            runCatching { fullscreenCallback?.onCustomViewHidden() }
            (previous.parent as? ViewGroup)?.removeView(previous)
        }
        fullscreenView = null
        fullscreenCallback = null
        // The lifted view is owned by the WebView but can still arrive with a parent; adding it
        // twice throws IllegalStateException in the middle of a video.
        (view.parent as? ViewGroup)?.removeView(view)
        if (!runCatching {
                host.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }.isSuccess
        ) {
            webLogger.log("fullscreen view could not be attached -- ignoring")
            runCatching { callback?.onCustomViewHidden() }
            return
        }
        fullscreenView = view
        fullscreenCallback = callback
        view.bringToFront()
    }

    /**
     * Opens, replaces or (with null) closes the right-hand pane.
     *
     * Deliberately does NOT rebuild the presentation: dismissing it would tear down the AA
     * surface and restart the decoder, which is a visible black flash and a dropped GOP for a
     * change that is only a layout.
     */
    fun showWeb(target: WebTarget?) = main.post { applyWeb(target) }

    /** The surface Android Auto is currently decoded into, or null while the pane is being built. */
    fun aaSurface(): Surface? = surface

    /**
     * Applies a newly negotiated AA video size **without rebuilding anything on screen**.
     *
     * A reconnect used to dismiss the presentation, which took the web pane with it and reloaded
     * the page. Only the AA pane needs to change, so its buffer and the layout that scales it are
     * updated in place and everything else keeps running.
     */
    fun updateAaVideo(width: Int, height: Int, widthMarginOrZero: Int, heightMarginOrZero: Int) {
        videoWidth = width
        videoHeight = height
        widthMargin = widthMarginOrZero
        heightMargin = heightMarginOrZero
        textureRef?.surfaceTexture?.setDefaultBufferSize(width, height)
        areaRef?.requestLayout()
    }

    private fun applyWeb(target: WebTarget?) {
        val split = splitLayout ?: return
        val host = webHost ?: return
        if (target != null) lastTarget = target
        if (target == null) {
            split.webVisible = false
            hideKeyboard()
            webPane?.destroy()
            webPane = null
            host.removeAllViews()
            main.removeCallbacks(webPerfLog)
            scheduleSplitSettle()
            return
        }
        if (webPane?.target == target) {
            split.webVisible = true
            return
        }
        // Switching destination reuses the host but not the renderer: a fresh WebView is cheaper
        // than one that has been through a page reload and holds two histories.
        hideKeyboard()
        webPane?.destroy()
        host.removeAllViews()
        val pane = buildPane(target)
        webPane = pane
        host.addView(
            pane,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        split.webVisible = true
        webLogger.log("split open ${target.title} (controls in pane)")
        main.removeCallbacks(webPerfLog)
        main.postDelayed(webPerfLog, 15_000)
        scheduleSplitSettle()
    }

    private fun closeWeb() {
        if (fullscreenView != null) {
            // Hiding the custom view after the pane's WebView is gone throws inside the platform;
            // closing the pane while a video was full screen used to take the app down with it.
            runCatching { fullscreenCallback?.onCustomViewHidden() }
            fullscreenView = null
            fullscreenCallback = null
        }
        applyWeb(null)
        onWebClosed()
    }

    /** One place that builds the pane, so the first open and later ones wire the same actions. */
    private fun buildPane(target: WebTarget): WebPane = WebPane(
        context,
        target,
        onClose = { closeWeb() },
        onFullWeb = {
            val split = splitLayout
            if (split != null) {
                if (split.fraction <= 0.001f) {
                    split.fraction = fractionBeforeFullscreen
                } else {
                    fractionBeforeFullscreen = split.fraction
                    split.fraction = 0f
                }
            }
        },
        onEditable = { focused -> if (focused) showKeyboard() else hideKeyboard() },
        onHtmlFullscreen = { view, callback -> handleHtmlFullscreen(view, callback) },
    )

    private fun toggleKeyboard() {
        if (keyboard != null) hideKeyboard() else showKeyboard()
    }

    /**
     * The keyboard is ours because no input method appears on a virtual display.
     *
     * Where it sits is a preference: full width across both panes by default, or confined to the
     * web pane so the driver can still read Android Auto while typing. Either way it stops short
     * of the control row instead of covering it.
     */
    private fun showKeyboard() {
        if (keyboard != null) return
        val pane = webPane ?: return
        pane.focusPage()
        val kb = dev.caraalink.web.CarKeyboard(context) { code, meta -> pane.sendKey(code, meta) }
        val available = rootView?.height ?: 0
        // Taller than before on purpose: five rows in 210dp gave ~42dp keys, where a small touch
        // offset is the difference between the letter you aimed at and the one above it.
        val h = if (available > 0) minOf(dp(300), available / 2) else dp(260)
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            h,
            Gravity.BOTTOM,
        ).apply { bottomMargin = dp(48) }
        val host: FrameLayout? =
            if (dev.caraalink.settings.AppSettings.webKeyboardFullWidth(context)) rootView else webHost
        if (host == null) return
        host.addView(kb, lp)
        keyboard = kb
        webLogger.log("keyboard shown (${if (host === rootView) "full width" else "in pane"})")
    }

    private fun hideKeyboard() {
        val kb = keyboard ?: return
        (kb.parent as? ViewGroup)?.removeView(kb)
        keyboard = null
    }

    /**
     * The divider's own hit area, wider than the line it draws. Drags are throttled to ~33 Hz:
     * a move event per frame would relayout the AA pane (and rescale its TextureView) faster
     * than the encoder can send frames, for no visible gain.
     */
    private fun buildDivider(): View {
        val holder = FrameLayout(context).apply { setBackgroundColor(Color.parseColor("#22000000")) }
        // A hairline plus a centred knob: on a head unit the grab target has to look grabbable,
        // not like a seam between two panes.
        val line = View(context).apply { setBackgroundColor(Color.parseColor("#668FD3D0")) }
        holder.addView(
            line,
            FrameLayout.LayoutParams(dp(3), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER),
        )
        val knob = View(context).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(6).toFloat()
                setColor(Color.parseColor("#FF8FD3D0"))
            }
        }
        holder.addView(knob, FrameLayout.LayoutParams(dp(10), dp(56), Gravity.CENTER))
        holder.setOnTouchListener { _, ev ->
            val split = splitLayout ?: return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragFraction = split.fraction.coerceIn(minDrag, maxDrag)
                    webLogger.log("drag start ${(dragFraction * 100).toInt()}% webFirst=${split.webFirst}")
                    showDragLine(dragFraction)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    // Only the line moves while the finger is down. Resizing the panes live meant a
                    // layout pass for AA, the WebView and the encoder on every move, which is what
                    // made dragging feel heavy and imprecise.
                    val usable = (split.width - dp(SplitLayout.DIVIDER_DP)).coerceAtLeast(2)
                    // Reference the divider's own left edge, not the AA pane's width: after "swap
                    // sides" AA is on the right, and the old maths dragged the line to the mirror
                    // image of the finger.
                    val fingerX = holder.left + ev.x
                    val dividerFraction = fingerX / usable.toFloat()
                    val aaFraction = if (split.webFirst) 1f - dividerFraction else dividerFraction
                    dragFraction = aaFraction.coerceIn(minDrag, maxDrag)
                    showDragLine(dragFraction)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    hideDragLine()
                    // One relayout, once, after the driver has decided.
                    split.fraction = dragFraction
                    dev.caraalink.settings.AppSettings.setSplitFraction(context, split.fraction)
                    webLogger.log("drag end ${(dragFraction * 100).toInt()}%")
                    scheduleSplitSettle()
                    true
                }
                else -> false
            }
        }
        return holder
    }

    private fun showDragLine(aaFraction: Float) {
        val split = splitLayout ?: return
        val line = dragLine ?: return
        val usable = (split.width - dp(SplitLayout.DIVIDER_DP)).coerceAtLeast(2)
        // The line marks where the divider would sit, which is mirrored when AA is on the right.
        val dividerX = if (split.webFirst) usable * (1f - aaFraction) else usable * aaFraction
        line.visibility = View.VISIBLE
        line.x = dividerX + (dp(SplitLayout.DIVIDER_DP) - dp(3)) / 2f
    }

    private fun hideDragLine() {
        dragLine?.visibility = View.GONE
    }

    override fun onStop() {
        main.removeCallbacks(webPerfLog)
        main.removeCallbacks(splitSettle)
        main.removeCallbacks(closeSplitReport)
        hideKeyboard()
        // Tell the page it is no longer full screen; otherwise YouTube comes back still thinking
        // it is, and the next video opens into a black rectangle.
        runCatching { fullscreenCallback?.onCustomViewHidden() }
        fullscreenView?.let { rootView?.removeView(it) }
        fullscreenView = null
        fullscreenCallback = null
        webPane?.destroy()
        webPane = null
        webHost?.removeAllViews()
        super.onStop()
    }

    private fun dp(v: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics,
    ).toInt()

    private companion object {
        /**
         * Narrowest pane worth handing to Android Auto. Below it the picture is a few pixels of
         * nothing, and negotiating for it costs a session.
         */
        const val MIN_AA_DP = 96
    }
}
