package com.example.credentialprovider

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import android.util.Log
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePasswordCredentialRequest
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.CredentialEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.PasswordCredentialEntry
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry

class MyCredentialProviderService : CredentialProviderService() {

    companion object {
        private const val TAG = "CredentialProvider"
        private const val PACKAGE_NAME = "com.example.credentialprovider"
        private const val CREATE_PASSKEY_INTENT = "$PACKAGE_NAME.CREATE_PASSKEY"
        private const val CREATE_PASSWORD_INTENT = "$PACKAGE_NAME.CREATE_PASSWORD"
        private const val GET_PASSKEY_INTENT_ACTION = "$PACKAGE_NAME.GET_PASSKEY"
        private const val GET_PASSWORD_INTENT_ACTION = "$PACKAGE_NAME.GET_PASSWORD"
        private const val UNLOCK_INTENT = "$PACKAGE_NAME.UNLOCK"
    }

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>
    ) {
        Log.d(TAG, "onBeginCreateCredentialRequest type=${request::class.java.simpleName}")
        val response = processCreateCredentialRequest(request)
        if (response != null) {
            Log.d(TAG, "CreateCredentialResponse entries=${response.createEntries.size}")
            callback.onResult(response)
        } else {
            Log.e(TAG, "processCreateCredentialRequest returned null")
            callback.onError(CreateCredentialUnknownException())
        }
    }

    private fun processCreateCredentialRequest(
        request: BeginCreateCredentialRequest
    ): BeginCreateCredentialResponse? {
        return when (request) {
            is BeginCreatePublicKeyCredentialRequest -> handleCreatePasskeyQuery(request)
            is BeginCreatePasswordCredentialRequest -> handleCreatePasswordQuery(request)
            else -> null
        }
    }

    private fun handleCreatePasskeyQuery(
        request: BeginCreatePublicKeyCredentialRequest
    ): BeginCreateCredentialResponse {
        Log.d(TAG, "handleCreatePasskeyQuery candidateQueryData=${request.candidateQueryData}")
        val createEntries = mutableListOf(
            androidx.credentials.provider.CreateEntry(
                "Personal",
                createPendingIntent(CREATE_PASSKEY_INTENT, "personal")
            ),
            androidx.credentials.provider.CreateEntry(
                "Work",
                createPendingIntent(CREATE_PASSKEY_INTENT, "work")
            )
        )
        Log.d(TAG, "handleCreatePasskeyQuery returning ${createEntries.size} entries")
        return BeginCreateCredentialResponse(createEntries)
    }

    private fun handleCreatePasswordQuery(
        request: BeginCreatePasswordCredentialRequest
    ): BeginCreateCredentialResponse {
        val createEntries = mutableListOf(
            androidx.credentials.provider.CreateEntry(
                "Personal",
                createPendingIntent(CREATE_PASSWORD_INTENT, "personal")
            ),
            androidx.credentials.provider.CreateEntry(
                "Work",
                createPendingIntent(CREATE_PASSWORD_INTENT, "work")
            )
        )
        return BeginCreateCredentialResponse(createEntries)
    }

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>
    ) {
        Log.d(TAG, "onBeginGetCredentialRequest caller=${request.callingAppInfo?.packageName} options=${request.beginGetCredentialOptions.size}")
        if (CredentialsRepo.isLocked) {
            callback.onResult(
                BeginGetCredentialResponse(
                    authenticationActions = mutableListOf(
                        AuthenticationAction(
                            "Authenticate to continue",
                            createUnlockPendingIntent()
                        )
                    )
                )
            )
            return
        }
        try {
            val response = processGetCredentialRequest(request)
            callback.onResult(response)
        } catch (e: GetCredentialException) {
            callback.onError(GetCredentialUnknownException())
        }
    }

    private fun processGetCredentialRequest(
        request: BeginGetCredentialRequest
    ): BeginGetCredentialResponse {
        val callingPackageInfo = request.callingAppInfo
        val callingPackageName = callingPackageInfo?.packageName.orEmpty()
        Log.d(TAG, "processGetCredentialRequest caller=$callingPackageName options=${request.beginGetCredentialOptions.size}")
        val credentialEntries = mutableListOf<CredentialEntry>()

        for (option in request.beginGetCredentialOptions) {
            when (option) {
                is BeginGetPasswordOption -> {
                    credentialEntries.addAll(populatePasswordData(callingPackageName, option))
                }
                is BeginGetPublicKeyCredentialOption -> {
                    credentialEntries.addAll(populatePasskeyData(callingPackageInfo, option))
                }
                else -> {
                    Log.i(TAG, "Request not supported: ${option::class.java.simpleName}")
                }
            }
        }
        Log.d(TAG, "processGetCredentialRequest returning ${credentialEntries.size} entries")
        return BeginGetCredentialResponse(credentialEntries)
    }

    private fun populatePasswordData(
        callingPackage: String,
        option: BeginGetPasswordOption
    ): List<CredentialEntry> {
        val entries = mutableListOf<CredentialEntry>()
        val passwords = CredentialsRepo.getPasswords(callingPackage)
        Log.d(TAG, "populatePasswordData package=$callingPackage passwords=${passwords.size}")
        for (password in passwords) {
            entries.add(
                PasswordCredentialEntry(
                    context = applicationContext,
                    username = password.username,
                    pendingIntent = createGetPendingIntent(GET_PASSWORD_INTENT_ACTION, password.username),
                    beginGetPasswordOption = option,
                    displayName = password.username
                )
            )
        }
        return entries
    }

    private fun populatePasskeyData(
        callingAppInfo: CallingAppInfo?,
        option: BeginGetPublicKeyCredentialOption
    ): List<CredentialEntry> {
        val entries = mutableListOf<CredentialEntry>()
        val packageName = callingAppInfo?.packageName.orEmpty()
        val passkeys = CredentialsRepo.getPasskeys(packageName)
        Log.d(TAG, "populatePasskeyData package=$packageName passkeys=${passkeys.size}")
        for (passkey in passkeys) {
            val data = android.os.Bundle()
            data.putString("credId", passkey.credentialId)
            entries.add(
                PublicKeyCredentialEntry(
                    context = applicationContext,
                    username = passkey.username,
                    pendingIntent = createGetPendingIntent(GET_PASSKEY_INTENT_ACTION, data),
                    beginGetPublicKeyCredentialOption = option,
                    displayName = passkey.displayName
                )
            )
        }
        return entries
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, androidx.credentials.exceptions.ClearCredentialException>
    ) {
        Log.d(TAG, "onClearCredentialStateRequest")
        // Nothing sticky to clear in this demo
        callback.onResult(null)
    }

    private fun createPendingIntent(action: String, accountId: String): PendingIntent {
        val intent = Intent(applicationContext, CreateCredentialActivity::class.java)
        intent.action = action
        intent.putExtra(CredentialsRepo.EXTRA_KEY_ACCOUNT_ID, accountId)
        return PendingIntent.getActivity(
            applicationContext,
            accountId.hashCode(),
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createGetPendingIntent(action: String, username: String): PendingIntent {
        val intent = Intent(applicationContext, GetCredentialActivity::class.java)
        intent.action = action
        intent.putExtra("username", username)
        return PendingIntent.getActivity(
            applicationContext,
            username.hashCode(),
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createGetPendingIntent(action: String, extras: Bundle): PendingIntent {
        val intent = Intent(applicationContext, GetCredentialActivity::class.java)
        intent.action = action
        intent.putExtra(CredentialsRepo.EXTRA_CREDENTIAL_DATA, extras)
        return PendingIntent.getActivity(
            applicationContext,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createUnlockPendingIntent(): PendingIntent {
        val intent = Intent(applicationContext, UnlockActivity::class.java)
        intent.action = UNLOCK_INTENT
        return PendingIntent.getActivity(
            applicationContext,
            9999,
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
