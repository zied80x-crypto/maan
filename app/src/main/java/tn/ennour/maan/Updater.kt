package tn.ennour.maan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * التحديث من داخل التطبيق: كل 6 سوايع يتفقّد version.json في آخر نسخة على GitHub.
 * كان فما نسخة جديدة، يسأل المستعمل، يحمّل الـAPK، ويحلّ شاشة التركيب متاع أندرويد.
 * أندرويد ما يركّبش الـAPK كان كي يكون موقّع بنفس مفتاح التطبيق: ما ينجمش حد يبدّلو بتطبيق آخر.
 */
object Updater {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private const val CHECK_EVERY = 6 * 3600 * 1000L
    private const val LAST = "upd_check"
    private const val WAIT = "upd_wait"     // "1" كي نستنّاو إذن «تركيب التطبيقات»
    @Volatile private var busy = false

    private fun installedCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    } catch (e: Exception) {
        Long.MAX_VALUE
    }

    private fun apkFile(ctx: Context): File = File(File(ctx.cacheDir, "updates").apply { mkdirs() }, "maan.apk")

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.instanceFollowRedirects = true
        c.setRequestProperty("Cache-Control", "no-cache")
        if (c.responseCode !in 200..299) throw IllegalStateException("HTTP " + c.responseCode)
        return c
    }

    /** يُنادى من onResume. يتفقّد مرة كل 6 سوايع، وما يزعجش وقت النجدة. */
    fun check(act: Activity) {
        val app = act.applicationContext
        // رجع من إعدادات «تركيب التطبيقات» بعد ما قبل الإذن: نكمّلو التركيب
        if (Store.get(app, WAIT) == "1" && canInstall(app)) {
            Store.set(app, WAIT, "")
            val f = apkFile(app)
            if (f.exists() && f.length() > 100_000) { install(act, f); return }
        }
        if (busy || Store.isSos(app) || Store.sosPending(app)) return
        val now = System.currentTimeMillis()
        val last = Store.get(app, LAST).toLongOrNull() ?: 0L
        if (now - last < CHECK_EVERY) return
        busy = true
        io.execute {
            var info: JSONObject? = null
            try {
                val c = open(Config.UPDATE_URL)
                val text = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                c.disconnect()
                info = JSONObject(text)
                Store.set(app, LAST, now.toString())
            } catch (e: Exception) {
            }
            main.post {
                busy = false
                val i = info ?: return@post
                if (i.optLong("code", 0L) > installedCode(app) && !act.isFinishing && !act.isDestroyed) ask(act, i)
            }
        }
    }

    private fun ask(act: Activity, info: JSONObject) {
        val notes = info.optString("notes", "").trim()
        AlertDialog.Builder(act)
            .setTitle("⬆️ تحديث جديد لـ«في عيني»")
            .setMessage("النسخة " + info.optString("name") + " جاهزة." +
                (if (notes.isNotEmpty()) "\n\n$notes" else "") +
                "\n\nالتحديث يأخذ دقيقة، وبياناتك لا تضيع.")
            .setPositiveButton("تحديث الآن") { _, _ -> download(act, info.optString("url", Config.APK_URL)) }
            .setNegativeButton("لاحقاً", null)
            .show()
    }

    private fun download(act: Activity, url: String) {
        val tv = TextView(act).apply { setPadding(60, 40, 60, 10); textSize = 16f; text = "جاري التحميل… 0%" }
        val dlg = AlertDialog.Builder(act).setTitle("⬇️ تحميل التحديث").setView(tv).setCancelable(false).show()
        val app = act.applicationContext
        val f = apkFile(app)
        io.execute {
            var ok = false
            try {
                val c = open(url)
                val total = c.contentLengthLong
                c.inputStream.use { input ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(32 * 1024)
                        var done = 0L
                        var shown = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) {
                                val pct = (done * 100 / total).toInt()
                                if (pct != shown) { shown = pct; main.post { tv.text = "جاري التحميل… $pct%" } }
                            }
                        }
                    }
                }
                c.disconnect()
                ok = f.length() > 100_000 && (total <= 0 || f.length() == total)
            } catch (e: Exception) {
            }
            main.post {
                try { dlg.dismiss() } catch (e: Exception) {}
                if (act.isFinishing || act.isDestroyed) return@post
                if (ok) install(act, f)
                else AlertDialog.Builder(act)
                    .setMessage("تعذّر تحميل التحديث. تأكد من الإنترنت وأعد المحاولة لاحقاً.")
                    .setPositiveButton("حسناً", null).show()
            }
        }
    }

    private fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    private fun install(act: Activity, f: File) {
        if (!canInstall(act)) {
            Store.set(act, WAIT, "1")
            AlertDialog.Builder(act)
                .setTitle("خطوة واحدة قبل التحديث")
                .setMessage("أندرويد يطلب إذناً حتى يستطيع «في عيني» تركيب التحديث.\nفي الشاشة التالية فعّل «السماح من هذا المصدر»، ثم ارجع إلى التطبيق.")
                .setPositiveButton("متابعة") { _, _ ->
                    try {
                        act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
                    } catch (e: Exception) {
                    }
                }
                .setNegativeButton("لاحقاً", null)
                .show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(act, act.packageName + ".files", f)
            act.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
        }
    }
}
