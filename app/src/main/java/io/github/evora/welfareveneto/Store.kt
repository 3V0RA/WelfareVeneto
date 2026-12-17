package io.github.evora.welfareveneto

import android.content.Context
import android.content.SharedPreferences

/** Piccolo archivio locale (resta sul telefono). */
object Store {
    private fun p(c: Context): SharedPreferences =
        c.getSharedPreferences("wv", Context.MODE_PRIVATE)

    fun disclaimerAccepted(c: Context) = p(c).getBoolean("disclaimer", false)
    fun setDisclaimerAccepted(c: Context) = p(c).edit().putBoolean("disclaimer", true).apply()

    fun userAgent(c: Context): String? = p(c).getString("ua", null)
    fun setUserAgent(c: Context, ua: String) = p(c).edit().putString("ua", ua).apply()

    fun lastAttempt(c: Context) = p(c).getLong("last_attempt", 0L)
    fun setLastAttempt(c: Context, t: Long) = p(c).edit().putLong("last_attempt", t).apply()

    fun sessionNotified(c: Context) = p(c).getBoolean("session_notified", false)
    fun setSessionNotified(c: Context, v: Boolean) = p(c).edit().putBoolean("session_notified", v).apply()

    fun hasSnapshot(c: Context) = p(c).contains("summary_json")

    fun saveSummary(c: Context, s: Api.Summary) = p(c).edit()
        .putString("summary_json", s.raw)
        .putLong("summary_at", s.fetchedAt)
        .commit()

    fun loadSummary(c: Context): Api.Summary? {
        val raw = p(c).getString("summary_json", null) ?: return null
        return try {
            Api.parse(raw, p(c).getLong("summary_at", 0L))
        } catch (e: Exception) {
            null
        }
    }

    /** Cancella saldo e stato salvati (resta solo l'accettazione dell'avviso iniziale). */
    fun clearUserData(c: Context) {
        val keep = setOf("disclaimer", "ua")
        val e = p(c).edit()
        p(c).all.keys.filter { it !in keep }.forEach { e.remove(it) }
        e.commit()
    }

    fun expiryNotified(c: Context, id: String, expires: String, days: Int) =
        p(c).getBoolean("exp:$id:$expires:$days", false)

    fun markExpiryNotified(c: Context, id: String, expires: String, days: Int) =
        p(c).edit().putBoolean("exp:$id:$expires:$days", true).apply()
}
