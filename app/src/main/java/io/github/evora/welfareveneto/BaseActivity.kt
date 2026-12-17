package io.github.evora.welfareveneto

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Base comune: schermata protetta (niente screenshot né anteprima nelle app recenti)
 * e blocco con impronta/volto/PIN del telefono.
 */
abstract class BaseActivity : Activity() {

    private var overlay: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** Da chiamare subito dopo setContentView. */
    protected fun installLockOverlay() {
        val dp = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((32 * dp).toInt(), 0, (32 * dp).toInt(), 0)
        }
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_stat)
        }, LinearLayout.LayoutParams((72 * dp).toInt(), (72 * dp).toInt()))
        box.addView(TextView(this).apply {
            text = "WelfareVeneto è bloccata"
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            setPadding(0, (16 * dp).toInt(), 0, (24 * dp).toInt())
        })
        box.addView(Button(this).apply {
            text = "Sblocca"
            setOnClickListener {
                Lock.userCancelled = false
                authenticate()
            }
        })
        val root = FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.primary))
            isClickable = true
            isFocusable = true
            elevation = 100 * dp
            visibility = View.GONE
            addView(
                box, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
                )
            )
        }
        addContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay = root
    }

    override fun onStart() {
        super.onStart()
        Lock.onStart()
    }

    override fun onStop() {
        super.onStop()
        Lock.onStop(isChangingConfigurations)
        // App in background: chiude un'eventuale richiesta rimasta aperta
        // (non durante la schermata del PIN, che porta l'app in background da sola).
        if (!awaitingKeyguard) {
            signal?.cancel()
            signal = null
            Lock.prompting = false
        }
    }

    override fun onResume() {
        super.onResume()
        refreshLock(autoPrompt = false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // La richiesta automatica parte solo quando la schermata è davvero in primo piano:
        // aperta troppo presto, alcuni telefoni (es. Xiaomi) la chiudono senza avvisare.
        if (hasFocus) window.decorView.postDelayed({ if (!isFinishing) refreshLock(autoPrompt = true) }, 250)
    }

    private fun refreshLock(autoPrompt: Boolean) {
        if (!Lock.deviceSecure(this)) {
            overlay?.visibility = View.GONE
            if (!warnedNoScreenLock) {
                warnedNoScreenLock = true
                Toast.makeText(
                    this, "Imposta un blocco schermo sul telefono per proteggere l'app con impronta o PIN",
                    Toast.LENGTH_LONG
                ).show()
            }
            return
        }
        if (Lock.isLocked(this)) {
            overlay?.visibility = View.VISIBLE
            if (autoPrompt && !Lock.prompting && !Lock.userCancelled) authenticate()
        } else {
            overlay?.visibility = View.GONE
        }
    }

    private var signal: CancellationSignal? = null
    private var awaitingKeyguard = false

    private val title = "Sblocca WelfareVeneto"
    private val subtitle = "Usa impronta, volto o il PIN del telefono"

    private fun authenticate() {
        // Ogni richiesta riparte da zero, anche se una precedente è rimasta appesa.
        signal?.cancel()
        Lock.prompting = true
        if (Build.VERSION.SDK_INT >= 30) {
            val auth = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            val bm = getSystemService(BiometricManager::class.java)
            if (bm == null || bm.canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
                askDevicePin()
                return
            }
            try {
                val s = CancellationSignal()
                signal = s
                BiometricPrompt.Builder(this)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setAllowedAuthenticators(auth)
                    .build()
                    .authenticate(s, mainExecutor, callback)
            } catch (e: Exception) {
                askDevicePin()
            }
        } else if (Build.VERSION.SDK_INT == 29) {
            try {
                val s = CancellationSignal()
                signal = s
                BiometricPrompt.Builder(this)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setDeviceCredentialAllowed(true)
                    .build()
                    .authenticate(s, mainExecutor, callback)
            } catch (e: Exception) {
                askDevicePin()
            }
        } else {
            askDevicePin()
        }
    }

    private val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
            signal = null
            unlocked()
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
            signal = null
            Lock.prompting = false
            when (errorCode) {
                BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
                BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> Lock.userCancelled = true
                // Impronta non disponibile, bloccata o non configurata: chiede il PIN del telefono.
                else -> askDevicePin()
            }
        }
    }

    /** Schermata di sistema per PIN/sequenza/password del telefono. */
    private fun askDevicePin() {
        val km = getSystemService(KeyguardManager::class.java)
        val intent = km?.createConfirmDeviceCredentialIntent(title, subtitle)
        if (intent == null) {
            unlocked()
            return
        }
        try {
            Lock.prompting = true
            awaitingKeyguard = true
            startActivityForResult(intent, REQ_LOCK)
        } catch (e: Exception) {
            awaitingKeyguard = false
            Lock.prompting = false
            Lock.userCancelled = true
        }
    }

    private fun unlocked() {
        Lock.setUnlocked()
        overlay?.visibility = View.GONE
        onUnlocked()
    }

    protected open fun onUnlocked() {}

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_LOCK) {
            awaitingKeyguard = false
            if (resultCode == RESULT_OK) unlocked()
            else {
                Lock.prompting = false
                Lock.userCancelled = true
            }
        }
    }

    companion object {
        private const val REQ_LOCK = 777
        private var warnedNoScreenLock = false
    }
}
