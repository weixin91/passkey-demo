# Android Credential Provider Demo

This is a demonstration Android application that implements a **Credential Provider** using the [Android Credential Manager](https://developer.android.com/identity/sign-in/credential-provider) API introduced in Android 14 (API level 34). It serves as a reference implementation for developers building password manager apps or other credential provider solutions.

## Overview

Android Credential Manager allows credential providers (such as password managers) to integrate with the Android system to offer passwords and passkeys to other apps. When an app requests credentials, the system aggregates options from all installed credential providers and presents them to the user.

This demo implements a fully functional credential provider supporting both **password credentials** and **public key credentials (passkeys)**.

## Features

- **Password Credential Management**: Create, store, and retrieve username/password credentials for client apps
- **Passkey (WebAuthn) Support**: Full passkey creation and authentication flow with:
  - EC P-256 key pair generation in Android Keystore
  - Biometric authentication for passkey creation and usage
  - Self-attestation and assertion response generation
- **Biometric Security**: All sensitive operations require biometric or device credential authentication
- **Provider Locking**: Support for locking the credential vault with an authentication challenge
- **Settings Integration**: Direct link from system "Passwords, passkeys & autofill" settings to the provider's settings screen

## Architecture

### Core Components

| Component | Description |
|-----------|-------------|
| `MyCredentialProviderService` | Core service extending `CredentialProviderService`. Handles all system requests for credential creation, retrieval, and state clearing. |
| `CreateCredentialActivity` | Handles the user interaction phase for creating both passwords and passkeys after the user selects an entry from the system picker. |
| `GetCredentialActivity` | Handles the user interaction phase for retrieving and authenticating with stored credentials. |
| `UnlockActivity` | Displays a biometric prompt to unlock the credential provider when it is in a locked state. |
| `CredentialsRepo` | In-memory repository for storing credentials. **Note:** In a production app, this must be replaced with an encrypted persistent storage solution. |
| `SettingsActivity` | Provider settings screen accessible from the system settings. Allows toggling the lock state and clearing all credentials. |

### Two-Phase Interaction Flow

Credential Manager interacts with providers in two phases:

1. **Begin/Query Phase**: The system binds to `MyCredentialProviderService` and invokes methods like `onBeginGetCredentialRequest()` or `onBeginCreateCredentialRequest()`. The service returns a list of entries with `PendingIntent`s that the system displays in the credential picker.

2. **Selection Phase**: When the user selects an entry, the associated `PendingIntent` fires and launches the corresponding Activity (`CreateCredentialActivity` or `GetCredentialActivity`). The Activity handles the actual credential operation and returns the result to the requesting client app.

## Project Structure

```
app/src/main/
├── AndroidManifest.xml              # Declares the CredentialProviderService with required permission and intent filter
├── java/com/example/credentialprovider/
│   ├── MyCredentialProviderService.kt
│   ├── CreateCredentialActivity.kt
│   ├── GetCredentialActivity.kt
│   ├── UnlockActivity.kt
│   ├── CredentialsRepo.kt
│   ├── MainActivity.kt
│   └── SettingsActivity.kt
├── res/
│   ├── xml/provider.xml             # Declares supported credential types (password + passkey)
│   ├── layout/
│   │   ├── activity_main.xml
│   │   └── activity_settings.xml
│   └── values/
│       ├── strings.xml
│       └── themes.xml
└── build.gradle.kts
```

## Requirements

- **minSdk**: 34 (Android 14 / Upside Down Cake)
- **compileSdk**: 34
- **Gradle**: 8.2+
- **Device/Emulator**: Android 14+ with biometric hardware or PIN/pattern/password enrolled

## Key Dependencies

```kotlin
implementation("androidx.credentials:credentials:1.7.0-alpha01")
implementation("androidx.biometric:biometric:1.2.0-alpha06")
```

## Setup and Installation

1. Open the project in Android Studio
2. Sync Gradle files
3. Build and deploy to an Android 14+ device or emulator
4. After installation, enable the provider:
   - Navigate to **Settings > Passwords & Accounts > Passwords, passkeys & autofill**
   - Select this provider from the list and enable it

## Usage

### As a Credential Provider Developer

This project demonstrates how to:

- Declare a `CredentialProviderService` in `AndroidManifest.xml` with the `BIND_CREDENTIAL_PROVIDER_SERVICE` permission
- Configure `res/xml/provider.xml` to declare supported credential types
- Implement `onBeginCreateCredentialRequest()` to handle passkey and password creation queries
- Implement `onBeginGetCredentialRequest()` to return matching credentials from storage
- Use `PendingIntentHandler` to exchange credential data between the provider and client apps
- Construct WebAuthn-compatible attestation and assertion responses

### Testing with a Client App

To test this provider, you need a client app that uses the Credential Manager API to request credentials. When the client app calls `createCredential()` or `getCredential()`, the system will display entries from this provider in the credential picker.

## Security Notes

### Demo Limitations

This is a **demonstration project** with the following limitations that must be addressed for production use:

- **In-Memory Storage**: All credentials are stored in memory and will be lost when the app process is killed. A production provider must use encrypted persistent storage (e.g., encrypted Room database or encrypted SharedPreferences).
- **Simplified WebAuthn Responses**: The attestation object construction is simplified for demo purposes. Production passkey providers should implement full COSE key encoding and proper CBOR serialization.
- **No Cloud Sync**: Credentials are local only. A production password manager should sync credentials securely across devices.
- **No StrongBox Requirement**: Key pairs are generated in the Android Keystore but do not explicitly require StrongBox or TEE. For high-security scenarios, consider requiring `setIsStrongBoxBacked(true)`.
- **Asset Links Not Validated**: The provider does not fully validate Digital Asset Links for native app callers. Production implementations should verify the calling app's identity via `CallingAppInfo.getOrigin()`.

### Production Checklist

- [ ] Replace `CredentialsRepo` with encrypted persistent storage
- [ ] Implement secure cloud backup and sync
- [ ] Add full Digital Asset Links validation
- [ ] Use StrongBox/TEE for key generation when available
- [ ] Implement proper COSE/CBOR encoding for WebAuthn responses
- [ ] Add comprehensive error handling and logging
- [ ] Implement credential deduplication and conflict resolution
- [ ] Add user-facing credential management UI (view, edit, delete)

## Reference

This implementation is based on the official Android documentation:

- [Integrate Credential Manager with your credential provider solution](https://developer.android.com/identity/sign-in/credential-provider)
- [CredentialProviderService](https://developer.android.com/reference/androidx/credentials/provider/CredentialProviderService)
- [Sign in your user with Credential Manager](https://developer.android.com/training/sign-in/passkeys)

## License

This is a demonstration project for educational purposes.
