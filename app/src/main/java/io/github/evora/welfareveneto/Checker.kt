package io.github.evora.welfareveneto

import android.content.Context

/** Confronta il saldo nuovo con quello salvato e decide quali avvisi mandare. */
object Checker {
    /** Avvisi di scadenza: 30, 7 e 1 giorno prima. */
    private val THRESHOLDS = listOf(1, 7, 30)

    @Synchronized
    fun process(c: Context, s: Api.Summary) {
        val prev = Store.loadSummary(c)
        if (prev != null) {
            val prevById = prev.balances.associateBy { it.id }
            for (b in s.balances) {
                val p = prevById[b.id]
                if (p == null) {
                    if (b.available > 0.009) Notifier.refill(c, b, b.available)
                    continue
                }
                val delta = b.available - p.available
                val refilledChanged = b.refilledAt != null && b.refilledAt != p.refilledAt
                if (delta > 0.009) Notifier.refill(c, b, delta)
                else if (refilledChanged && b.available > 0.009) Notifier.refill(c, b, null)
            }
        }

        for (b in s.balances) {
            if (b.expired || b.disabled || b.available <= 0.009) continue
            val exp = b.expiresAt ?: continue
            val days = Format.daysUntil(exp) ?: continue
            if (days < 0) continue
            val t = THRESHOLDS.firstOrNull { days <= it } ?: continue
            if (!Store.expiryNotified(c, b.id, exp, t)) {
                Notifier.expiry(c, b, days)
                // Segna anche le soglie più larghe, così non arrivano avvisi doppi.
                THRESHOLDS.filter { it >= t }.forEach { Store.markExpiryNotified(c, b.id, exp, it) }
            }
        }

        Store.saveSummary(c, s)
    }
}
