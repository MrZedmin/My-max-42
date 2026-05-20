package com.max.agent.auth

import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest
import java.util.UUID

class OwnerAuth(private val context: Context) {

    enum class State { NOT_SETUP, LOCKED, UNLOCKED }

    private val prefs: SharedPreferences =
        context.getSharedPreferences("owner_auth", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        if (isSetupComplete()) State.LOCKED else State.NOT_SETUP
    )
    val state: StateFlow<State> = _state

    fun isSetupComplete(): Boolean =
        prefs.getString("passphrase_hash", null) != null

    fun ownerName(): String =
        prefs.getString("owner_name", "Owner") ?: "Owner"

    fun saveOwner(name: String, passphrase: String) {
        val salt = UUID.randomUUID().toString()
        prefs.edit()
            .putString("owner_name", name.trim().ifBlank { "Owner" })
            .putString("salt", salt)
            .putString("passphrase_hash", hash(passphrase, salt))
            .apply()
        _state.value = State.UNLOCKED
    }

    fun verifyPassphrase(passphrase: String): Boolean {
        val salt = prefs.getString("salt", null) ?: return false
        val stored = prefs.getString("passphrase_hash", null) ?: return false
        val match = stored == hash(passphrase, salt)
        if (match) _state.value = State.UNLOCKED
        return match
    }

    fun lock() { _state.value = State.LOCKED }

    fun showBiometric(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFail: (String) -> Unit
    ) {
        val manager = BiometricManager.from(context)
        val canAuth = manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            onFail("Biometric not available on this device")
            return
        }
        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt(activity, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    _state.value = State.UNLOCKED
                    onSuccess()
                }
                override fun onAuthenticationError(code: Int, msg: CharSequence) {
                    onFail(msg.toString())
                }
                override fun onAuthenticationFailed() {
                    onFail("Authentication failed")
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Verify Identity")
            .setSubtitle("Biometric required to access Max")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }

    private fun hash(passphrase: String, salt: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$passphrase$salt".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
