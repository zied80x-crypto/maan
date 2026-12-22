package tn.ennour.maan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** 🎨 هوية الوكالة: الاسم واللون واللوغو، يحطّهم المرافق من اللوحة. */
object Brand {
    private const val NAME = "brand_name"
    private const val COLOR = "brand_color"
    private const val LOGO_V = "brand_logo_v"
    private val io = Executors.newSingleThreadExecutor()

    fun name(ctx: Context): String = Store.get(ctx, NAME)

    fun color(ctx: Context): Int {
        val c = Store.get(ctx, COLOR)
        return try { if (c.matches(Regex("^#[0-9a-fA-F]{6}$"))) Color.parseColor(c) else ContextCompat.getColor(ctx, R.color.brand) }
        catch (e: Exception) { ContextCompat.getColor(ctx, R.color.brand) }
    }

    fun logo(ctx: Context): Bitmap? {
        val f = File(ctx.filesDir, "brand_logo")
        return if (f.exists()) try { BitmapFactory.decodeFile(f.absolutePath) } catch (e: Exception) { null } else null
    }

    /** من بيانات الرحلة (brand = {name, color, logo_v}). اللوغو يتهبّط كان تبدّل برك. */
    fun update(app: Context, b: JSONObject?, token: String?) {
        Store.set(app, NAME, b?.str("name") ?: "")
        Store.set(app, COLOR, b?.str("color") ?: "")
        val v = b?.str("logo_v") ?: ""
        if (v == Store.get(app, LOGO_V)) return
        val f = File(app.filesDir, "brand_logo")
        if (v.isEmpty()) { f.delete(); Store.set(app, LOGO_V, ""); return }
        if (token == null) return
        io.execute {
            try {
                val data = Api.call("brand_logo", JSONObject(), token).str("logo")
                val i = data.indexOf("base64,")
                if (i > 0) {
                    f.writeBytes(Base64.decode(data.substring(i + 7), Base64.DEFAULT))
                    Store.set(app, LOGO_V, v)
                }
            } catch (e: Exception) {
            }
        }
    }
}
