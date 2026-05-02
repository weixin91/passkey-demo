# Android Credential Provider Demo

A demonstration Android application implementing a **Credential Provider** using the [Android Credential Manager](https://developer.android.com/identity/sign-in/credential-provider) API (Android 14+, API 34). Supports both **password credentials** and **FIDO2/WebAuthn passkeys** with full browser compatibility (tested on webauthn.io).

## Features

- **Password Management**: Create, store, and retrieve username/password pairs
- **Passkey (WebAuthn) Support**: Full FIDO2 registration and authentication flow
  - EC P-256 key pair generation in Android Keystore
  - Biometric authentication for passkey creation and usage
  - Proper WebAuthn attestation/assertion response generation
  - COSE_Key and DER-encoded SPKI public key formatting
  - CBOR-encoded attestationObject with "none" attestation
- **Credential Provider Locking**: Vault lock/unlock via biometric challenge
- **Settings Integration**: Linked from system "Passwords, passkeys & autofill" settings

## Architecture

| Component | Description |
|-----------|-------------|
| `MyCredentialProviderService` | Extends `CredentialProviderService`. Handles system queries for credential creation and retrieval. |
| `CreateCredentialActivity` | User-facing flow for creating passwords and passkeys. |
| `GetCredentialActivity` | User-facing flow for retrieving and authenticating with stored credentials. |
| `UnlockActivity` | Biometric prompt to unlock the provider vault. |
| `CredentialsRepo` | In-memory credential store. Passwords are encrypted with AES-256-GCM via Android Keystore. |
| `SettingsActivity` | Provider settings accessible from system settings. |

### Two-Phase Flow

1. **Begin/Query Phase**: System binds to `MyCredentialProviderService` which returns `PendingIntent`s wrapped in credential entries for the system picker.
2. **Selection Phase**: User selects an entry, the `PendingIntent` launches the corresponding Activity, which performs the operation and returns the result.

## Requirements

- **minSdk**: 34 (Android 14 / Upside Down Cake)
- **compileSdk**: 35
- **Gradle**: 8.9+
- **Device/Emulator**: Android 14+ with biometric or PIN/pattern/password enrolled

## Dependencies

```kotlin
implementation("androidx.credentials:credentials:1.6.0")
implementation("androidx.biometric:biometric:1.1.0")
```

## Setup

1. Open in Android Studio
2. Sync Gradle
3. Build and deploy to Android 14+ device/emulator
4. Enable the provider at **Settings > Passwords & Accounts > Passwords, passkeys & autofill**

## Testing

### With a Browser (Passkeys)

1. Open Edge/Chrome on the device
2. Navigate to [webauthn.io](https://webauthn.io)
3. Enter a username and click **Register** — select this provider from the credential picker
4. Authenticate with biometric/PIN to create the passkey
5. Click **Sign In** — select the passkey and authenticate again

### With a Client App (Passwords)

Use any app that calls `CredentialManager.getCredential()` with `GetPasswordOption`. This provider will appear in the picker if matching credentials exist.

## Security Notes

### Current State

- **Password Encryption**: Passwords are encrypted in memory with AES-256-GCM using a key stored in Android Keystore.
- **Passkey Private Keys**: Stored in Android Keystore with EC P-256. `setUserAuthenticationRequired(false)` is used for demo simplicity — production apps should bind keys to biometric auth.
- **In-Memory Storage**: All credentials are lost when the app process is killed. Production apps must use encrypted persistent storage.
- **No Cloud Sync**: Credentials are local only.

### Production Checklist

- [ ] Replace in-memory storage with encrypted persistent storage (e.g., encrypted Room database)
- [ ] Bind Keystore keys to biometric authentication (`setUserAuthenticationRequired(true)`)
- [ ] Validate Digital Asset Links for native app callers
- [ ] Implement secure cloud backup and sync
- [ ] Add comprehensive error handling
- [ ] Add user-facing credential management UI (view, edit, delete individual entries)

## References

- [Integrate Credential Manager with your credential provider solution](https://developer.android.com/identity/sign-in/credential-provider)
- [CredentialProviderService](https://developer.android.com/reference/androidx/credentials/provider/CredentialProviderService)
- [webauthn.io](https://webauthn.io) — for passkey testing

## License

Educational/demo purposes only.
