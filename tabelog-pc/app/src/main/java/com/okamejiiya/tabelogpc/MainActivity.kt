package com.okamejiiya.tabelogpc

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var progress: ProgressBar
    private lateinit var btnBack: Button
    private lateinit var btnForward: Button

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    // 地図の現在地ボタンが位置情報を求めたとき、Android の許可を取ってから答える
    private var pendingGeo: Pair<String, GeolocationPermissions.Callback>? = null
    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val granted = result.values.any { it }
            pendingGeo?.let { (origin, callback) -> callback.invoke(origin, granted, false) }
            pendingGeo = null
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // targetSdk 35 以降は画面の端まで描画されるので、ステータスバーとナビゲーションバーの分だけ内側に寄せる
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        web = findViewById(R.id.web)
        progress = findViewById(R.id.progress)
        btnBack = findViewById(R.id.btnBack)
        btnForward = findViewById(R.id.btnForward)
        setUpWebView()
        setUpButtons()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) {
                    web.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (savedInstanceState != null && web.restoreState(savedInstanceState) != null) return
        val url = urlFromIntent(intent) ?: prefs.getString(KEY_LAST_URL, null) ?: TabelogUrls.HOME
        web.loadUrl(url)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        urlFromIntent(intent)?.let { web.loadUrl(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        web.url?.let { prefs.edit().putString(KEY_LAST_URL, it).apply() }
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    /** 共有（ACTION_SEND）またはリンク（ACTION_VIEW）で渡された URL を PC 版の URL にして返す */
    private fun urlFromIntent(intent: Intent?): String? {
        val raw = when (intent?.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                TabelogUrls.extractUrl(text).also {
                    if (it == null) Toast.makeText(this, R.string.no_url, Toast.LENGTH_LONG).show()
                }
            }
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return null
        return TabelogUrls.toPcUrl(raw)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setUpWebView() {
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.setGeolocationEnabled(true)
        // PC 用のページを画面幅に収めて表示し、ピンチで拡大できるようにする（Chrome の「PC 版サイト」と同じ考え方）
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        // 縮小表示でも本文の文字が小さくなりすぎないよう、段落の文字を自動で大きくする
        s.layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
        s.textZoom = prefs.getInt(KEY_TEXT_ZOOM, 100)

        val defaultUa = s.userAgentString
        s.userAgentString = TabelogUrls.desktopUserAgent(defaultUa)
        // UA 文字列だけでなく、Client Hints（Sec-CH-UA-Mobile など）でもスマホと判定されないようにする
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            val major = TabelogUrls.chromeMajorVersion(defaultUa)
            val brands = listOf(
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Google Chrome").setMajorVersion(major).setFullVersion("$major.0.0.0").build(),
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Chromium").setMajorVersion(major).setFullVersion("$major.0.0.0").build(),
                UserAgentMetadata.BrandVersion.Builder()
                    .setBrand("Not_A Brand").setMajorVersion("24").setFullVersion("24.0.0.0").build(),
            )
            WebSettingsCompat.setUserAgentMetadata(
                s,
                UserAgentMetadata.Builder()
                    .setBrandVersionList(brands)
                    .setFullVersion("$major.0.0.0")
                    .setPlatform("Windows")
                    .setPlatformVersion("15.0.0")
                    .setArchitecture("x86")
                    .setBitness(64)
                    .setModel("")
                    .setMobile(false)
                    .build(),
            )
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                val scheme = request.url.scheme?.lowercase()
                if (scheme != "http" && scheme != "https") {
                    // tel: や mailto:、地図アプリへのリンクなどは対応するアプリに任せる
                    openExternally(request.url)
                    return true
                }
                val host = request.url.host?.lowercase()
                if (host == "s.tabelog.com") {
                    view.loadUrl(TabelogUrls.toPcUrl(url))
                    return true
                }
                if (TabelogUrls.opensInApp(host)) return false
                // お店の公式サイトや予約サイトなど、食べログ以外はブラウザで開く
                openExternally(request.url)
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                updateNavButtons()
            }

            override fun onPageFinished(view: WebView, url: String?) {
                updateNavButtons()
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                updateNavButtons()
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    Toast.makeText(this@MainActivity, R.string.load_error, Toast.LENGTH_LONG).show()
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                if (hasLocationPermission()) {
                    callback.invoke(origin, true, false)
                } else {
                    pendingGeo = origin to callback
                    locationPermission.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                }
            }
        }
    }

    private fun setUpButtons() {
        btnBack.setOnClickListener { if (web.canGoBack()) web.goBack() }
        btnForward.setOnClickListener { if (web.canGoForward()) web.goForward() }
        findViewById<Button>(R.id.btnHome).setOnClickListener { web.loadUrl(TabelogUrls.HOME) }
        findViewById<Button>(R.id.btnRanking).setOnClickListener {
            val sorted = web.url?.let(TabelogUrls::withRankingSort)
            if (sorted != null) {
                web.loadUrl(sorted)
            } else {
                Toast.makeText(this, R.string.ranking_not_list, Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.btnText).setOnClickListener { cycleTextZoom() }
        findViewById<Button>(R.id.btnMore).setOnClickListener { showMoreMenu(it) }
        updateNavButtons()
    }

    private fun showMoreMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, MENU_RELOAD, 0, R.string.menu_reload)
        popup.menu.add(0, MENU_OPEN_BROWSER, 1, R.string.menu_open_browser)
        popup.menu.add(0, MENU_SHARE, 2, R.string.menu_share)
        popup.menu.add(0, MENU_COPY, 3, R.string.menu_copy)
        popup.setOnMenuItemClickListener { item ->
            val url = web.url ?: TabelogUrls.HOME
            when (item.itemId) {
                MENU_RELOAD -> web.reload()
                MENU_OPEN_BROWSER -> openExternally(Uri.parse(url))
                MENU_SHARE -> startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, listOfNotNull(web.title, url).joinToString("\n")),
                        null,
                    ),
                )
                MENU_COPY -> {
                    getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("URL", url))
                    Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
                }
            }
            true
        }
        popup.show()
    }

    private fun cycleTextZoom() {
        val current = web.settings.textZoom
        val next = TEXT_ZOOMS.firstOrNull { it > current } ?: TEXT_ZOOMS.first()
        web.settings.textZoom = next
        prefs.edit().putInt(KEY_TEXT_ZOOM, next).apply()
        Toast.makeText(this, getString(R.string.text_size_toast, next), Toast.LENGTH_SHORT).show()
    }

    private fun updateNavButtons() {
        btnBack.isEnabled = web.canGoBack()
        btnForward.isEnabled = web.canGoForward()
        btnBack.alpha = if (btnBack.isEnabled) 1f else 0.35f
        btnForward.alpha = if (btnForward.isEnabled) 1f else 0.35f
    }

    /**
     * 食べログ以外のリンクを外部で開く。食べログのリンクを「ブラウザで開く」ときは、
     * 食べログアプリに横取りされないよう、ブラウザを明示して開く。
     */
    private fun openExternally(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        if (TabelogUrls.isTabelogHost(uri.host?.lowercase())) {
            val browser = packageManager.resolveActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName
            if (browser != null && browser != "android") intent.setPackage(browser)
        }
        runCatching { startActivity(intent) }
            .onFailure { Toast.makeText(this, uri.toString(), Toast.LENGTH_LONG).show() }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val KEY_LAST_URL = "last_url"
        const val KEY_TEXT_ZOOM = "text_zoom"
        val TEXT_ZOOMS = listOf(100, 115, 130, 150, 175)
        const val MENU_RELOAD = 1
        const val MENU_OPEN_BROWSER = 2
        const val MENU_SHARE = 3
        const val MENU_COPY = 4
    }
}
