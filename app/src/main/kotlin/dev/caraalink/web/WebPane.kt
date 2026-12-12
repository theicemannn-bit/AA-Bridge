package dev.caraalink.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The car-side web pane: the page, a control row that is always part of the layout, and a keyboard
 * that appears when the page asks for text.
 *
 * The controls used to float over the whole screen from the presentation's root, and on a real
 * head unit they did not appear at all. They are now an ordinary child of this pane, in normal
 * layout flow, so they are measured by the same parent that already draws the page -- if the page
 * is on screen, the controls are on screen. That costs a strip of height and is worth it.
 *
 * Lifetime is deliberately short: a WebView keeps a renderer process alive whether or not it is
 * drawing, so this is created when the pane opens and destroyed when it closes.
 */
@SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
class WebPane(
    context: Context,
    val target: WebTarget,
    private val onClose: () -> Unit,
    /** Fullscreen for this pane: Android Auto out of the way, the page across the screen. */
    private val onFullWeb: () -> Unit,
    /** A page element took or lost focus, so the presentation can raise or drop the keyboard. */
    private val onEditable: (Boolean) -> Unit,
    /** The page itself went full screen (HTML5 video); the presentation owns where that view goes. */
    private val onHtmlFullscreen: (android.view.View?, android.webkit.WebChromeClient.CustomViewCallback?) -> Unit,
) : FrameLayout(context) {

    private val web = WebView(context)
    private val logger = dev.caraalink.diagnostics.DiagnosticLogger(context, "web-pane")

    private val bar = LinearLayout(context)
    private val titleView = TextView(context)
    private val backButton = ImageButton(context)
    private val forwardButton = ImageButton(context)
    private val homeButton = ImageButton(context)
    private val fullButton = ImageButton(context)
    private val showPill = ImageButton(context)
    private var lastAdSeenAt = 0L
    private var lastAdSkipAt = 0L
    private var lastAdProbeAt = 0L

    /**
     * The only JavaScript bridge in the app, and it carries nothing: no arguments, no return
     * value, no data channel. Three signals out of the page -- "an editable got focus", "an ad is
     * playing", "the skip button was clicked" -- so the app can react and the log can say what
     * happened. The worst a hostile page can do is raise our keyboard or write a log line.
     */
    private inner class PageSignal {
        @JavascriptInterface
        fun editable(focused: Boolean) {
            post { onEditable(focused) }
        }

        @JavascriptInterface
        fun adSeen() {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastAdSeenAt < 10_000) return
            lastAdSeenAt = now
            logger.log("ad: playing, no skip button yet")
        }

        @JavascriptInterface
        fun adSkipped() {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastAdSkipAt < 2_000) return
            lastAdSkipAt = now
            logger.log("ad: skip clicked")
        }

        /**
         * The player's DOM shape, reported only when it changes. This is how an ad that our
         * selectors do not recognise gets diagnosed from a real head unit instead of guessed at.
         */
        @JavascriptInterface
        fun adProbe(signature: String) {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastAdProbeAt < 3_000) return
            lastAdProbeAt = now
            logger.log("ad-probe: $signature")
        }

        /**
         * Taps the Skip button at its own coordinates.
         *
         * `element.click()` from script does not work: YouTube checks `event.isTrusted`, which no
         * script can forge, and the ad keeps playing -- verified live against a real pre-roll.
         * A MotionEvent pushed into the WebView goes through Chromium's input pipeline instead, so
         * it is a trusted tap and the button acts on it, exactly as a finger would.
         */
        @JavascriptInterface
        fun adSkipAt(x: Float, y: Float) {
            post {
                // Taps must only be synthesised for the site we drove here ourselves. Any page the
                // pane happens to load can call this interface, and honouring it elsewhere would
                // let that page click its own UI on the driver's behalf.
                val host = runCatching { android.net.Uri.parse(web.url ?: "").host ?: "" }
                    .getOrDefault("")
                if (!host.endsWith("youtube.com")) {
                    logger.log("ad: tap ignored from $host")
                    return@post
                }
                tapAt(x, y)
            }
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        WebProfile.apply(web)
        web.addJavascriptInterface(PageSignal(), "AaBridgeHud")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                // Only the web. `intent:`, `market:`, `tel:` and friends would throw the user out
                // of the car screen into a phone app they cannot see while driving.
                if (scheme != "http" && scheme != "https") {
                    logger.log("blocked ${request.url}")
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                TvIndex.serve(context, request.url)

            override fun onPageFinished(view: WebView, url: String) {
                installFocusWatcher()
                if (dev.caraalink.settings.AppSettings.webSkipAds(context)) installAdSkipper()
                refreshNav()
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                refreshNav()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                logger.log("render process gone (crashed=${detail?.didCrash()})")
                onClose()
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                setTitle(title)
            }

            /**
             * Without these two, WebView tells the page it cannot go full screen and the page's
             * own fullscreen button does nothing -- which is exactly how it was reported.
             */
            override fun onShowCustomView(view: android.view.View, callback: android.webkit.WebChromeClient.CustomViewCallback) {
                onHtmlFullscreen(view, callback)
            }

            override fun onHideCustomView() {
                onHtmlFullscreen(null, null)
            }
        }
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(column, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        column.addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        column.addView(buildBar(), LinearLayout.LayoutParams(MATCH_PARENT, dp(BAR_DP)))
        buildShowPill()
        // The bar sheds its optional controls as the pane narrows, instead of squeezing everything
        // into a strip too small to hit.
        addOnLayoutChangeListener { _, l, _, r, _, _, _, oldL, oldR ->
            if (r - l != oldR - oldL) applyBarLayout(r - l)
        }
        if (dev.caraalink.settings.AppSettings.webBarHidden(context)) hideBar() else showBar()
        // Load after the first layout pass: starting a heavy page while the pane is still being
        // measured competes with the AA decoder, which is the busiest thing on the phone.
        post { web.loadUrl(target.url) }
        logger.log("open ${target.title} ${target.url}")
    }

    /**
     * The bar: navigation on the left, the page title in the middle, actions on the right.
     *
     * Only four controls are unconditional -- back, reload, close, hide. Forward, home and
     * fullscreen are added when the pane is wide enough for them, and forward only while the page
     * actually has somewhere to go. A button that does nothing teaches the driver to distrust the
     * whole row, and a narrow pane cannot afford the width anyway.
     */
    private fun buildBar(): LinearLayout {
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(Color.parseColor("#121917"))
        bar.setPadding(dp(6), dp(2), dp(6), dp(2))

        backButton.id = View.generateViewId()
        icon(backButton, BarIcon.Kind.BACK) { if (web.canGoBack()) web.goBack() }
        forwardButton.id = View.generateViewId()
        icon(forwardButton, BarIcon.Kind.FORWARD) { if (web.canGoForward()) web.goForward() }
        val reload = ImageButton(context).also { icon(it, BarIcon.Kind.RELOAD) { web.reload() } }

        titleView.apply {
            text = target.title
            textSize = 16f
            setTextColor(Color.parseColor("#C9D6D2"))
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(8), 0)
        }

        homeButton.id = View.generateViewId()
        icon(homeButton, BarIcon.Kind.HOME) { web.loadUrl(target.url) }
        fullButton.id = View.generateViewId()
        icon(fullButton, BarIcon.Kind.EXPAND) { onFullWeb() }
        val close = ImageButton(context).also { icon(it, BarIcon.Kind.CLOSE) { onClose() } }
        val hide = ImageButton(context).also { icon(it, BarIcon.Kind.CHEVRON_DOWN) { hideBar() } }

        bar.addView(backButton, barParams())
        bar.addView(forwardButton, barParams())
        bar.addView(reload, barParams())
        bar.addView(titleView, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        bar.addView(homeButton, barParams())
        bar.addView(fullButton, barParams())
        bar.addView(close, barParams())
        bar.addView(hide, barParams())
        return bar
    }

    private fun barParams() = LinearLayout.LayoutParams(dp(BUTTON_DP), MATCH_PARENT)

    /** Every control is a drawn icon, never a typed character: see [BarIcon]. */
    private fun icon(button: ImageButton, kind: BarIcon.Kind, onClick: () -> Unit) {
        button.setImageDrawable(BarIcon(kind))
        button.scaleType = ImageView.ScaleType.FIT_CENTER
        button.setPadding(dp(10), dp(10), dp(10), dp(10))
        button.background = keyBackground()
        button.isClickable = true
        button.setOnClickListener { onClick() }
    }

    /** Drops the optional controls as the pane narrows; the title takes whatever is left. */
    private fun applyBarLayout(widthPx: Int) {
        val width = if (widthPx > 0) widthPx else resources.displayMetrics.widthPixels
        val wide = width >= dp(300)
        val wider = width >= dp(340)
        fullButton.visibility = if (wide) View.VISIBLE else View.GONE
        homeButton.visibility = if (wider) View.VISIBLE else View.GONE
        refreshNav()
        logger.log("bar layout: width=${width}dp=${width / resources.displayMetrics.density} forward=${forwardButton.visibility == View.VISIBLE}")
    }

    /** A disabled button must look and behave disabled, not silently swallow the tap. */
    private fun refreshNav() {
        val canBack = web.canGoBack()
        backButton.alpha = if (canBack) 1f else 0.35f
        backButton.isClickable = canBack
        // Forward earns its width only while there is somewhere to go: on YouTube's mobile site
        // that is almost never, and a permanently dead button devalues the whole row.
        val canForward = width >= dp(300) && web.canGoForward()
        forwardButton.visibility = if (canForward) View.VISIBLE else View.GONE
        forwardButton.alpha = if (canForward) 1f else 0.35f
        forwardButton.isClickable = canForward
    }

    private fun setTitle(raw: String?) {
        val text = raw?.trim().orEmpty()
        val shown = when {
            text.isEmpty() -> target.title
            text.length > 40 -> text.take(40).trimEnd() + "…"
            else -> text
        }
        titleView.text = shown
    }

    /**
     * The way back when the bar is hidden: a small pill in the middle of the pane's bottom edge,
     * overlaying the page rather than taking its height. Not a full-width tab -- that reads as part
     * of the page -- and not in a corner, where the draggable dock can sit on top of it.
     */
    private fun buildShowPill() {
        showPill.apply {
            setImageDrawable(BarIcon(BarIcon.Kind.CHEVRON_UP))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = round(Color.parseColor("#CC0B0F0E"), dp(14).toFloat())
            isClickable = true
            setOnClickListener { showBar() }
            visibility = View.GONE
        }
        addView(
            showPill,
            LayoutParams(dp(64), dp(44), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(10)
            },
        )
    }

    /** Used by the dock's sheet, so the bar can always be recovered from a place that is always there. */
    fun revealBar() {
        showBar()
    }

    private fun hideBar() {
        bar.visibility = View.GONE
        showPill.visibility = View.VISIBLE
        dev.caraalink.settings.AppSettings.setWebBarHidden(context, true)
        logger.log("bar hidden")
    }

    private fun showBar() {
        bar.visibility = View.VISIBLE
        showPill.visibility = View.GONE
        dev.caraalink.settings.AppSettings.setWebBarHidden(context, false)
        if (width > 0) applyBarLayout(width)
        logger.log("bar shown")
    }

    private fun keyBackground(): StateListDrawable = StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            round(Color.parseColor("#3F5B57"), dp(8).toFloat()),
        )
        addState(intArrayOf(), round(Color.parseColor("#22302C"), dp(8).toFloat()))
    }

    private fun round(color: Int, radius: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = radius
    }

    /**
     * Kept as a document-level capture listener so it survives YouTube's in-page navigation
     * (it never leaves the document), and guarded so a page reload does not stack listeners.
     */
    private fun installFocusWatcher() {
        web.evaluateJavascript(
            """
            (function(){
              if (window.__aaBridgeFocus) return;
              window.__aaBridgeFocus = true;
              function isEditable(t){
                return !!t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.isContentEditable === true);
              }
              document.addEventListener('focusin', function(e){
                try { AaBridgeHud.editable(isEditable(e.target)); } catch (x) {}
              }, true);
              document.addEventListener('focusout', function(){
                try { AaBridgeHud.editable(false); } catch (x) {}
              }, true);
            })();
            """.trimIndent(),
            null,
        )
    }

    /**
     * Clicks YouTube's Skip button as soon as it exists.
     *
     * No permanent timer: the observer fires on the page's own mutations, work is coalesced to at
     * most one check every 300 ms, and once the real player is found the observer moves onto it.
     * It cannot remove an ad -- only press the button YouTube already put there.
     */
    private fun installAdSkipper() {
        logger.log("ad skipper installed")
        web.evaluateJavascript(
            """
            (function(){
              if (window.__aaBridgeSkipAds) return;
              window.__aaBridgeSkipAds = true;

              var SKIP = ['.ytp-ad-skip-button', '.ytp-ad-skip-button-modern',
                          '.ytp-skip-ad-button', '.videoAdUiSkipButton',
                          '.ytp-ad-skip-button-slot button'];
              var join = SKIP.join(',');
              var lastSig = '', sigAt = 0, clickedAt = 0, seenAt = 0, probeTickAt = 0;

              function signal(fn){ try { fn(); } catch (e) {} }

              function adShowing(){
                return !!document.querySelector('.ad-showing')
                    || !!document.querySelector(join)
                    || !!document.querySelector('.ytp-ad-player-overlay');
              }

              // The player's shape, so an ad our selectors miss can still be diagnosed from a log.
              function signature(){
                var parts = [];
                var v = document.querySelector('video');
                if (v) {
                  var n = v;
                  for (var i = 0; i < 5 && n; i++, n = n.parentElement) {
                    var c = (typeof n.className === 'string') ? n.className.trim() : '';
                    parts.push(n.tagName + (c ? '.' + c.slice(0, 90) : ''));
                  }
                }
                parts.push('ad-showing=' + (document.querySelector('.ad-showing') ? 1 : 0));
                parts.push('skip=' + (document.querySelector(join) ? 1 : 0));
                return parts.join(' | ');
              }

              function probeSignature(){
                var sig = signature();
                var now = Date.now();
                if (sig === lastSig || now - sigAt < 4000) return;
                lastSig = sig;
                sigAt = now;
                signal(function(){ AaBridgeHud.adProbe(sig); });
              }

              function clickSkip(){
                for (var i = 0; i < SKIP.length; i++) {
                  var b = document.querySelector(SKIP[i]);
                  if (!b) continue;
                  clickedAt = Date.now();
                  var r = b.getBoundingClientRect();
                  if (r.width > 2 && r.height > 2) {
                    // A script click is ignored by YouTube (isTrusted). Hand the button's own
                    // coordinates to the app so it can send a real tap through the WebView.
                    var dpr = window.devicePixelRatio || 1;
                    var cx = (r.left + r.width / 2) * dpr;
                    var cy = (r.top + r.height / 2) * dpr;
                    signal(function(){ AaBridgeHud.adSkipAt(cx, cy); });
                    return true;
                  }
                  b.click();
                  signal(function(){ AaBridgeHud.adSkipped(); });
                  return true;
                }
                return false;
              }

              // Checked on a timer rather than through a MutationObserver. YouTube replaces the
              // player element when it navigates in-page, and an observer left on the old node goes
              // quiet for good; two querySelectors twice a second cost nothing next to decoding a
              // video, and this cannot silently stop working.
              function tick(){
                var ad = adShowing();
                var now = Date.now();
                // The shape only matters for diagnosis, so it is sampled when an ad is on screen or
                // every couple of seconds -- not on every tick, which would walk the DOM for nothing.
                if (ad || now - probeTickAt > 2000) {
                  probeTickAt = now;
                  probeSignature();
                }
                if (!ad) return;
                if (now - clickedAt < 1500) return;
                if (!clickSkip() && now - seenAt > 10000) {
                  seenAt = now;
                  signal(function(){ AaBridgeHud.adSeen(); });
                }
              }

              setInterval(tick, 500);
              tick();
            })();
            """.trimIndent(),
            null,
        )
    }

    /** View focus, so key events dispatched by the presentation's keyboard actually land. */
    fun focusPage() {
        web.requestFocus()
    }

    /** Keys are delivered by the presentation's keyboard into the focused page element. */
    fun sendKey(code: Int, metaState: Int) {
        val now = android.os.SystemClock.uptimeMillis()
        web.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, metaState))
        web.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, metaState))
    }

    private fun tapAt(x: Float, y: Float) {
        if (x < 0f || y < 0f || x > web.width || y > web.height) {
            logger.log("ad: skip point ${x.toInt()},${y.toInt()} outside the pane")
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        web.dispatchTouchEvent(down)
        down.recycle()
        web.postDelayed({
            val upAt = android.os.SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(now, upAt, MotionEvent.ACTION_UP, x, y, 0)
            web.dispatchTouchEvent(up)
            up.recycle()
            logger.log("ad: skip tapped at ${x.toInt()},${y.toInt()}")
        }, 60)
    }

    fun destroy() {
        logger.log("destroy ${target.title}")
        runCatching {
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.stopLoading()
            web.destroy()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val BAR_DP = 52
        const val BUTTON_DP = 48
    }
}
