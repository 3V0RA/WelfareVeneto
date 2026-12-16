package io.github.evora.welfareveneto

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.floor

object Format {
    private val rome: TimeZone = TimeZone.getTimeZone("Europe/Rome")

    fun parse(s: String?): Date? {
        if (s.isNullOrBlank()) return null
        val patterns = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd")
        for (p in patterns) {
            try {
                return SimpleDateFormat(p, Locale.US).apply { timeZone = rome }.parse(s)
            } catch (_: Exception) {
            }
        }
        return null
    }

    /** Giorni interi mancanti alla data (0 = oggi, negativo = già passata). */
    fun daysUntil(s: String?): Long? {
        val d = parse(s) ?: return null
        val ms = d.time - System.currentTimeMillis()
        return floor(ms / 86_400_000.0).toLong()
    }

    fun date(s: String?): String =
        parse(s)?.let { SimpleDateFormat("dd/MM/yyyy", Locale.ITALY).apply { timeZone = rome }.format(it) } ?: "—"

    fun time(ms: Long): String =
        SimpleDateFormat("dd/MM HH:mm", Locale.ITALY).format(Date(ms))

    fun money(v: Double): String =
        NumberFormat.getCurrencyInstance(Locale.ITALY).apply {
            currency = Currency.getInstance("EUR")
        }.format(v)

    fun inDays(days: Long): String = when {
        days < 0 -> "scaduto"
        days == 0L -> "oggi"
        days == 1L -> "domani"
        else -> "fra $days giorni"
    }
}
