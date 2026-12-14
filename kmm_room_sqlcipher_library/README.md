# PetLog library (Room KMP + SQLCipher)

Kotlin Multiplatform library (Android + iOS) that stores a pet log in a Room database running on
**SQLCipher** instead of plain SQLite, with keys protected by the Android Keystore / iOS Keychain.

See the [top-level README](../README.md) for the architecture and security model.

## Module

`petlog/` — package `com.roywatson.kmm_room_sqlcipher`, iOS framework `PetLogKit` (static).

| Source set | Contents |
|---|---|
| `commonMain` | Room schema/DAO, `PetLogVault`, `PetRepository`, key derivation, fail-closed driver wrapper |
| `androidMain` | SQLCipher for Android driver, Android Keystore device key, storage |
| `iosMain` | `SqlCipherNativeDriver` (cinterop to SQLCipher), Keychain device key, storage, Swift helpers |
| `commonTest` | Crypto known-answer tests, secret helpers, validation, backoff and lockout, metadata checks, wrong-key detection, failure mapping, the repository's error contract, session cleanup, and the vault contract test |
| `androidDeviceTest` / `iosTest` | Run the vault contract against real SQLCipher |

## Commands

```bash
./gradlew :petlog:testAndroidHostTest          # 42 unit tests on the JVM
./gradlew :petlog:iosSimulatorArm64Test         # 76 unit + SQLCipher integration tests on the simulator
./gradlew :petlog:connectedAndroidDeviceTest    # 77 unit + SQLCipher integration tests on a device/emulator
./gradlew publishConsumerArtifacts              # build what the consumer apps import
```

The first iOS build downloads the official `SQLCipher.xcframework` (checksum-verified) into
`petlog/build/sqlcipher/` for the cinterop headers and the test binaries.

`publishConsumerArtifacts` runs two steps that also work on their own:

- `:petlog:publishToMavenLocal` publishes `com.roywatson.kmm_room_sqlcipher:petlog` to `~/.m2`, at the `petlog` version in `gradle/libs.versions.toml` (1.0.0), which the Android app also reads.
- `:petlog:syncSwiftPackage` builds the release `PetLogKit.xcframework` and copies it into
  `swift/PetLogKit`, a Swift package that links SQLCipher alongside it.
