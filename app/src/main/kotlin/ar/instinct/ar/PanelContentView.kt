package ar.instinct.ar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * Real content inside a floating panel. A web panel gets a live WebView; the view is moved and sized
 * to the panel's rectangle in the reference frame, so it sits exactly where the painter draws the
 * panel chrome around it.
 *
 * The panel also says what it is doing while a page is not on screen: it shows an Arabic loading
 * state until the page paints, and an Arabic error state with a retry control when the page cannot
 * be reached. Before this, a slow page was a blank white rectangle and a dead host was the same
 * white rectangle forever, which looks exactly like a panel that failed.
 */
class PanelContentView(context: Context) : FrameLayout(context) {

    private enum class State { LOADING, READY, ERROR }

    private var web: WebView? = null
    private var currentUrl: String? = null
    private var mainFrameFailed = false
    private var state = State.READY
    private var lastMetric = ""

    /** Told every address the page reaches, so a window's address bar can follow it. */
    var onUrlChanged: ((String) -> Unit)? = null

    private val card: LinearLayout
    private val spinner: ProgressBar
    private val title: TextView
    private val detail: TextView
    private val retry: Button

    init {
        // No outline clipping: with an outline the view can end up drawing nothing at all, and a
        // panel whose page is invisible is worse than a page with square corners.
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = 12f
        }
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        spinner = ProgressBar(context).apply {
            isIndeterminate = true
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { bottomMargin = dp(12) }
        }
        title = TextView(context).apply {
            textSize = 17f
            setTextColor(0xFF141416.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        detail = TextView(context).apply {
            textSize = 14f
            setTextColor(0xFF5A5A60.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        retry = Button(context).apply {
            text = "إعادة المحاولة"
            textSize = 15f
            isAllCaps = false
            setTextColor(Color.WHITE)
            // A pill on the light card, so the control belongs to this interface rather than to the
            // platform's default grey button.
            background = GradientDrawable().apply {
                setColor(0xFF141416.toInt())
                cornerRadius = dp(23).toFloat()
            }
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(dp(190), dp(46)).apply { topMargin = dp(16) }
            setOnClickListener {
                Log.i(TAG, "web retry tap")
                retryLoad()
            }
        }
        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.WHITE)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            addView(spinner)
            addView(title)
            addView(detail)
            addView(retry)
            visibility = View.GONE
        }
        addView(card)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWeb(): WebView {
        val created = WebView(context)
        created.settings.javaScriptEnabled = true
        created.settings.domStorageEnabled = true
        created.settings.loadWithOverviewMode = true
        created.settings.useWideViewPort = true
        // Pinch and double-tap zoom on a real page. The platform's own zoom buttons are hidden
        // because the panel chrome is the only chrome: two grey buttons floating over a page would
        // be a second set of controls drawn on top of the content.
        created.settings.setSupportZoom(true)
        created.settings.builtInZoomControls = true
        created.settings.displayZoomControls = false
        // Pages must look the way their authors made them. Android darkens web content by
        // default on a dark theme, which turned a white reference page into a black one.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            created.settings.isAlgorithmicDarkeningAllowed = false
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            created.settings.forceDark = WebSettings.FORCE_DARK_OFF
        }
        // A page that scrolls under the finger must say so in the log, so CI can prove the swipe
        // reached the page and not the panel behind it.
        created.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (scrollY != oldScrollY) Log.i(TAG, "page scroll y=$scrollY")
        }
        created.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                mainFrameFailed = false
                setState(State.LOADING, "started")
            }

