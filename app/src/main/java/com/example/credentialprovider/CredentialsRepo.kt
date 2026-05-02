package com.example.credentialprovider

import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object CredentialsRepo {
    const val EXTRA_KEY_ACCOUNT_ID = "account_id"

    private val passwords = mutableMapOf<String, MutableList<PasswordEntry>>()
    private val passkeys = mutableMapOf<String, MutableList<PasskeyEntry>>()

    var isLocked = false

    data class PasswordEntry(
        val username: String,
        val password: String,
        val packageName: String
    )

    data class PasskeyEntry(
        val credentialId: String,
        val username: String,
        val displayName: String,
        val rpId: String,
        val packageName: String,
        val privateKey: String,
        val uid: String
    )

    fun addPassword(entry: PasswordEntry) {
        val encrypted = encrypt(entry.password)
        passwords.getOrPut(entry.packageName) { mutableListOf() }.add(
            entry.copy(password = encrypted)
        )
    }

    fun getPasswords(packageName: String): List<PasswordEntry> {
        return (passwords[packageName] ?: emptyList()).map {
            it.copy(password = decrypt(it.password))
        }
    }

    fun addPasskey(entry: PasskeyEntry) {
        passkeys.getOrPut(entry.packageName) { mutableListOf() }.add(entry)
    }

    fun getPasskeys(packageName: String): List<PasskeyEntry> {
        return passkeys[packageName] ?: emptyList()
    }

    fun getPasskeyByCredId(credId: String): PasskeyEntry? {
        return passkeys.values.flatten().find { it.credentialId == credId }
    }

    fun clear() {
        passwords.clear()
        passkeys.clear()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        val existing = keyStore.getEntry("credential_master_key", null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            "credential_master_key",
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return base64Encode(iv + cipherText)
    }

    private fun decrypt(encrypted: String): String {
        val bytes = base64Decode(encrypted)
        val iv = bytes.copyOfRange(0, 12)
        val cipherText = bytes.copyOfRange(12, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }

    private fun base64Encode(data: ByteArray): String {
        return Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun base64Decode(str: String): ByteArray {
        return Base64.decode(str, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}
