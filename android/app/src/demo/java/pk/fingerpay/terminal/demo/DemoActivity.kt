package pk.fingerpay.terminal.demo

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import pk.fingerpay.terminal.ui.theme.FingerPayTheme

enum class Reader { Ready, NoThumbSaved, Missing }

class DemoActivity : FragmentActivity() {
    private val vm: DemoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // the phone sits on a table while you talk
        setContent { FingerPayTheme { DemoApp(vm, ::reader, ::askForThumb, ::openThumbSettings) } }
    }

    private fun reader() = when (BiometricManager.from(this).canAuthenticate(BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> Reader.Ready
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Reader.NoThumbSaved
        else -> Reader.Missing
    }

    /** Strong biometrics only, so a PIN or a simple face unlock can't stand in for the thumb.
     *  shortcut: the match is checked on this phone only, fine for demo money; bind it to a Keystore key before real money. */
    private fun askForThumb(amount: String, shop: String) {
        var missed = false
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = vm.thumbMatched()
            override fun onAuthenticationFailed() { missed = true }
            override fun onAuthenticationError(code: Int, message: CharSequence) {
                if (code == BiometricPrompt.ERROR_LOCKOUT || code == BiometricPrompt.ERROR_LOCKOUT_PERMANENT) vm.thumbRefused("Too many tries, so the phone paused its reader. Wait 30 seconds, or unlock the phone again.")
                else if (missed) vm.thumbRefused("Only a thumb saved on this phone can pay. No money moved.")
            }
        }).authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Pay PKR $amount").setSubtitle("Place your thumb to pay $shop")
                .setNegativeButtonText("Cancel").setConfirmationRequired(false).setAllowedAuthenticators(BIOMETRIC_STRONG).build(),
        )
    }

    private fun openThumbSettings() {
        val enroll = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG)
        else @Suppress("DEPRECATION") Intent(Settings.ACTION_FINGERPRINT_ENROLL)
        runCatching { startActivity(enroll) }.onFailure { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
    }
}
