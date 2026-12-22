package tn.ennour.maan

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** وضع المرافق: يعرض لوحة المرافق (نفس لوحة الويب) داخل التطبيق. */
class GuideActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var geoOrigin: String? = null
    private var geoCallback: GeolocationPermissions.Callback? = null
    private val locPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        geoCallback?.invoke(geoOrigin, Loc.allowed(this), false)
        geoCallback = null
    }
    // 🎙️ الميكروفون: اللوحة تطلبو كي المرافق يسجّل رسالة صوتية
    private var micRequest: PermissionRequest? = null
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val r = micRequest; micRequest = null
        if (r != null) { if (ok) r.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) else r.deny() }
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** الجسر مع اللوحة: توكن المرافق باش النجدة ترنّ في التليفون كيف المنبّه. */
    inner class Bridge {
        @JavascriptInterface
        fun setGuideToken(token: String?) {
            val t = (token ?: "").trim()
            if (t.isNotEmpty() && !t.matches(Regex("^[a-f0-9]{64}$"))) return
            GuideAlarm.setToken(this@GuideActivity, t)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // الشاشة تبقى مضيئة حتى يبقى إنذار الاستغاثة يعمل
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false   // صوت الإنذار بدون لمس
        web.settings.setGeolocationEnabled(true)
        web.addJavascriptInterface(Bridge(), "MaanApp")
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        alarmFlags(intent)
        web.webChromeClient = object : WebChromeClient() {       // نوافذ التأكيد + إذن الموقع + الميكروفون
            override fun onPermissionRequest(request: PermissionRequest) {
                val host = request.origin?.host
                if (host != Uri.parse(Config.PANEL_URL).host || !request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) {
                    request.deny(); return
                }
                if (ContextCompat.checkSelfPermission(this@GuideActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                } else {
                    micRequest = request
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                if (Loc.allowed(this@GuideActivity)) {
                    callback.invoke(origin, true, false)
                } else {
                    geoOrigin = origin
                    geoCallback = callback
                    locPermission.launch(arrayOf(
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION
                    ))
                }
            }
        }
        val panelHost = Uri.parse(Config.PANEL_URL).host

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                val scheme = url.scheme ?: ""
                // اللوحة نفسها تُفتح هنا، وكل شيء آخر (اتصال، واتساب، خرائط) يُفتح في تطبيقه
                if ((scheme == "https" || scheme == "http") && url.host == panelHost) return false
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, url))
                } catch (e: Exception) {
                }
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                val html = "<html dir='rtl'><body style='font-family:sans-serif;text-align:center;padding:60px 20px;background:#F4F1EA'>" +
                    "<h2>⚠️ لا يوجد اتصال بالإنترنت</h2><p>تأكد من الإنترنت ثم أعد المحاولة.</p>" +
                    "<p><a href='" + Config.PANEL_URL + "' style='display:inline-block;background:#0F5C4D;color:#fff;" +
                    "padding:14px 28px;border-radius:12px;text-decoration:none;font-size:18px'>إعادة المحاولة</a></p></body></html>"
                view.loadDataWithBaseURL(Config.PANEL_URL, html, "text/html", "utf-8", null)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else confirmExit()
            }
        })

        if (savedInstanceState == null) web.loadUrl(Config.PANEL_URL) else web.restoreState(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        GuideAlarm.stop(this)          // المرافق حلّ اللوحة: الرنّة توقف، واللوحة توريه النجدة
        GuideAlarm.register(this)
        Updater.check(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        alarmFlags(intent)
    }

    /** جاي من إنذار النجدة: الشاشة تشعل وتبان فوق القفل. */
    private fun alarmFlags(i: Intent?) {
        if (i?.getBooleanExtra("alarm", false) != true) return
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("وضع المرافق")
            .setItems(arrayOf("إغلاق التطبيق", "الخروج من وضع المرافق (الرجوع لشاشة المعتمر)", "إلغاء")) { _, which ->
                when (which) {
                    0 -> finish()
                    1 -> {
                        GuideAlarm.setToken(this, "")
                        Store.setGuideMode(this, false)
                        startActivity(Intent(this, JoinActivity::class.java))
                        finish()
                    }
                }
            }
            .show()
    }
}
