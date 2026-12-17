package io.github.evora.welfareveneto

import android.content.Context
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Accesso in sola lettura all'API del portale welfare.
 * Usa la sessione (cookie) del login fatto dall'utente nella WebView:
 * l'app non conosce né salva email e password.
 */
object Api {
    const val SITE = "https://sssregioneveneto.welfare.it"
    const val API = "https://api-v2.opened.welfare.it"

    class AuthException : Exception("Sessione non valida o scaduta")

    data class Balance(
        val id: String,
        val label: String,
        val type: String,
        val max: Double,
        val spent: Double,
        val available: Double,
        val startsAt: String?,
        val refilledAt: String?,
        val expiresAt: String?,
        val expired: Boolean,
        val blocked: Boolean,
        val disabled: Boolean,
    )

    data class Summary(
        val totalAvailable: Double,
        val totalMax: Double,
        val balances: List<Balance>,
        val fetchedAt: Long,
        val raw: String,
    )

    /** Va chiamata sul thread principale. */
    fun cookies(): String? = CookieManager.getInstance().getCookie(API)

    /** GET autenticato verso l'API del portale; restituisce il corpo JSON. */
    @Throws(IOException::class, AuthException::class)
    fun get(c: Context, cookie: String?, url: String): String {
        if (cookie.isNullOrBlank()) throw AuthException()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Cookie", cookie)
            // Il backend riconosce il portale dall'origine della richiesta.
            setRequestProperty("Origin", SITE)
            setRequestProperty("Referer", "$SITE/")
            Store.userAgent(c)?.let { setRequestProperty("User-Agent", it) }
        }
        try {
            val code = conn.responseCode
            if (code == 401 || code == 403) throw AuthException()
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    @Throws(IOException::class, AuthException::class)
    fun fetchBalances(c: Context, cookie: String?): Summary =
        parse(get(c, cookie, "$API/me/balances"), System.currentTimeMillis())

    fun parse(json: String, fetchedAt: Long): Summary {
        val root = JSONObject(json)
        val arr = root.optJSONArray("data") ?: JSONArray()
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Balance(
                id = o.optString("balance_id"),
                label = o.str("label")?.takeIf { it.isNotBlank() } ?: "Credito welfare",
                type = o.optString("type"),
                max = o.num("maximum_spending"),
                spent = o.num("spent"),
                available = o.num("available"),
                startsAt = o.str("starts_at"),
                refilledAt = o.str("refilled_at"),
                expiresAt = o.str("expires_at"),
                expired = o.optBoolean("expired", false),
                blocked = o.optBoolean("blocked", false),
                disabled = o.optBoolean("disabled", false),
            )
        }
        val meta = root.optJSONObject("meta")
        val total = if (meta != null && !meta.isNull("total_available")) meta.num("total_available")
        else list.filter { !it.expired && !it.disabled }.sumOf { it.available }
        val totalMax = if (meta != null && !meta.isNull("total_maximum_spending")) meta.num("total_maximum_spending")
        else list.sumOf { it.max }
        return Summary(total, totalMax, list, fetchedAt, json)
    }

    private fun JSONObject.num(key: String): Double =
        if (isNull(key)) 0.0 else optDouble(key, 0.0).let { if (it.isNaN()) 0.0 else it }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key)
}
