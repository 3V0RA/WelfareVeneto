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
            gravity = Gravity.CENTER
        }
        box.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_stat)
        }, LinearLayout.LayoutParams((72 * dp).toInt(), (72 * dp).toInt()))
        box.addView(TextView(this).apply {
            text = "WelfareVeneto è bloccata"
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
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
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
    }

    override fun onResume() {
        super.onResume()
        refreshLock()
    }

    private fun refreshLock() {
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
            if (!Lock.prompting && !Lock.userCancelled) authenticate()
        } else {
            overlay?.visibility = View.GONE
        }
    }

    private fun authenticate() {
        if (Lock.prompting) return
        Lock.prompting = true
        val title = "Sblocca WelfareVeneto"
        val subtitle = "Usa impronta, volto o il PIN del telefono"
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                unlocked()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                Lock.prompting = false
                Lock.userCancelled = true
            }
        }
        try {
            when {
                Build.VERSION.SDK_INT >= 30 -> BiometricPrompt.Builder(this)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
                    .authenticate(CancellationSignal(), mainExecutor, callback)

                Build.VERSION.SDK_INT == 29 -> BiometricPrompt.Builder(this)
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setDeviceCredentialAllowed(true)
                    .build()
                    .authenticate(CancellationSignal(), mainExecutor, callback)

                else -> {
                    val km = getSystemService(KeyguardManager::class.java)
                    val intent = km.createConfirmDeviceCredentialIntent(title, subtitle)
                    if (intent == null) unlocked()
                    else {
                        startActivityForResult(intent, REQ_LOCK)
                    }
                }
            }
        } catch (e: Exception) {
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
