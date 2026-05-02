package com.example.credentialprovider

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.credentials.PasswordCredential
import androidx.credentials.CreatePasswordResponse
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.PendingIntentHandler
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class CreateCredentialActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "CreateCredential"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val request = PendingIntentHandler.retrieveProviderCreateCredentialRequest(intent)
        val accountId = intent.getStringExtra(CredentialsRepo.EXTRA_KEY_ACCOUNT_ID) ?: "personal"
        Log.d(TAG, "onCreate accountId=$accountId request=${request?.callingRequest?.javaClass?.simpleName}")

        when (val callingRequest = request?.callingRequest) {
            is CreatePublicKeyCredentialRequest -> {
                Log.d(TAG, "CreatePublicKeyCredentialRequest requestJson=${callingRequest.requestJson}")
                handleCreatePasskey(
                    callingRequest.requestJson,
                    request.callingAppInfo,
                    callingRequest.clientDataHash,
                    accountId
                )
            }
            is CreatePasswordRequest -> {
                Log.d(TAG, "CreatePasswordRequest id=${callingRequest.id}")
                handleCreatePassword(callingRequest, request.callingAppInfo?.packageName ?: "")
            }
            else -> {
                Log.e(TAG, "Unsupported request type: ${request?.callingRequest?.javaClass?.simpleName}")
                finish()
            }
        }
    }

    private fun handleCreatePassword(
        request: CreatePasswordRequest,
        packageName: String
    ) {
        CredentialsRepo.addPassword(
            CredentialsRepo.PasswordEntry(
                username = request.id,
                password = request.password,
                packageName = packageName
            )
        )
        val result = Intent()
        PendingIntentHandler.setCreateCredentialResponse(result, CreatePasswordResponse())
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    private fun handleCreatePasskey(
        requestJson: String,
        callingAppInfo: CallingAppInfo?,
        clientDataHash: ByteArray?,
        accountId: String
    ) {
        Log.d(TAG, "handleCreatePasskey accountId=$accountId caller=${callingAppInfo?.packageName} clientDataHash=${clientDataHash?.size}")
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
                    createPasskeyResponse(requestJson, callingAppInfo, clientDataHash, accountId)
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Create Passkey")
            .setSubtitle("Authenticate to save this passkey")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG
                    or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        biometricPrompt.authenticate(promptInfo)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun createPasskeyResponse(
        requestJson: String,
        callingAppInfo: CallingAppInfo?,
        clientDataHash: ByteArray?,
        accountId: String
    ) {
        Log.d(TAG, "createPasskeyResponse accountId=$accountId")
        try {
            val request = JSONObject(requestJson)
            val rp = request.getJSONObject("rp")
            val rpId = rp.optString("id", "")
            val rpName = rp.optString("name", "")
            val user = request.getJSONObject("user")
            val userId = user.getString("id")
            val userName = user.getString("name")
            val displayName = user.optString("displayName", userName)
            Log.d(TAG, "rpId=$rpId rpName=$rpName userName=$userName displayName=$displayName")

            // Generate credentialId
            val credentialId = ByteArray(32)
            SecureRandom().nextBytes(credentialId)
            val credentialIdBase64 = base64Encode(credentialId)
            Log.d(TAG, "credentialIdBase64=$credentialIdBase64")

            // Generate EC key pair using Android Keystore
            val keyPair = generateKeyPair(credentialIdBase64)
            val coseKey = encodeCoseKey(keyPair.public as java.security.interfaces.ECPublicKey)
            val publicKeyDer = keyPair.public.encoded
            Log.d(TAG, "keyPair generated alias=$credentialIdBase64 coseKeySize=${coseKey.size} publicKeyDerSize=${publicKeyDer?.size}")

            // Save passkey
            val packageName = callingAppInfo?.packageName ?: ""
            CredentialsRepo.addPasskey(
                CredentialsRepo.PasskeyEntry(
                    credentialId = credentialIdBase64,
                    username = userName,
                    displayName = displayName,
                    rpId = rpId,
                    packageName = packageName,
                    privateKey = credentialIdBase64, // reference to keystore alias
                    uid = userId
                )
            )
            Log.d(TAG, "passkey saved to repo")

            // Build WebAuthn attestation response
            val effectiveOrigin = "https://$rpId"
            Log.d(TAG, "effectiveOrigin=$effectiveOrigin")
            val clientDataJSON = buildClientDataJSON(effectiveOrigin, requestJson)
            Log.d(TAG, "clientDataJSON=$clientDataJSON")
            val computedHash = MessageDigest.getInstance("SHA-256").digest(clientDataJSON.toByteArray())
            val effectiveClientDataHash = clientDataHash ?: computedHash
            Log.d(TAG, "clientDataHash source=${if (clientDataHash != null) "provided" else "computed"} match=${clientDataHash?.contentEquals(computedHash) ?: "n/a"}")

            val responseJson = buildAttestationResponse(
                credentialId = credentialId,
                credentialPublicKey = coseKey,
                clientDataHash = effectiveClientDataHash,
                clientDataJSON = clientDataJSON,
                rpId = rpId,
                publicKeyDer = publicKeyDer
            )
            Log.d(TAG, "responseJson=$responseJson")

            val result = Intent()
            PendingIntentHandler.setCreateCredentialResponse(
                result,
                CreatePublicKeyCredentialResponse(responseJson)
            )
            setResult(Activity.RESULT_OK, result)
            Log.d(TAG, "setResult RESULT_OK")
        } catch (e: Exception) {
            Log.e(TAG, "Error creating passkey", e)
        }
        finish()
    }

    private fun generateKeyPair(alias: String): java.security.KeyPair {
        Log.d(TAG, "generateKeyPair alias=$alias")
        val keyPairGenerator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            "AndroidKeyStore"
        )
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
            .setUserAuthenticationRequired(false) // simplify for demo
            .build()
        keyPairGenerator.initialize(spec)
        val kp = keyPairGenerator.generateKeyPair()
        Log.d(TAG, "generateKeyPair done public=${kp.public.algorithm} private=${kp.private.algorithm}")
        return kp
    }

    private fun encodeCoseKey(publicKey: java.security.interfaces.ECPublicKey): ByteArray {
        val point = publicKey.w
        val xBytes = point.affineX.toByteArray()
        val yBytes = point.affineY.toByteArray()

        // Ensure exactly 32 bytes, zero-padded
        val x = ByteArray(32).apply {
            val src = if (xBytes.size > 32) xBytes.copyOfRange(xBytes.size - 32, xBytes.size) else xBytes
            System.arraycopy(src, 0, this, 32 - src.size, src.size)
        }
        val y = ByteArray(32).apply {
            val src = if (yBytes.size > 32) yBytes.copyOfRange(yBytes.size - 32, yBytes.size) else yBytes
            System.arraycopy(src, 0, this, 32 - src.size, src.size)
        }

        // COSE_Key map: {1: 2, 3: -7, -1: 1, -2: h'<x>', -3: h'<y>'}
        return byteArrayOf(
            0xA5.toByte(),  // map(5)
            0x01, 0x02,     // kty: EC2
            0x03, 0x26,     // alg: ES256 (-7)
            0x20, 0x01,     // crv: P-256
            0x21, 0x58, 0x20.toByte()  // x: bstr(32)
        ) + x + byteArrayOf(
            0x22, 0x58, 0x20.toByte()  // y: bstr(32)
        ) + y
    }

    private fun buildClientDataJSON(origin: String, requestJson: String): String {
        val request = JSONObject(requestJson)
        val challenge = request.getString("challenge")
        // Use raw string to avoid JSONObject escaping slashes as \/
        val json = """{"type":"webauthn.create","challenge":"$challenge","origin":"$origin","crossOrigin":false}"""
        Log.d(TAG, "buildClientDataJSON challenge=$challenge origin=$origin")
        return json
    }

    private fun buildAttestationResponse(
        credentialId: ByteArray,
        credentialPublicKey: ByteArray,
        clientDataHash: ByteArray,
        clientDataJSON: String,
        rpId: String,
        publicKeyDer: ByteArray?
    ): String {
        val authenticatorData = buildAuthenticatorData(credentialId, credentialPublicKey, clientDataHash, rpId)
        Log.d(TAG, "authenticatorData size=${authenticatorData.size}")
        val attestationObject = buildAttestationObject(authenticatorData)
        Log.d(TAG, "attestationObject size=${attestationObject.size}")
        return JSONObject().apply {
            put("id", base64Encode(credentialId))
            put("rawId", base64Encode(credentialId))
            put("type", "public-key")
            put("authenticatorAttachment", "platform")
            put("response", JSONObject().apply {
                put("clientDataJSON", base64Encode(clientDataJSON.toByteArray()))
                put("attestationObject", base64Encode(attestationObject))
                put("authenticatorData", base64Encode(authenticatorData))
                put("publicKeyAlgorithm", -7)
                if (publicKeyDer != null) {
                    put("publicKey", base64Encode(publicKeyDer))
                }
                put("transports", org.json.JSONArray().apply { put("internal") })
            })
            put("clientExtensionResults", JSONObject().apply {
                put("credProps", JSONObject().apply { put("rk", false) })
            })
        }.toString()
    }

    private fun buildAuthenticatorData(
        credentialId: ByteArray,
        credentialPublicKey: ByteArray,
        clientDataHash: ByteArray,
        rpId: String
    ): ByteArray {
        val rpIdHash = MessageDigest.getInstance("SHA-256").digest(rpId.toByteArray())
        val flags: Byte = 0x41 // AT + UP
        val signCount = byteArrayOf(0, 0, 0, 0)
        val aaguid = ByteArray(16)
        val credIdLen = byteArrayOf((credentialId.size shr 8).toByte(), credentialId.size.toByte())
        val authData = rpIdHash + flags + signCount + aaguid + credIdLen + credentialId + credentialPublicKey
        Log.d(TAG, "buildAuthenticatorData rpId=$rpId rpIdHash=${rpIdHash.size} flags=$flags credIdLen=${credentialId.size} publicKey=${credentialPublicKey.size} total=${authData.size}")
        return authData
    }

    private fun buildAttestationObject(authenticatorData: ByteArray): ByteArray {
        // CBOR encode: {"fmt": "none", "attStmt": {}, "authData": <bytes>}
        val fmtKey = cborTextString("fmt")
        val fmtValue = cborTextString("none")
        val attStmtKey = cborTextString("attStmt")
        val attStmtValue = byteArrayOf(0xA0.toByte()) // empty map
        val authDataKey = cborTextString("authData")
        val authDataValue = cborByteString(authenticatorData)
        val mapHeader = byteArrayOf((0xA0 or 3).toByte()) // map with 3 items
        return mapHeader + fmtKey + fmtValue + attStmtKey + attStmtValue + authDataKey + authDataValue
    }

    private fun cborTextString(s: String): ByteArray {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val header = if (bytes.size < 24) {
            byteArrayOf((0x60 or bytes.size).toByte())
        } else if (bytes.size <= 255) {
            byteArrayOf(0x78.toByte(), bytes.size.toByte())
        } else {
            byteArrayOf(0x79.toByte(), (bytes.size shr 8).toByte(), bytes.size.toByte())
        }
        return header + bytes
    }

    private fun cborByteString(data: ByteArray): ByteArray {
        val header = if (data.size < 24) {
            byteArrayOf((0x40 or data.size).toByte())
        } else if (data.size <= 255) {
            byteArrayOf(0x58.toByte(), data.size.toByte())
        } else {
            byteArrayOf(0x59.toByte(), (data.size shr 8).toByte(), data.size.toByte())
        }
        return header + data
    }

    private fun appInfoToOrigin(info: CallingAppInfo?): String {
        if (info == null) return "android:apk-key-hash:"
        val cert = info.signingInfo.apkContentsSigners[0].toByteArray()
        val md = MessageDigest.getInstance("SHA-256")
        val certHash = md.digest(cert)
        val origin = "android:apk-key-hash:${base64Encode(certHash)}"
        Log.d(TAG, "appInfoToOrigin pkg=${info.packageName} origin=$origin")
        return origin
    }

    private fun base64Encode(data: ByteArray): String {
        return Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
