package tn.ennour.maan

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * 🎙️ الرسالة الصوتية متاع المرافق.
 * السيرفر يخلّي آخر رسالة برك. التطبيق يهبّطها، يرنّ، ويسمّعها للمعتمر.
 * كي يكمّل يسمعها لآخرها، يبعث «سمعها» للمرافق.
 */
object Voice {
    private const val READY = "voice_ready"     // آخر رسالة تهبّطت
    private const val HEARD = "voice_heard"     // آخر رسالة سمعها لآخرها
    private const val FILE = "voice_file"
    private val io = Executors.newSingleThreadExecutor()

    fun readyId(ctx: Context): Int = Store.get(ctx, READY).toIntOrNull() ?: 0
    fun heardId(ctx: Context): Int = Store.get(ctx, HEARD).toIntOrNull() ?: 0
    fun file(ctx: Context): File? = Store.get(ctx, FILE).let { if (it.isEmpty()) null else File(it).takeIf { f -> f.exists() } }
    fun pending(ctx: Context): Boolean = readyId(ctx) > heardId(ctx) && file(ctx) != null

    /** من Sync.refresh: كان فما رسالة جديدة، نهبّطوها ونرنّو. */
    fun check(app: Context, v: JSONObject?, token: String) {
        if (v == null) return
        val id = v.optInt("id", 0)
        if (id <= 0 || id <= readyId(app)) return
        val first = readyId(app) == 0 && heardId(app) == 0 && Store.get(app, "voice_init").isEmpty()
        io.execute {
            try {
                val r = Api.call("voice_get", JSONObject(), token, 45000)
                val rid = r.optInt("id", 0)
                if (rid <= readyId(app)) return@execute
                val ext = when (r.str("mime")) {
                    "audio/mp4", "audio/aac" -> "m4a"
                    "audio/ogg" -> "ogg"
                    "audio/mpeg" -> "mp3"
                    else -> "webm"
                }
                val bytes = Base64.decode(r.str("data"), Base64.DEFAULT)
                val dir = File(app.filesDir, "voice").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }   // القديمة تتمسح
                val f = File(dir, "msg_$rid.$ext")
                f.writeBytes(bytes)
                Store.set(app, FILE, f.absolutePath)
                Store.set(app, READY, rid.toString())
                Store.set(app, "voice_init", "1")
                // أوّل ما ينضمّ المعتمر: رسالة قديمة ما نرنّوش عليها (تبان في الشاشة برك)
                if (first) Store.set(app, HEARD, rid.toString()) else Notifier.voice(app)
            } catch (e: Exception) {
            }
        }
    }

    /** كمّل يسمعها لآخرها: نعلمو المرافق. */
    fun markHeard(ctx: Context) {
        val app = ctx.applicationContext
        val id = readyId(app)
        if (id <= 0) return
        Store.set(app, HEARD, id.toString())
        Notifier.cancelVoice(app)
        val token = Store.token(app) ?: return
        io.execute {
            try { Api.call("voice_heard", JSONObject().put("id", id), token) } catch (e: Exception) { }
        }
    }

    fun clear(ctx: Context) {
        File(ctx.filesDir, "voice").listFiles()?.forEach { it.delete() }
    }
}

/** شاشة الرسالة الصوتية: تتسمع وحدها، وبزر كبير «عاود اسمع». */
class VoiceActivity : Activity() {
    private var player: MediaPlayer? = null
    private lateinit var status: TextView
    private lateinit var again: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        val brand = Brand.color(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(40), dp(24), dp(40))
            setBackgroundColor(brand)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        root.addView(TextView(this).apply {
            text = "🎙️"
            textSize = 80f
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "رسالة صوتية من المرافق" + Store.get(this@VoiceActivity, Store.GUIDE_NAME).let { if (it.isEmpty()) "" else "\n$it" }
            textSize = 28f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        })
        status = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(18))
        }
        root.addView(status)
        again = bigButton("🔁  عاود اسمع", Color.WHITE, brand) { play() }
        root.addView(again)
        root.addView(bigButton("✔️  رجوع", Color.parseColor("#33FFFFFF"), Color.WHITE) { finish() })
        setContentView(root)
        play()
    }

    private fun bigButton(label: String, bg: Int, fg: Int, click: () -> Unit) = Button(this).apply {
        text = label
        textSize = 24f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(fg)
        isAllCaps = false
        background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(bg) }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(84)).apply { topMargin = dp(14) }
        setOnClickListener { click() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun play() {
        val f = Voice.file(this)
        if (f == null) { status.text = "الرسالة مازالت تتهبّط…\nعاود جرّب بعد شوية"; return }
        stop()
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(f.absolutePath)
            mp.setOnCompletionListener {
                status.text = "✅ سمعت الرسالة"
                Voice.markHeard(this)
            }
            mp.setOnErrorListener { _, _, _ -> status.text = "⚠️ ما نجمناش نشغّلو الصوت"; true }
            mp.prepare()
            mp.start()
            player = mp
            status.text = "🔊 اسمع…\n(علّي الصوت كان ما تسمعش)"
        } catch (e: Exception) {
            status.text = "⚠️ ما نجمناش نشغّلو الصوت"
        }
    }

    private fun stop() {
        try { player?.stop() } catch (e: Exception) { }
        try { player?.release() } catch (e: Exception) { }
        player = null
    }

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    companion object {
        fun open(ctx: Context) {
            ctx.startActivity(Intent(ctx, VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
