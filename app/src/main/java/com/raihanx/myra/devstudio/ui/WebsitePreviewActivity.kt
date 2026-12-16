package com.raihanx.myra.devstudio.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import com.raihanx.myra.databinding.ActivityWebsitePreviewBinding
import java.io.File

class WebsitePreviewActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ENTRY_HTML = "entry_html"
        const val EXTRA_TITLE = "site_title"
    }

    private lateinit var binding: ActivityWebsitePreviewBinding
    private var isFullscreen = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWebsitePreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val htmlPath = intent.getStringExtra(EXTRA_ENTRY_HTML).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Live Website Preview" }
        val entryFile = File(htmlPath)
        val projectRootCanon = entryFile.parentFile?.canonicalPath.orEmpty()

        binding.tvPreviewTitle.text = "$title (Mobile)"
        binding.btnBack.setOnClickListener { finish() }

        binding.webPreview.apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = true
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    if (uri.scheme == "file" && projectRootCanon.isNotBlank()) {
                        val path = uri.path.orEmpty()
                        val canon = runCatching { File(path).canonicalPath }.getOrDefault("")
                        // Isolate preview navigation within this website project directory
                        if (!canon.startsWith(projectRootCanon)) {
                            return true
                        }
                    }
                    return false
                }
            }
            webChromeClient = WebChromeClient()

            if (entryFile.exists()) {
                loadUrl("file://${entryFile.absolutePath}")
            } else {
                loadData("<html><body style='background:#090B14;color:#fff;font-family:sans-serif;padding:24px'><h2>No index.html found</h2></body></html>", "text/html", "UTF-8")
            }
        }

        binding.btnReloadPreview.setOnClickListener { binding.webPreview.reload() }

        binding.btnViewportMobile.setOnClickListener { applyViewport(title, "Mobile", widthPx = null, wide = false, scalePct = 100) }
        binding.btnViewportTablet.setOnClickListener { applyViewport(title, "Tablet", widthDp = 768, wide = true, scalePct = 80) }
        binding.btnViewportDesktop.setOnClickListener { applyViewport(title, "Desktop", widthDp = 1280, wide = true, scalePct = 55) }

        binding.btnToggleFullscreen.setOnClickListener { setFullscreen(true) }
        binding.btnExitFullscreen.setOnClickListener { setFullscreen(false) }
    }

    private fun applyViewport(
        title: String,
        label: String,
        widthPx: Int? = null,
        widthDp: Int? = null,
        wide: Boolean,
        scalePct: Int
    ) {
        binding.tvPreviewTitle.text = "$title ($label)"
        val lp = binding.webPreview.layoutParams
        if (widthPx == null && widthDp == null) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            val density = resources.displayMetrics.density
            val screenWidth = resources.displayMetrics.widthPixels
            val targetPx = ((widthDp ?: 390) * density).toInt()
            lp.width = minOf(screenWidth, targetPx)
        }
        binding.webPreview.layoutParams = lp
        binding.webPreview.settings.useWideViewPort = wide
        binding.webPreview.settings.loadWithOverviewMode = wide
        binding.webPreview.setInitialScale(if (wide) scalePct else 0)
        binding.webPreview.reload()
    }

    private fun setFullscreen(full: Boolean) {
        isFullscreen = full
        binding.layoutPreviewTopBar.visibility = if (full) View.GONE else View.VISIBLE
        binding.btnExitFullscreen.visibility = if (full) View.VISIBLE else View.GONE
    }

    override fun onDestroy() {
        binding.webPreview.stopLoading()
        binding.webPreview.destroy()
        super.onDestroy()
    }
}
