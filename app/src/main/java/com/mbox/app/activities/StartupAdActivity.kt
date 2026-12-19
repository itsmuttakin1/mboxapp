package com.mbox.app.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.mbox.app.R
import com.mbox.app.databinding.ActivityStartupAdBinding
import com.mbox.app.security.InputValidator
import com.mbox.app.utils.Constants

class StartupAdActivity : AppCompatActivity() {

    private lateinit var binding: ActivityStartupAdBinding
    private var timer: CountDownTimer? = null
    private var canSkip = false
    private var navigatedToHome = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStartupAdBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val adUrl = intent.getStringExtra(Constants.EXTRA_SMARTLINK_URL).orEmpty()
        val countdownSec = intent.getIntExtra(Constants.EXTRA_COUNTDOWN_SEC, 10).coerceIn(3, 60)
        val skipEnabled = intent.getBooleanExtra(Constants.EXTRA_SKIP_ENABLED, true)

        if (!InputValidator.isSafeWebUrl(adUrl)) {
            openHomeAndFinish()
            return
        }

        setupBackHandler()
        setupWebView(adUrl)

        binding.btnSkipAds.setOnClickListener {
            if (canSkip) {
                openHomeAndFinish()
            }
        }

        if (!skipEnabled) {
            // Even if skipEnabled is configured false, unlock after countdown so user is never trapped
            startCountdown(countdownSec)
        } else {
            startCountdown(countdownSec)
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.webViewAd.canGoBack()) {
                    binding.webViewAd.goBack()
                } else if (canSkip) {
                    openHomeAndFinish()
                }
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(adUrl: String) {
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(binding.webViewAd, true)
        }
        binding.webViewAd.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            loadWithOverviewMode = true
            useWideViewPort = true
            userAgentString = userAgentString.replace("; wv", "")
        }

        binding.webViewAd.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message?
            ): Boolean {
                val href = view?.hitTestResult?.extra
                if (!href.isNullOrBlank() && InputValidator.isSafeWebUrl(href)) {
                    view.loadUrl(href)
                }
                return false
            }
        }

        binding.webViewAd.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return true
                // Only keep safe http/https URLs inside this WebView; block intent://, market://, etc.
                return !InputValidator.isSafeWebUrl(url)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                binding.progressWebLoading.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                binding.progressWebLoading.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    binding.progressWebLoading.visibility = View.GONE
                }
            }
        }

        binding.webViewAd.loadUrl(adUrl)
    }

    private fun startCountdown(seconds: Int) {
        val totalMs = seconds * 1000L
        binding.btnSkipAds.isEnabled = false
        binding.btnSkipAds.alpha = 0.5f

        timer = object : CountDownTimer(totalMs, 250L) {
            override fun onTick(millisUntilFinished: Long) {
                val secsLeft = ((millisUntilFinished + 999L) / 1000L).toInt().coerceAtLeast(1)
                binding.tvCountdown.text = "${secsLeft}s"
                val elapsed = totalMs - millisUntilFinished
                binding.progressCountdown.progress = ((elapsed * 100L) / totalMs).toInt().coerceIn(0, 100)
            }

            override fun onFinish() {
                binding.progressCountdown.progress = 100
                enableSkipImmediately(getString(R.string.skip_ads))
            }
        }.start()
    }

    private fun enableSkipImmediately(label: String) {
        canSkip = true
        binding.tvCountdown.text = "Ready"
        binding.btnSkipAds.text = label
        binding.btnSkipAds.isEnabled = true
        binding.btnSkipAds.alpha = 1.0f
    }

    private fun openHomeAndFinish() {
        if (navigatedToHome) return
        navigatedToHome = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onDestroy() {
        timer?.cancel()
        timer = null
        binding.webViewAd.apply {
            stopLoading()
            loadUrl("about:blank")
            clearHistory()
            removeAllViews()
            destroy()
        }
        super.onDestroy()
    }
}
