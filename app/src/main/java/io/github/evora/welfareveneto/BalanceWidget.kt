package io.github.evora.welfareveneto

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class BalanceWidget : AppWidgetProvider() {

    override fun onUpdate(c: Context, mgr: AppWidgetManager, ids: IntArray) {
        val views = views(c)
        ids.forEach { mgr.updateAppWidget(it, views) }
    }

    override fun onEnabled(c: Context) {
        Sync.refreshSoon(c)
    }

    companion object {
        fun updateAll(c: Context) {
            val mgr = AppWidgetManager.getInstance(c)
            val ids = mgr.getAppWidgetIds(ComponentName(c, BalanceWidget::class.java))
            if (ids.isNotEmpty()) mgr.updateAppWidget(ids, views(c))
        }

        private fun views(c: Context): RemoteViews {
            val v = RemoteViews(c.packageName, R.layout.widget_balance)
            val s = Store.loadSummary(c)
            if (s == null) {
                v.setTextViewText(R.id.w_amount, "—")
                v.setTextViewText(R.id.w_sub, "Apri l'app e accedi")
            } else {
                v.setTextViewText(R.id.w_amount, Format.money(s.totalAvailable))
                val next = s.balances
                    .filter { !it.expired && !it.disabled && it.available > 0.009 && Format.parse(it.expiresAt) != null }
                    .minByOrNull { Format.parse(it.expiresAt)!!.time }
                v.setTextViewText(
                    R.id.w_sub,
                    if (next != null) "Scade il ${Format.date(next.expiresAt)}"
                    else "Aggiornato ${Format.time(s.fetchedAt)}"
                )
            }
            val pi = PendingIntent.getActivity(
                c, 0,
                Intent(c, BalanceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.w_root, pi)
            return v
        }
    }
}
