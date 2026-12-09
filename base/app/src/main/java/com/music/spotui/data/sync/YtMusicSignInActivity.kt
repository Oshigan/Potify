package com.music.spotui.data.sync

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Interactive Google / YouTube Music WebView sign-in for Liked Music sync.
 * Runs in the isolated "ytmusic_sync" WebView profile of [YtMusicSyncClient].
 */
class YtMusicSignInActivity : ComponentActivity() {
    private var web: WebView? = null
    private var completed = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pageHost = YtMusicSyncClient.host(this)
        val view = pageHost.signInView(
            activity = this,
            signInUrl = YtMusicSyncClient.SIGN_IN_URL,
            finished = { url ->
                YtMusicSyncClient.signInDone(url) &&
                    YtMusicSyncClient.signedIn(pageHost.cookies().getCookie(YtMusicSyncClient.ORIGIN))
            },
            signedIn = YtMusicSyncClient::signedIn,
        ) { ok ->
            if (completed) return@signInView
            completed = true
            runCatching { pageHost.cookies().flush() }
            setResult(if (ok) RESULT_OK else RESULT_CANCELED)
            finish()
        }
        web = view
        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(view)
        }
        setContentView(container)
        ViewCompat.setOnApplyWindowInsetsListener(container) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = web
                if (w != null && w.canGoBack()) {
                    w.goBack()
                } else {
                    setResult(RESULT_CANCELED)
                    finish()
                }
            }
        })
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, YtMusicSignInActivity::class.java)
    }
}
