package io.github.evora.welfareveneto

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object Notifier {
    private const val CH_REFILL = "ricariche"
    private const val CH_EXPIRY = "scadenze"
    private const val CH_SESSION = "sessione"

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_REFILL, "Ricariche", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Quando arriva nuovo credito welfare"
                },
                NotificationChannel(CH_EXPIRY, "Scadenze", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Credito in scadenza (30, 7 e 1 giorno prima)"
                },
                NotificationChannel(CH_SESSION, "Accesso", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Quando serve accedere di nuovo al portale"
                },
            )
        )
    }

    private fun canPost(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun post(c: Context, id: Int, channel: String, title: String, text: String, target: Class<*>) {
        if (!canPost(c)) return
        createChannels(c)
        val intent = Intent(c, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            c, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(c.getColor(R.color.primary))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            // Sulla schermata di blocco non mostra importi.
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(
                Notification.Builder(c, channel)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setColor(c.getColor(R.color.primary))
                    .setContentTitle(title)
                    .setContentText("Sblocca il telefono per i dettagli")
                    .build()
            )
            .build()
        c.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    fun refill(c: Context, b: Api.Balance, delta: Double?) {
        val text = if (delta != null)
            "+${Format.money(delta)} su ${b.label}. Disponibile: ${Format.money(b.available)}"
        else
            "${b.label} è stato ricaricato. Disponibile: ${Format.money(b.available)}"
        post(c, ("refill:" + b.id).hashCode(), CH_REFILL, "Ricarica welfare", text, BalanceActivity::class.java)
    }

    fun expiry(c: Context, b: Api.Balance, days: Long) {
        val text = "${Format.money(b.available)} su ${b.label} scadono ${Format.inDays(days)} " +
            "(${Format.date(b.expiresAt)}). Usali prima che vadano persi."
        post(c, ("expiry:" + b.id).hashCode(), CH_EXPIRY, "Credito in scadenza", text, BalanceActivity::class.java)
    }

    fun sessionExpired(c: Context) {
        post(
            c, 9001, CH_SESSION, "Accesso scaduto",
            "Apri l'app e accedi di nuovo per continuare a ricevere gli avvisi su saldo e scadenze.",
            MainActivity::class.java
        )
    }
}
