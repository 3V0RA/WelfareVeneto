package io.github.evora.welfareveneto

import android.app.KeyguardManager
import android.content.Context

/**
 * Stato del blocco app: si sblocca con impronta/volto/PIN del telefono
 * e si richiude dopo 5 minuti in background o al riavvio dell'app.
 */
object Lock {
    private const val TIMEOUT_MS = 5 * 60_000L

    private var unlocked = false
    private var started = 0
    private var backgroundAt = 0L

    /** Prompt di sblocco già aperto. */
    var prompting = false

    /** L'utente ha annullato: niente prompt automatico finché non tocca "Sblocca". */
    var userCancelled = false

    fun onStart() {
        if (started == 0 && backgroundAt > 0 && System.currentTimeMillis() - backgroundAt > TIMEOUT_MS) {
            unlocked = false
        }
        started++
    }

    fun onStop(changingConfig: Boolean) {
        started = (started - 1).coerceAtLeast(0)
        if (started == 0 && !changingConfig) {
            backgroundAt = System.currentTimeMillis()
            userCancelled = false
        }
    }

    /** Senza blocco schermo sul telefono non è possibile proteggere l'app. */
    fun deviceSecure(c: Context): Boolean =
        c.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    fun isLocked(c: Context): Boolean = deviceSecure(c) && !unlocked

    fun setUnlocked() {
        unlocked = true
        backgroundAt = 0L
        prompting = false
        userCancelled = false
    }

    fun lockNow() {
        unlocked = false
    }
}
