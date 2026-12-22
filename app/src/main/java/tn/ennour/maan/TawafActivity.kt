package tn.ennour.maan

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 🕋 عدّاد الطواف والسعي: زر كبير مع كل شوط، والتليفون يهزّ.
 * في الشوط السابع: هزّة طويلة ورنّة، ويكتب «تقبّل الله».
 * العدد يتحفظ (كان سكّر التطبيق ولا طفى الشاشة ما يضيعش).
 */
class TawafActivity : Activity() {
    private lateinit var tvKind: TextView
    private lateinit var tvCount: TextView
    private lateinit var tvHint: TextView
    private lateinit var btnTawaf: Button
    private lateinit var btnSai: Button
    private lateinit var btnPlus: Button

    private val kind get() = Store.get(this, "tawaf_kind").ifEmpty { "tawaf" }
    private val count get() = Store.get(this, "tawaf_n").toIntOrNull() ?: 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val brand = Brand.color(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
            setBackgroundColor(Color.parseColor("#F4F1EA"))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnTawaf = pill("🕋 الطواف") { setKind("tawaf") }
        btnSai = pill("⛰️ السعي") { setKind("sai") }
        tabs.addView(btnTawaf, LinearLayout.LayoutParams(0, dp(60), 1f).apply { marginEnd = dp(6) })
        tabs.addView(btnSai, LinearLayout.LayoutParams(0, dp(60), 1f).apply { marginStart = dp(6) })
        root.addView(tabs)

        tvKind = TextView(this).apply { textSize = 22f; gravity = Gravity.CENTER; setTextColor(Color.parseColor("#1D2421")); setPadding(0, dp(18), 0, 0) }
        root.addView(tvKind)
        tvCount = TextView(this).apply { textSize = 110f; gravity = Gravity.CENTER; setTypeface(typeface, Typeface.BOLD); setTextColor(brand) }
        root.addView(tvCount)
        tvHint = TextView(this).apply { textSize = 21f; gravity = Gravity.CENTER; setTextColor(Color.parseColor("#1D2421")); setPadding(0, 0, 0, dp(14)) }
        root.addView(tvHint)

        btnPlus = big("➕  كمّلت شوط", brand, Color.WHITE, 150) { plus() }
        root.addView(btnPlus)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(big("↩️ تراجع", Color.WHITE, Color.parseColor("#1D2421"), 72) { minus() }, LinearLayout.LayoutParams(0, dp(72), 1f).apply { marginEnd = dp(6); topMargin = dp(12) })
        row.addView(big("🔄 من جديد", Color.WHITE, Color.parseColor("#DC2626"), 72) { reset() }, LinearLayout.LayoutParams(0, dp(72), 1f).apply { marginStart = dp(6); topMargin = dp(12) })
        root.addView(row)
        root.addView(big("✔️ رجوع", Color.TRANSPARENT, Color.parseColor("#6B736F"), 60) { finish() })
        setContentView(root)
        render()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun big(label: String, bg: Int, fg: Int, h: Int, click: () -> Unit) = Button(this).apply {
        text = label; textSize = if (h >= 120) 30f else 20f; isAllCaps = false
        setTypeface(typeface, Typeface.BOLD); setTextColor(fg)
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(bg); if (bg == Color.WHITE) setStroke(dp(2), Color.parseColor("#E4DFD3")) }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(h)).apply { topMargin = dp(10) }
        setOnClickListener { click() }
    }

    private fun pill(label: String, click: () -> Unit) = Button(this).apply {
        text = label; textSize = 19f; isAllCaps = false; setTypeface(typeface, Typeface.BOLD)
        setOnClickListener { click() }
    }

    private fun setKind(k: String) {
        if (k == kind) return
        Store.set(this, "tawaf_kind", k); Store.set(this, "tawaf_n", "0"); render()
    }

    private fun plus() {
        val n = count
        if (n >= 7) { tvHint.text = "كمّلت 7 أشواط ✅\nاضغط «من جديد» باش تبدا مرّة أخرى"; buzz(longArrayOf(0, 80, 80, 80)); return }
        Store.set(this, "tawaf_n", (n + 1).toString())
        if (n + 1 == 7) {
            buzz(longArrayOf(0, 700, 250, 700, 250, 700))
            try { ToneGenerator(AudioManager.STREAM_MUSIC, 90).startTone(ToneGenerator.TONE_PROP_ACK, 900) } catch (e: Exception) { }
        } else buzz(longArrayOf(0, 120))
        render()
    }

    private fun minus() { if (count > 0) { Store.set(this, "tawaf_n", (count - 1).toString()); buzz(longArrayOf(0, 40)); render() } }
    private fun reset() { Store.set(this, "tawaf_n", "0"); render() }

    private fun render() {
        val brand = Brand.color(this)
        val n = count
        val sai = kind == "sai"
        fun style(b: Button, on: Boolean) {
            b.setTextColor(if (on) Color.WHITE else Color.parseColor("#1D2421"))
            b.background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(if (on) brand else Color.WHITE) }
        }
        style(btnTawaf, !sai); style(btnSai, sai)
        tvKind.text = if (sai) "أشواط السعي" else "أشواط الطواف"
        tvCount.text = "$n / 7"
        tvHint.text = when {
            n >= 7 -> "تقبّل الله ✅\nكمّلت ${if (sai) "السعي" else "الطواف"}"
            sai -> "الشوط ${n + 1}: " + if (n % 2 == 0) "من الصفا إلى المروة" else "من المروة إلى الصفا"
            n == 0 -> "ابدا من الحجر الأسود (الضوء الأخضر)"
            else -> "الشوط ${n + 1}"
        }
        btnPlus.alpha = if (n >= 7) 0.5f else 1f
    }

    private fun buzz(p: LongArray) {
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                    else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(p, -1)) else @Suppress("DEPRECATION") v.vibrate(p, -1)
        } catch (e: Exception) { }
    }
}
