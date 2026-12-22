package tn.ennour.maan

import android.content.Context

/** نداء النجدة (زر «تائه»): يتبعث في الحين بآخر موقع، ومبعد بموقع دقيق. */
object Sos {
    fun trigger(ctx: Context, done: ((Boolean) -> Unit)? = null) {
        val app = ctx.applicationContext
        Store.set(app, Store.STATUS, "sos")
        Store.setSosPending(app, true)
        Tracker.start(app)
        Loc.last(app) { quick ->
            Sync.send(app, "sos", quick) { ok, _ -> done?.invoke(ok) }
            Loc.current(app, 12000) { fresh ->
                if (fresh != null && Store.isSos(app)) Sync.send(app, "sos", fresh)
            }
        }
    }
}
