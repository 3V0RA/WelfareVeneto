package io.github.evora.welfareveneto

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.util.concurrent.Executors

/** Schermata nativa con saldo, speso e scadenze di ogni credito welfare. */
class BalanceActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private val exec = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_balance)
        Ui.edgeToEdge(this, findViewById(R.id.root))

        content = findViewById(R.id.content)
        status = findViewById(R.id.status)

        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_refresh).setOnClickListener { refresh() }
        findViewById<View>(R.id.btn_site).setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            finish()
        }

        findViewById<View>(R.id.btn_logout).setOnClickListener { confirmLogout() }

        Store.loadSummary(this)?.let { render(it) } ?: renderEmpty()
        refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        exec.shutdown()
    }

    private fun refresh() {
        status.text = "Aggiornamento…"
        val cookie = Api.cookies()
        exec.execute {
            val result = runCatching {
                val s = Api.fetchBalances(this, cookie)
                Checker.process(applicationContext, s)
                s
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { s ->
                    Store.setSessionNotified(this, false)
                    render(s)
                    BalanceWidget.updateAll(this)
                    status.text = "Aggiornato ${Format.time(s.fetchedAt)}"
                }.onFailure { e ->
                    status.text = if (e is Api.AuthException)
                        "Accesso necessario: tocca «Apri il sito» ed entra con le tue credenziali."
                    else
                        "Impossibile aggiornare. Controlla la connessione."
                }
            }
        }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("Uscire dall'account?")
            .setMessage("Chiude la sessione nell'app e cancella saldo e dati salvati sul telefono. Per rientrare servirà di nuovo login e OTP.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Esci") { _, _ -> logout() }
            .show()
    }

    private fun logout() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cm.flush()
            WebStorage.getInstance().deleteAllData()
            Store.clearUserData(this)
            Catalog.clear(this)
            getSystemService(NotificationManager::class.java).cancelAll()
            BalanceWidget.updateAll(this)
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_LOGGED_OUT, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
            finish()
        }
    }

    private fun renderEmpty() {
        content.removeAllViews()
        content.addView(text("Nessun dato ancora.", 16f, R.color.text))
        content.addView(
            text("Accedi al portale dall'app: il saldo comparirà qui in automatico.", 14f, R.color.muted).also {
                it.setPadding(0, dp(6), 0, 0)
            }
        )
    }

    private fun render(s: Api.Summary) {
        content.removeAllViews()

        // Riepilogo totale
        val total = card(R.drawable.card_primary)
        total.addView(text("Disponibile in totale", 14f, null, 0xCCFFFFFF.toInt()))
        total.addView(text(Format.money(s.totalAvailable), 34f, null, 0xFFFFFFFF.toInt(), bold = true))
        if (s.totalMax > 0) {
            total.addView(
                text("su ${Format.money(s.totalMax)} assegnati", 14f, null, 0xE6FFFFFF.toInt())
            )
        }
        content.addView(total)

        if (s.balances.isEmpty()) {
            content.addView(text("Nessun credito attivo.", 15f, R.color.muted).also { it.setPadding(0, dp(16), 0, 0) })
            return
        }

        val sorted = s.balances.sortedWith(
            compareBy<Api.Balance> { it.expired || it.disabled }
                .thenBy { Format.parse(it.expiresAt)?.time ?: Long.MAX_VALUE }
        )
        for (b in sorted) content.addView(balanceCard(b))
    }

    private fun balanceCard(b: Api.Balance): View {
        val c = card(R.drawable.card)
        c.addView(text(b.label, 16f, R.color.text, bold = true))
        c.addView(
            text(Format.money(b.available), 26f, R.color.primary, bold = true).also { it.setPadding(0, dp(4), 0, 0) }
        )

        if (b.max > 0) {
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progress = ((b.spent / b.max).coerceIn(0.0, 1.0) * 1000).toInt()
                progressTintList = getColorStateList(R.color.primary)
            }
            c.addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10)).apply {
                topMargin = dp(8)
            })
            c.addView(text("Speso ${Format.money(b.spent)} di ${Format.money(b.max)}", 13f, R.color.muted))
        }

        val days = Format.daysUntil(b.expiresAt)
        val expText = when {
            b.expired || (days != null && days < 0) -> "Scaduto il ${Format.date(b.expiresAt)}"
            days != null -> "Scade il ${Format.date(b.expiresAt)} (${Format.inDays(days)})"
            else -> null
        }
        if (expText != null) {
            val color = when {
                b.expired || (days != null && days < 0) -> R.color.danger
                days != null && days <= 30 && b.available > 0.009 -> R.color.warn
                else -> R.color.muted
            }
            c.addView(text(expText, 14f, color, bold = color != R.color.muted).also { it.setPadding(0, dp(8), 0, 0) })
        }
        if (b.refilledAt != null) {
            c.addView(text("Ultima ricarica: ${Format.date(b.refilledAt)}", 13f, R.color.muted))
        }
        if (b.blocked || b.disabled) {
            c.addView(text("Credito bloccato o non attivo", 13f, R.color.danger))
        }
        return c
    }

    private fun card(bg: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(bg)
        setPadding(dp(16), dp(14), dp(16), dp(16))
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun text(
        s: String, sizeSp: Float, colorRes: Int?, colorInt: Int? = null, bold: Boolean = false
    ): TextView = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(colorInt ?: getColor(colorRes ?: R.color.text))
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
