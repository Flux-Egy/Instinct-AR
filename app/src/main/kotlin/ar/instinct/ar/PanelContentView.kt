package ar.instinct.ar

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * Real content inside a floating panel. A web panel gets a live WebView; the view is moved and sized
 * to the panel's rectangle in the reference frame, so it sits exactly where the painter draws the
 * panel chrome around it.
 */
class PanelContentView(context: Context) : FrameLayout(context) {

    private var web: WebView? = null
    private var currentUrl: String? = null

    init {
        // No outline clipping: with an outline the view can end up drawing nothing at all, and a
        // panel whose page is invisible is worse than a page with square corners.
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = 12f
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun show(url: String) {
        if (currentUrl == url && web != null) return
        currentUrl = url
        // `also`, not `apply`: inside apply the receiver is the WebView, so addView(this) made the
        // WebView its own child and the view tree walked itself until the stack died.
        val view = web ?: WebView(context).also { created ->
            created.settings.javaScriptEnabled = true
            created.settings.domStorageEnabled = true
            created.settings.loadWithOverviewMode = true
            created.settings.useWideViewPort = true
            // Pages must look the way their authors made them. Android darkens web content by
            // default on a dark theme, which turned a white reference page into a black one.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                created.settings.isAlgorithmicDarkeningAllowed = false
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                created.settings.forceDark = WebSettings.FORCE_DARK_OFF
            }
            created.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    Log.i(TAG, "page finished $url")
                }

                override fun onReceivedError(
                    view: WebView,
                    request: WebResourceRequest,
                    error: WebResourceError
                ) {
                    Log.i(TAG, "page error ${error.errorCode} ${request.url}")
                }
            }
            created.setBackgroundColor(Color.WHITE)
            created.layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            if (created.parent == null) addView(created)
            web = created
        }
        view.loadUrl(url)
        visibility = View.VISIBLE
    }

    fun reload() {
        web?.reload()
    }

    /** True when the page went back; false when there was nowhere to go. */
    fun goBack(): Boolean {
        val view = web ?: return false
        if (!view.canGoBack()) return false
        view.goBack()
        return true
    }

    fun clear() {
        currentUrl = null
        visibility = View.GONE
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
        web?.destroy()
        web = null
        currentUrl = null
    }

    private companion object {
        const val TAG = "InstinctWeb"
    }
}
