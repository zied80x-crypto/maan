package tn.ennour.maan

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * «فيق»: السيرفر يبعث إشعار صامت عبر Firebase كي المرافق يعمل حاجة في اللوحة
 * (رسالة، المشي مع المجموعة، «قاعد»، تسكير النجدة، «حدّث موقعو»).
 * ما يجي فيه حتى معلومة: كلمة وحدة برك، والتطبيق يسأل سيرفرنا على الجديد.
 * تليفون بلا Google Play: ما يوصلوش «فيق»، ويقعد يخدم كيف قبل (كل 3 دقايق).
 */
object Push {
    private const val SENT = "fcm_sent"
    private val io = Executors.newSingleThreadExecutor()

    /** ياخو رمز التليفون من Firebase ويبعثو للسيرفر كان تبدّل. */
    fun register(ctx: Context) {
        val app = ctx.applicationContext
        if (Store.token(app) == null) return
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { t: String? ->
                if (!t.isNullOrEmpty() && t != Store.get(app, SENT)) send(app, t)
            }
        } catch (e: Exception) {
        }
    }

    fun send(app: Context, fcm: String) {
        val token = Store.token(app) ?: return
        io.execute {
            try {
                Api.call("fcm_token", JSONObject().put("token", fcm), token)
                Store.set(app, SENT, fcm)
            } catch (e: Exception) {
                // سيرفر قديم ولا ما فماش إنترنت: نعاودو المرة الجاية
            }
        }
    }

    /** وصل «فيق»: sync = جيب الجديد، loc = ابعث موقعك توّا. */
    fun wake(app: Context, type: String) {
        if (Store.token(app) == null) return
        // نجيبو الجديد (المشي، «قاعد»، الرسائل، النجدة)، ومبعد الخدمة تعاود تضبط سرعة الإرسال
        Sync.refresh(app) { Tracker.start(app) }
        if (type == "loc") {
            Loc.current(app, 12000L) { l ->
                Sync.send(app, if (Store.sosPending(app)) "sos" else "update", l)
            }
        }
    }
}

class MaanPush : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        Push.send(applicationContext, token)
        Store.set(applicationContext, "guide_fcm_sent", "")
        GuideAlarm.register(applicationContext)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        when (val t = message.data["t"] ?: "sync") {
            // 🚨 وضع «أنا مرافق»: معتمر طلب النجدة ولا النداء تسكّر
            "sos" -> GuideAlarm.ring(applicationContext, message.data["n"] ?: "معتمر", message.data["w"] ?: "")
            "sosoff" -> GuideAlarm.stop(applicationContext)
            else -> Push.wake(applicationContext, t)
        }
    }
}
