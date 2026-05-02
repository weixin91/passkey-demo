package com.example.credentialprovider

import android.os.Bundle

// In-memory storage for demo purposes
object CredentialsRepo {
    const val EXTRA_KEY_ACCOUNT_ID = "account_id"
    const val EXTRA_CREDENTIAL_DATA = "credential_data"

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
        passwords.getOrPut(entry.packageName) { mutableListOf() }.add(entry)
    }

    fun getPasswords(packageName: String): List<PasswordEntry> {
        return passwords[packageName] ?: emptyList()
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
}
