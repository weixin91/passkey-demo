package com.example.credentialprovider

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.credentials.GetCredentialResponse
import androidx.credentials.PasswordCredential
import androidx.credentials.PublicKeyCredential
import androidx.credentials.GetPasswordOption
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PendingIntentHandler
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature

class GetCredentialActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "GetCredential"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val getRequest = PendingIntentHandler.retrieveProviderGetCredentialRequest(intent)
        if (getRequest == null) {
            Log.e(TAG, "No request found")
            finish()
            return
        }
        Log.d(TAG, "onCreate caller=${getRequest.callingAppInfo?.packageName} options=${getRequest.credentialOptions.size}")

        val option = getRequest.credentialOptions.firstOrNull()
        Log.d(TAG, "option type=${option?.javaClass?.simpleName}")
        when (option) {
            is GetPublicKeyCredentialOption -> {
                Log.d(TAG, "GetPublicKeyCredentialOption requestJson=${option.requestJson}")
                handlePasskeySelection(getRequest, option)
            }
            is GetPasswordOption -> {
                Log.d(TAG, "GetPasswordOption allowedUserIds=${option.allowedUserIds}")
                handlePasswordSelection(getRequest, option)
            }
            else -> {
                Log.e(TAG, "Unsupported credential option: ${option?.javaClass?.simpleName}")
                finish()
            }
        }
    }

    private fun handlePasswordSelection(
        getRequest: androidx.credentials.provider.ProviderGetCredentialRequest,
        option: GetPasswordOption
    ) {
        val username = intent.getStringExtra("username") ?: option.allowedUserIds.firstOrNull() ?: ""
        val packageName = getRequest.callingAppInfo?.packageName ?: ""
        val passwords = CredentialsRepo.getPasswords(packageName)
        val passwordEntry = passwords.find { it.username == username }

        if (passwordEntry == null) {
            Log.e(TAG, "Password not found for $username")
            finish()
            return
        }

        val result = Intent()
        val passwordCredential = PasswordCredential(passwordEntry.username, passwordEntry.password)
        PendingIntentHandler.setGetCredentialResponse(
            result,
            GetCredentialResponse(passwordCredential)
        )
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun handlePasskeySelection(
        getRequest: androidx.credentials.provider.ProviderGetCredentialRequest,
        option: GetPublicKeyCredentialOption
    ) {
        val requestInfo = intent.getBundleExtra(CredentialsRepo.EXTRA_CREDENTIAL_DATA)
        val credIdEnc = requestInfo?.getString("credId") ?: ""
        Log.d(TAG, "handlePasskeySelection credIdEnc=$credIdEnc")

        val passkey = CredentialsRepo.getPasskeyByCredId(credIdEnc)
        if (passkey == null) {
            Log.e(TAG, "Passkey not found for credId=$credIdEnc")
            finish()
            return
        }
        Log.d(TAG, "passkey found rpId=${passkey.rpId} user=${passkey.username}")

        val executor = ContextCompat.getMainExecutor(this)
        val biometricPrompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    Log.e(TAG, "Auth error: $errString")
                    finish()
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    Log.e(TAG, "Auth failed")
                    finish()
                }

                @RequiresApi(Build.VERSION_CODES.P)
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    generatePasskeyResponse(getRequest, option, passkey, credIdEnc)
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Use Passkey")
            .setSubtitle("Authenticate to sign in to ${passkey.rpId}")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG
                    or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun generatePasskeyResponse(
        getRequest: androidx.credentials.provider.ProviderGetCredentialRequest,
        option: GetPublicKeyCredentialOption,
        passkey: CredentialsRepo.PasskeyEntry,
        credIdEnc: String
    ) {
        try {
            val credId = base64Decode(credIdEnc)
            val packageName = getRequest.callingAppInfo?.packageName ?: ""

            // For browser-based WebAuthn requests, origin must be the RP's HTTPS origin
            val request = JSONObject(option.requestJson)
            val rpId = request.optString("rpId", passkey.rpId)
            val origin = "https://$rpId"
            Log.d(TAG, "generatePasskeyResponse origin=$origin packageName=$packageName rpId=$rpId")

            // Retrieve private key from Keystore
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            val privateKey = keyStore.getKey(credIdEnc, null)
                ?: throw IllegalStateException("Private key not found")
            Log.d(TAG, "privateKey retrieved alias=$credIdEnc")

            val requestJson = option.requestJson
            val clientDataJSON = buildAssertionClientDataJSON(origin, requestJson)
            Log.d(TAG, "clientDataJSON=$clientDataJSON")
            val clientDataHash = MessageDigest.getInstance("SHA-256").digest(clientDataJSON.toByteArray())
            val authenticatorData = buildAssertionAuthenticatorData(passkey.rpId)
            val dataToSign = authenticatorData + clientDataHash

            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initSign(privateKey as java.security.PrivateKey)
            signature.update(dataToSign)
            val sig = signature.sign()
            Log.d(TAG, "signature size=${sig.size}")

            val responseJson = JSONObject().apply {
                put("id", credIdEnc)
                put("rawId", credIdEnc)
                put("type", "public-key")
                put("response", JSONObject().apply {
                    put("clientDataJSON", base64Encode(clientDataJSON.toByteArray()))
                    put("authenticatorData", base64Encode(authenticatorData))
                    put("signature", base64Encode(sig))
                    put("userHandle", base64Encode(passkey.uid.toByteArray()))
                })
                put("clientExtensionResults", JSONObject())
            }.toString()
            Log.d(TAG, "responseJson=$responseJson")

            val result = Intent()
            val publicKeyCredential = PublicKeyCredential(responseJson)
            PendingIntentHandler.setGetCredentialResponse(
                result,
                GetCredentialResponse(publicKeyCredential)
            )
            setResult(Activity.RESULT_OK, result)
            Log.d(TAG, "setResult RESULT_OK")
        } catch (e: Exception) {
            Log.e(TAG, "Error generating passkey response", e)
        }
        finish()
    }

    private fun buildAssertionClientDataJSON(origin: String, requestJson: String): String {
        val request = JSONObject(requestJson)
        val challenge = request.getString("challenge")
        return """{"type":"webauthn.get","challenge":"$challenge","origin":"$origin","crossOrigin":false}"""
    }

    private fun buildAssertionAuthenticatorData(rpId: String): ByteArray {
        val rpIdHash = MessageDigest.getInstance("SHA-256").digest(rpId.toByteArray())
        val flags: Byte = 0x05 // UP + UV
        val signCount = byteArrayOf(0, 0, 0, 0)
        return rpIdHash + flags + signCount
    }

    private fun appInfoToOrigin(info: CallingAppInfo?): String {
        if (info == null) return "android:apk-key-hash:"
        val cert = info.signingInfo.apkContentsSigners[0].toByteArray()
        val md = MessageDigest.getInstance("SHA-256")
        val certHash = md.digest(cert)
        return "android:apk-key-hash:${base64Encode(certHash)}"
    }

    private fun base64Decode(str: String): ByteArray {
        return Base64.decode(str, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun base64Encode(data: ByteArray): String {
        return Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
