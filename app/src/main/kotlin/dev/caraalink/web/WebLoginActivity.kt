package dev.caraalink.web

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Sign-in on the phone, for the session the car pane will use.
 *
 * A WebView's cookies live in the app's data directory, not in the instance, so whatever is
 * signed in here is already signed in on the car's screen -- there is no token to copy and no
 * account to export. This only exists because typing an email and password with a remote
 * control is miserable.
 */
class WebLoginActivity : AppCompatActivity() {

    private lateinit var web: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        WebProfile.apply(web)
        web.webViewClient = WebViewClient()
        // Straight to Google's sign-in for YouTube, not the YouTube front page: the whole point of
        // this screen is the form, and finding the account menu on a phone-sized site is exactly
        // the friction it exists to remove. `continue` sends the user back to YouTube when done,
        // and an account that is already signed in is redirected instead of asked twice.
        web.loadUrl(SIGN_IN)

        val hint = TextView(this).apply {
            text = getString(dev.caraalink.R.string.web_login_hint)
            setTextColor(Color.parseColor("#B9C6C4"))
            textSize = 13f
            setPadding(24, 16, 24, 16)
            setBackgroundColor(Color.parseColor("#E6000000"))
        }
        val done = Button(this).apply {
            text = getString(dev.caraalink.R.string.web_login_done)
            setOnClickListener { finish() }
        }
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E6000000"))
            addView(hint)
            addView(done)
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(bottom, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
    }

    @Deprecated("The base implementation is the fallback; going back inside the page is the point.")
    override fun onBackPressed() {
        if (this::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        runCatching {
            (web.parent as? android.view.ViewGroup)?.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }

    private companion object {
        const val SIGN_IN =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F"
    }
}
