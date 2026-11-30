package tn.ennour.maan

object Config {
    // =================================================================
    //  رابط الـ API على موقعك: غيّره إذا رفعت الملفات في مجلد آخر.
    //  يجب أن يبدأ بـ https وينتهي بـ api/index.php
    // =================================================================
    const val API_URL = "https://ennourhna.com/maan/api/index.php"

    // رابط لوحة المرافق (يُستخرج من رابط الـ API)
    val PANEL_URL: String get() = API_URL.removeSuffix("api/index.php")

    const val NORMAL_INTERVAL_MS = 3 * 60 * 1000L   // تحديث الموقع كل 3 دقائق
    const val SOS_INTERVAL_MS = 15 * 1000L          // كل 15 ثانية أثناء الاستغاثة
    // التحديث من داخل التطبيق: آخر نسخة منشورة على GitHub
    const val UPDATE_URL = "https://github.com/zied80x-crypto/maan/releases/latest/download/version.json"
    const val APK_URL = "https://github.com/zied80x-crypto/maan/releases/latest/download/maan.apk"
    const val WALK_INTERVAL_MS = 30 * 1000L         // «المشي مع المجموعة»: الموقع كل 30 ثانية
    const val HELPER_POLL_MS = 30 * 1000L           // مساعد المرافق: يفحص نداءات النجدة كل 30 ثانية
}