            override fun onPageFinished(view: WebView, url: String) {
                onUrlChanged?.invoke(url)
                // The page the WebView actually has, which is not the url the app asked for once the
                // user follows a link. The ready line prints the requested url, so a step that wants
                // to prove a press reached the page needs this one.
                Log.i(TAG, "page landed $url")
                // A failed main frame still finishes: the WebView paints its own error page first.
                // Keeping the panel's own error state on top of it is the honest picture.
                if (mainFrameFailed) return
                setState(State.READY, "finished")
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) error.errorCode else 0
                Log.i(TAG, "page error $code ${request.url}")
                if (request.isForMainFrame) {
                    mainFrameFailed = true
                    setState(State.ERROR, "err=$code")
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                Log.i(TAG, "http error ${errorResponse.statusCode} ${request.url}")
                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                    mainFrameFailed = true
                    setState(State.ERROR, "http=${errorResponse.statusCode}")
                }
            }
        }
        // A page that scrolls under the finger must say so in the log, so CI can prove the swipe
        // reached the page and not the window behind it.
        created.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (scrollY != oldScrollY) Log.i(TAG, "page scroll y=$scrollY")
        }
        created.setBackgroundColor(Color.WHITE)
        created.layoutParams = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        // Index 0 so the state card, which is already a child, stays drawn above the page.
        addView(created, 0)
        web = created
        return created
    }

    fun show(url: String) {
        val failed = state == State.ERROR
        if (currentUrl == url && web != null && !failed) return
        currentUrl = url
        lastMetric = ""
        val view = web ?: createWeb()
        mainFrameFailed = false
        setState(State.LOADING, "request")
        view.loadUrl(url)
        visibility = View.VISIBLE
        startMetrics()
    }

    /** Loads the page again after a failure, and says so while it tries. */
    fun retryLoad() {
        val view = web ?: return
        mainFrameFailed = false
        setState(State.LOADING, "retry")
        view.reload()
        startMetrics()
    }

    fun reload() {
        val view = web ?: return
        mainFrameFailed = false
        setState(State.LOADING, "reload")
        view.reload()
        startMetrics()
    }

    /** True when the page went back; false when there was nowhere to go. */
    fun goBack(): Boolean {
        val view = web ?: return false
        if (!view.canGoBack()) {
            Log.i(TAG, "back=nowhere")
            return false
        }
        view.goBack()
        Log.i(TAG, "back=went")
        return true
    }

    /** Stops the page's audio and timers while the interface is not on screen. */
    fun pauseForBackground() {
        val view = web ?: return
        view.onPause()
        view.pauseTimers()
        Log.i(TAG, "web paused for background ${currentUrl ?: ""}")
    }

    /** Lets the page run again when the interface comes back. */
    fun resumeAfterBackground() {
        val view = web ?: return
        view.onResume()
        view.resumeTimers()
        Log.i(TAG, "web resumed from background ${currentUrl ?: ""}")
    }

    fun clear() {
        currentUrl = null
        state = State.READY
        card.visibility = View.GONE
        visibility = View.GONE
        removeCallbacks(metricTick)
        web?.let { view ->
            view.loadUrl("about:blank")
            // Drop the back stack too. Opening and closing panels for an hour left one entry per
            // page behind, and every entry holds the page it came from.
            view.clearHistory()
        }
    }

    /** Stops page script and timers while the app is not on screen. */
    fun pausePage() {
        web?.onPause()
        web?.pauseTimers()
    }

    /** Lets page script and timers run again when the app comes back. */
    fun resumePage() {
        web?.onResume()
        web?.resumeTimers()
    }

    /**
     * Gives the page back on a trim-memory request. The caller only asks when the app is not on
     * screen, and the url is forgotten so the panel reloads it rather than showing an empty frame.
     */
    fun trim() {
        currentUrl = null
        web?.let { view ->
            view.stopLoading()
            view.loadUrl("about:blank")
            view.clearHistory()
        }
    }

    fun destroy() {
        removeCallbacks(metricTick)
        web?.destroy()
        web = null
        currentUrl = null
    }

    private fun setState(next: State, detailLog: String) {
        state = next
        when (next) {
            State.LOADING -> {
                spinner.visibility = View.VISIBLE
                retry.visibility = View.GONE
                title.text = "جارٍ تحميل الصفحة"
                detail.text = ""
                showCard()
                Log.i(TAG, "web state loading ${currentUrl ?: ""} $detailLog")
            }
            State.READY -> {
                card.visibility = View.GONE
                Log.i(TAG, "web state ready ${currentUrl ?: ""}")
            }
            State.ERROR -> {
                spinner.visibility = View.GONE
                retry.visibility = View.VISIBLE
                title.text = "تعذّر تحميل الصفحة"
                detail.text = "تحقّق من الاتصال ثم أعد المحاولة"
                showCard()
                Log.i(TAG, "web state error ${currentUrl ?: ""} $detailLog")
            }
        }
    }

    private fun showCard() {
        card.bringToFront()
        card.visibility = View.VISIBLE
    }

    /**
     * Follows the page's scroll offset and zoom so a swipe or a double tap leaves a number in the
     * log next to the capture. Without this the only evidence a page scrolled would be the picture,
     * and a picture of a page can look identical before and after a scroll.
     */
    private fun startMetrics() {
        removeCallbacks(metricTick)
        postDelayed(metricTick, 900)
    }

    private val metricTick = object : Runnable {
        override fun run() {
            measure()
            postDelayed(this, 700)
        }
    }

    private fun measure() {
        val view = web ?: return
        if (visibility != View.VISIBLE || state == State.LOADING) return
        view.evaluateJavascript(SCRIPT) { value ->
            val clean = value?.trim()?.trim('"') ?: return@evaluateJavascript
            if (clean == lastMetric) return@evaluateJavascript
            lastMetric = clean
            Log.i(TAG, "web metric $clean")
        }
    }

    private companion object {
        const val TAG = "InstinctWeb"

        /**
         * Returns the scroll offset in CSS pixels and the visual viewport scale, which is what
         * changes when the page is scrolled or zoomed.
         */
        const val SCRIPT =
            "(function(){var y=Math.round(window.scrollY||0);" +
                "var v=window.visualViewport;var z=v?v.scale:1;" +
                "return 'y='+y+' scale='+(Math.round(z*100)/100);})()"
    }
}
