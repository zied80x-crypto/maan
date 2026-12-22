package tn.ennour.maan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * 🚨 وضع «أنا مرافق»: كي معتمر يطلب النجدة، تليفون المرافق يرنّ كيف المنبّه
 * (صوت المنبّه يخدم حتى كان التليفون صامت)، حتى يضغط «تم الاستلام» ولا «تم حلّها» ولا يحلّ اللوحة.
 */
object GuideAlarm {
    const val CH = "guide_alarm"
    const val ID = 7
    private val io = Executors.newSingleThreadExecutor()

    /** اللوحة (داخل التطبيق) تعطينا توكن المرافق، ونسجّلو تليفونو باش يوصلو الإنذار. */
    fun setToken(ctx: Context, token: String) {
        val app = ctx.applicationContext
        val old = Store.get(app, "guide_token")
        Store.set(app, "guide_token", token)
        if (token.isEmpty()) {
            if (old.isNotEmpty()) io.execute { try { Api.call("guide_fcm", JSONObject().put("token", JSONObject.NULL), old) } catch (e: Exception) { } }
            stop(app)
            return
        }
        register(app)
    }

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        val token = Store.get(app, "guide_token")
        if (token.isEmpty() || !Store.guideMode(app)) return
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { fcm: String? ->
                if (fcm.isNullOrEmpty()) return@addOnSuccessListener
                if (Store.get(app, "guide_fcm_sent") == "$token|$fcm") return@addOnSuccessListener
                io.execute {
                    try {
                        Api.call("guide_fcm", JSONObject().put("token", fcm), token)
                        Store.set(app, "guide_fcm_sent", "$token|$fcm")
                    } catch (e: Exception) { }
                }
            }
        } catch (e: Exception) { }
    }

    fun ring(ctx: Context, name: String, where: String) {
        val app = ctx.applicationContext
        if (!Store.guideMode(app) || Store.get(app, "guide_token").isEmpty()) return
        val i = Intent(app, GuideAlarmService::class.java).putExtra("n", name).putExtra("w", where)
        try { ContextCompat.startForegroundService(app, i) } catch (e: Exception) {
            // ما نجمناش نشعلو الخدمة: على الأقل إشعار بصوت المنبّه
            try { (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID, notification(app, name, where).also { it.flags = it.flags or Notification.FLAG_INSISTENT }) } catch (e2: Exception) { }
        }
    }

    fun stop(ctx: Context) {
        val app = ctx.applicationContext
        try { app.stopService(Intent(app, GuideAlarmService::class.java)) } catch (e: Exception) { }
        try { (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(ID) } catch (e: Exception) { }
    }

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "إنذار النجدة (المرافق)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "معتمر طلب النجدة"
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 800, 300, 800)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
    }

    fun notification(ctx: Context, name: String, where: String): Notification {
        channel(ctx)
        val open = PendingIntent.getActivity(ctx, 21,
            Intent(ctx, GuideActivity::class.java).putExtra("alarm", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val mute = PendingIntent.getService(ctx, 22, Intent(ctx, GuideAlarmService::class.java).setAction("stop"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = (if (where.isNotEmpty()) "$where · " else "") + "افتح اللوحة"
        return NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("🚨 $name طلب النجدة")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addAction(android.R.drawable.ic_lock_silent_mode, "🔇 سكّت", mute)
            .build()
    }
}

/** خدمة الرنّة: صوت المنبّه يدور حتى يتوقف (3 دقايق على الأكثر). */
class GuideAlarmService : Service() {
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        val n = GuideAlarm.notification(this, intent?.getStringExtra("n") ?: "معتمر", intent?.getStringExtra("w") ?: "")
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(GuideAlarm.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(GuideAlarm.ID, n)
        } catch (e: Exception) {
            stopSelf(); return START_NOT_STICKY
        }
        startSound()
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, 3 * 60 * 1000L)
        return START_NOT_STICKY
    }

    private fun startSound() {
        if (player != null) return
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) < max * 0.7) am.setStreamVolume(AudioManager.STREAM_ALARM, (max * 0.85).toInt().coerceAtLeast(1), 0)
        } catch (e: Exception) { }
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@GuideAlarmService, uri)
                isLooping = true
                prepare()
                start()
            }
        } catch (e: Exception) { }
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                    else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            val p = longArrayOf(0, 900, 400)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(p, 0)) else @Suppress("DEPRECATION") v.vibrate(p, 0)
        } catch (e: Exception) { }
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        try { player?.stop() } catch (e: Exception) { }
        try { player?.release() } catch (e: Exception) { }
        player = null
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                    else @Suppress("DEPRECATION") (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
            v.cancel()
        } catch (e: Exception) { }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }
}
