# Encrypted Room with SQLCipher in Kotlin Multiplatform

A small Kotlin Multiplatform library that runs **Jetpack Room on SQLCipher** instead of plain SQLite, on both Android and iOS, with two native consumer apps: an Android application built with Jetpack Compose and an iOS application built with SwiftUI. The database key is derived from a passphrase and bound to the device through the **Android Keystore** and the **iOS Keychain**.

The focus is on the integration decisions: connecting Room to SQLCipher through the `androidx.sqlite` driver interface, writing a small SQLCipher driver for Kotlin/Native, failing closed if the build ever links plain SQLite, deriving a device-bound key, telling a wrong passphrase apart from every other failure, a lockout that doesn't trust the wall clock, keeping secrets out of immutable strings, and shipping the library to each app as a prebuilt artifact.

Kotlin Multiplatform shares the data layer and security logic. The UI is intentionally native on each platform. This demonstrates consuming the same library from both Kotlin and Swift; it does not require a shared Compose Multiplatform UI.

The domain is a deliberately simple pet log (name, age, color, species, and a note), so the encryption and key management stay easy to follow.

The samples demonstrate:

- **Create a vault** protected by a passphrase of at least eight characters.
- **Add, edit, and delete pets** in a Room database whose every page is encrypted by SQLCipher.
- **Lock and unlock**, with the database key removed from memory on lock, and an unlock that is still running cancelled if the app goes to the background.
- **Wrong-passphrase handling** with a persistent, escalating lockout measured on the monotonic clock.
- **Automatic locking** when the app goes to the background, plus screenshot and app-switcher protection.
- **Erase** when the passphrase is forgotten. There is no recovery path, by design.

The project keeps the security code visible. It uses each platform's own cryptography (javax.crypto and CommonCrypto), Zetetic's official SQLCipher builds, and a small amount of glue, without a dependency injection framework or third-party crypto library.

See [the tutorial draft](article_draft.md) for the reasoning behind these choices.

---

## Running the project

Clone or download the repository. The commands below assume a shell opened at the repository root unless another directory is specified.

### Requirements

- **Android Studio with the Android SDK**, plus an Android emulator or device running **API 28 or newer**. The build compiles against SDK 37.1; Android Studio's SDK Manager can install it. Make the SDK location available through Android Studio, `ANDROID_HOME`, or ignored `local.properties` files in the `kmm_room_sqlcipher_library` and `android_consumer` folders.
- **Java 21 for Gradle.** The checked-in Gradle daemon criteria select Java 21, and Gradle can provision it automatically. Both Gradle projects include the wrapper, so no separate Gradle installation is needed.
- **For iOS: an Apple Silicon Mac with Xcode** (Swift 6) and an iOS 17 or newer simulator. The library builds `iosArm64` and `iosSimulatorArm64`; Intel simulator builds are not configured. `unzip` must be on `PATH` (it is on macOS by default).
- **An internet connection for the initial setup.** Gradle downloads its dependencies, the first iOS build downloads the official `SQLCipher.xcframework` from GitHub, and Xcode resolves the `SQLCipher.swift` Swift package.

The Android parts build on macOS, Linux, or Windows. Everything iOS-related, including the iOS library tests and `publishConsumerArtifacts`, needs the Mac.

Check the tools before starting:

```bash
java -version            # any JDK that can launch Gradle; Gradle provisions Java 21 itself
adb devices              # lists the running emulator or connected device
xcodebuild -version      # iOS only
```

### 1. Run the library tests

```bash
cd kmm_room_sqlcipher_library
./gradlew :petlog:testAndroidHostTest          # 42 unit tests on the JVM
./gradlew :petlog:iosSimulatorArm64Test         # 76 tests on the iOS simulator, real SQLCipher
./gradlew :petlog:connectedAndroidDeviceTest    # 77 tests on an emulator/device, real SQLCipher + Keystore
cd ..
```

| Task | What it runs | Needs |
| --- | --- | --- |
| `testAndroidHostTest` | Crypto known-answer tests (PBKDF2 vectors, RFC 4231 HMAC), UTF-8 encoding, raw-key formatting, validation, backoff, lockout timing, metadata validation, the repository's error contract, exact wrong-key detection, error mapping | Nothing beyond the JDK |
| `iosSimulatorArm64Test` | All of the above, plus the vault contract test against `SQLCipher.framework` | Mac with Xcode |
| `connectedAndroidDeviceTest` | All of the above, plus the vault contract test against SQLCipher for Android and the real Android Keystore, plus one Android-only file test | A running emulator or connected device |

The vault contract test is one abstract class in `commonTest`, run on both platforms. It covers:

- create, write, lock, reopen as a new vault object, and unlock;
- wrong passphrases and the lockout, including a changed clock and a reboot (simulated with injected clocks);
- a missing device key versus a temporary Keystore/Keychain error;
- a missing database file, unreadable metadata, and metadata in a newer format or with values out of range;
- `create()` never deleting a vault that is on disk;
- the encrypted file header and passphrase wiping;
- the repository failing with `VaultLockedException` after a lock, including an observation that is running when the lock happens;
- a lock that arrives while an unlock is still running;
- a database that Room can't open failing the unlock;
- erase, including a deletion that fails;
- Keystore/Keychain calls never running on the caller's thread;
- updating a pet that was deleted.

HTML reports are written under `kmm_room_sqlcipher_library/petlog/build/reports/`. Gradle prints the exact location when a task finishes or fails. `./gradlew check` also runs `checkSqlCipherVersions`, which fails the build if the Apple SQLCipher version in `petlog/build.gradle.kts` and `swift/PetLogKit/Package.swift` differ.

The first iOS build downloads `SQLCipher.xcframework` 4.21.0 into `petlog/build/sqlcipher/` and checks it against the same SHA-256 checksum the Swift package uses. It provides the cinterop headers and lets the test binaries link SQLCipher.

The iOS test process runs without an app bundle, where the Keychain refuses access. `IosVaultTest` then falls back to an in-memory device key and prints a line saying so. Database encryption is still exercised for real; the real Keychain is covered by a test hosted in the iOS app (step 4).

### 2. Publish the library for the apps

The apps never compile the library's sources. They import prebuilt artifacts, the way an outside consumer would, so **run this once before building either app**, and again after changing library code:

```bash
cd kmm_room_sqlcipher_library
./gradlew publishConsumerArtifacts
cd ..
```

| App | Artifact | Where it goes |
| --- | --- | --- |
| Android | `com.roywatson.kmm_room_sqlcipher:petlog:1.0.0` (AAR with Gradle module metadata and SQLCipher's R8 keep rule) | Local Maven repository, `~/.m2` |
| iOS | `PetLogKit.xcframework` (release, static), inside the `PetLogKit` Swift package | `kmm_room_sqlcipher_library/swift/PetLogKit/` (not checked in) |

`publishConsumerArtifacts` runs two tasks that also work on their own: `:petlog:publishToMavenLocal` and `:petlog:syncSwiftPackage`. On a machine without Xcode, use `./gradlew :petlog:publishToMavenLocal` to publish only the Android artifact.

### 3. Run the Android consumer

Open **`android_consumer`** in Android Studio, let Gradle sync, select the **Debug** variant, and run the `app` configuration on an emulator or device.

To build, test, and install from the command line:

```bash
cd android_consumer
./gradlew :app:testDebugUnitTest      # 5 JVM unit tests for the session-scoped ViewModels
./gradlew :app:installDebug
adb shell am start -n com.roywatson.kmm_room_sqlcipher.android/.MainActivity
cd ..
```

The app depends on the published artifact. `mavenLocal()` is restricted to the library's own group, so nothing else can be picked up from the local repository. The app reads the library's version catalog, which is only a list of versions, and both builds take the library's own version from its `petlog` entry, so they can't drift apart. If Gradle reports that `petlog:1.0.0` cannot be resolved, run step 2 first.

The unit tests check that the editor starts with a fresh form on every visit and that locking clears every ViewModel of the session. `./gradlew :app:assembleRelease` builds the R8-minified release variant (unsigned unless you add a signing config).

### 4. Run the SwiftUI consumer

```bash
open ios_consumer/iosApp.xcodeproj
```

Select the **`iosApp`** scheme and an iOS 17 or newer simulator, and run. Xcode doesn't run Gradle. The project references the local `PetLogKit` Swift package, which wraps the XCFramework and brings in `SQLCipher.swift` (4.21.0, pinned), so SQLCipher is linked automatically. If Xcode reports that `PetLogKit.xcframework` is missing, run step 2 first, then use **File > Packages > Reset Package Caches** if Xcode still shows the old state.

The app builds in Swift 6 language mode. **Product > Test** (or the command below, with any installed simulator) runs `iosAppTests` inside the app, where the real Keychain works. It creates a vault, locks it, tries a wrong and then the right passphrase from a new vault object, and erases it. If the app on that simulator already has a vault, the test is skipped and leaves it alone, so use a fresh simulator or erase the vault in the app first.

```bash
xcodebuild -project ios_consumer/iosApp.xcodeproj -scheme iosApp \
    -destination 'platform=iOS Simulator,name=iPhone 17' test
```

To run on a physical device, set `TEAM_ID` in `ios_consumer/Configuration/Config.xcconfig`. The simulator does not need it.

### 5. Exercise the flow

1. Launch the app. It asks you to **create a passphrase**. Try one shorter than eight characters to see the validation, then a valid one.
2. Add a pet, for example **Biscuit, 3, Ginger, Cat, "Loves boxes"**. Edit it, and add a second pet. Each new pet starts with an empty form.
3. Tap the **lock** icon. You return to the unlock screen.
4. Enter a **wrong** passphrase five times. The first four are refused; the fifth starts a 30-second lockout with a countdown and a note that, if you are sure of the passphrase, the file may be damaged. During a lockout even the correct passphrase is refused. Each further failure doubles the lockout, up to 15 minutes. The lockout survives restarting the app, and changing the device's date and time doesn't shorten it.
5. Enter the correct passphrase. Your pets are back.
6. Send the app to the background and return. It has locked itself. Try it while an unlock is still in progress, too: the vault stays locked.
7. Open the app switcher. Android shows a blank thumbnail (`FLAG_SECURE`); iOS shows a lock cover. Screenshots are blocked on Android.
8. On the unlock screen, use **Forgot passphrase?** to erase the vault and start again.

### 6. Check the encryption yourself

An unencrypted SQLite file begins with the 16 bytes `SQLite format 3\0`. A SQLCipher file begins with random bytes. After creating a vault and adding a pet:

**Android emulator (Debug build):**

```bash
adb exec-out run-as com.roywatson.kmm_room_sqlcipher.android \
    cat no_backup/petlog/petlog.db | head -c 16 | xxd
adb exec-out run-as com.roywatson.kmm_room_sqlcipher.android \
    cat no_backup/petlog/vault.json
```

**iOS simulator:**

```bash
DATA="$(xcrun simctl get_app_container booted com.roywatson.kmm-room-sqlcipher.ios data)"
head -c 16 "$DATA/Library/Application Support/petlog/petlog.db" | xxd
cat "$DATA/Library/Application Support/petlog/vault.json"
```

`vault.json` holds the format version, salt, iteration count, failed-attempt counter, and lockout timing. None of it is secret: the key also needs the passphrase and the device secret.

---

## Silent plaintext is the failure to watch for

**A database can work perfectly and still not be encrypted.** On iOS, androidx's `NativeSQLiteDriver` links the system `libsqlite3`, which has no encryption. `PRAGMA key` is silently ignored, every query succeeds, and the file is written in plaintext.

This project guards against that in three places:

- **The iOS driver is bound only to SQLCipher.** The library includes its own `SQLiteDriver` (`iosMain/.../data/SqlCipher*.kt`, about 300 lines) generated through cinterop from the `sqlite3.h` in the official `SQLCipher.xcframework`. The Kotlin framework is static and links nothing itself. The `PetLogKit` Swift package links `SQLCipher.framework` into the app, so every `sqlite3_*` symbol resolves to SQLCipher.
- **The library fails closed at runtime.** `FailClosedSqlCipherDriver` runs `PRAGMA cipher_version` on every new connection, on both platforms. Only SQLCipher answers it. If it returns nothing, the connection is closed and opening the vault fails with `VaultFailure.EncryptionUnavailable`, so a bad link can never write plaintext. The same wrapper turns on `PRAGMA cipher_memory_security`.
- **The tests check the file.** The vault contract test reads the first 16 bytes of the database and fails if they are the plaintext SQLite header.

If you change how the iOS app or library is linked, re-run the iOS tests and the header check above.

---

## What this demonstrates

### Room on SQLCipher through the driver interface

Room 3 talks to the database only through the `androidx.sqlite` driver interfaces (`SQLiteDriver`, `SQLiteConnection`, `SQLiteStatement`). Swapping the engine means handing Room a different driver:

```kotlin
Room.databaseBuilder<PetDatabase>(…)
    .setDriver(FailClosedSqlCipherDriver(createSqlCipherDriver(rawKeyLiteral)))
    .setQueryCoroutineContext(Dispatchers.IO)
    .build()
```

- **Android:** SQLCipher for Android ships a Room-compatible `SQLCipherDriver`. The library loads `libsqlcipher` once and passes the driver the key, which the driver keeps by reference so the vault can wipe it.
- **iOS:** Zetetic publishes no Kotlin/Native artifact, so the library includes its own driver over SQLCipher's C API. Each connection is keyed with `sqlite3_key_v2` immediately after `sqlite3_open_v2`.

### A device-bound key hierarchy

```text
passphrase ──► PBKDF2-HMAC-SHA256 (16-byte random salt, 600,000 iterations) ──► passphraseKey (32 B)
                                                                                      │
device secret ──► HMAC-SHA256(deviceSecret, "petlog/sqlcipher-key/v1" ‖ passphraseKey) ◄┘
                                     │
                                     ▼
                     databaseKey (32 B) ──► SQLCipher raw key  x'…64 hex…'
```

- **Passphrase step:** PBKDF2-HMAC-SHA256 with the OWASP-recommended 600,000 iterations makes each guess expensive. The salt and iteration count are stored in the metadata file.
- **Device step:**
  - *Android:* the device secret is an HMAC-SHA256 key generated **inside the Android Keystore**. It is non-exportable, so the HMAC is computed in secure hardware: StrongBox if the device has it, otherwise the TEE (the library falls back on any StrongBox failure). The key is created with `setUnlockedDeviceRequired(true)`.
  - *iOS:* the device secret is 32 random bytes in a Keychain item with `kSecAttrAccessibleWhenUnlockedThisDeviceOnly` and `kSecAttrSynchronizable = false`. It is readable only while the device is unlocked, never synced to iCloud, and never restored to another device. It is read only long enough to compute one HMAC, then wiped.
- **Raw key:** the result is handed to SQLCipher as a raw key, so SQLCipher does not run its own PBKDF2 a second time. SQLCipher 4 defaults are kept: AES-256 per page, HMAC-SHA512 page authentication, and a random per-database salt.

If someone copies the database file, and even the metadata, off the device, they cannot brute-force the passphrase offline, because every guess also needs the device secret.

### Telling a wrong passphrase from everything else

- **Wrong key:** SQLCipher authenticates every page, so with the wrong key the first read fails with `SQLITE_NOTADB` (26). `unlock` checks the key on a raw connection before it builds Room, so a wrong passphrase comes back as `UnlockResult.WrongPassphrase`. The result code is parsed from the message and compared exactly, so an extended code such as 266 (`SQLITE_IOERR_READ`, a disk error) never counts as a wrong passphrase.
- **Damaged file:** SQLCipher can't tell a wrong key from a damaged file. `WrongPassphrase` carries `failedAttempts`, and from the fifth failure both apps mention that the file may be damaged.
- **Room can't open the database:** with the right key, `unlock` runs one query through Room, as `create` does, so a schema Room can't open (for example after an app downgrade) fails the unlock with `Failed(StorageError)` instead of appearing later on the list screen.
- **Device key gone:** `KeyUnavailable` is returned only when the key is definitely gone (a missing alias or `KeyPermanentlyInvalidatedException` on Android, `errSecItemNotFound` on iOS). The apps then offer to erase.
- **Device key busy:** any other Keystore or Keychain error gives `Failed(DeviceKeyTemporarilyUnavailable)`, which can be retried and doesn't count as an attempt.
- **Database missing:** if the metadata exists but the database file doesn't, `unlock` fails with `DatabaseMissing` instead of creating a new, empty database under whatever passphrase was typed.

### A lockout that doesn't trust the clock

The first four failures cost nothing. The fifth locks the vault for 30 seconds, and each further failure doubles the lockout, up to 15 minutes.

- **Counted before it is tried.** Each attempt is written to the metadata file *before* the passphrase is checked and cleared only on success, so killing the app mid-attempt doesn't make a guess free. If the counter can't be written, the passphrase isn't tried. A failure for another reason, such as a disk error, puts the counter back.
- **Monotonic within a boot.** The lockout records the boot ID (`Settings.Global.BOOT_COUNT` on Android, `kern.bootsessionuuid` on iOS) and a monotonic timestamp (`SystemClock.elapsedRealtime()`, `CLOCK_MONOTONIC_RAW`). Within one boot only the monotonic clock counts, so changing the date and time has no effect.
- **Clamped after a reboot.** After a reboot the wall clock has to decide, clamped so it never exceeds the lockout's own length, and the rest is then measured on the new boot's monotonic clock.

This is defense in depth: the device-bound key and the slow derivation are the main protections.

### A vault state machine with explicit results

`PetLogVault` moves between `NoVault`, `Locked`, and `Unlocked`, and both apps drive navigation from its `state`. A `PetRepository` is only available from a successful `create` or `unlock`.

- **Results, not exceptions.** `create` and `unlock` return sealed results (`Success`, `WrongPassphrase`, `LockedOut`, `KeyUnavailable`, `Interrupted`, `Failed`). `Failed` carries a public `VaultFailure` enum, and each app maps every value to its own text, so neither key material nor (possibly obfuscated) class names reach the user. `erase` returns `EraseResult` and never throws; afterwards `state` reflects what is left on disk.
- **A two-exception repository.** Every `PetRepository` call fails with either `VaultLockedException` (the vault locked, before or during the call) or `PetStorageException` (any other database failure), never with Room's or SQLite's own types. Both are declared in `@Throws`, which matters because Kotlin/Native terminates the process if an undeclared exception reaches Swift. An observation that is running when the vault locks ends with `VaultLockedException` too. `update` returns `SaveResult.NotFound` when the pet no longer exists.
- **`lock()` wins.** Every `lock()` increments a generation counter. A `create` or `unlock` that started before the lock closes what it opened, wipes the key, and returns `Interrupted` instead of opening the vault in the background. A short blocking lock makes the check and the publish atomic; it is never held during I/O.
- **Off the main thread.** `create`, `unlock` and `erase` do all their work, including file I/O and Keystore/Keychain calls, on `Dispatchers.Default`, so apps call them from the main thread. A test checks that the key store is never called on the caller's thread.
- **Only `erase` destroys data.** The vault is `Locked` whenever its files exist, even if the metadata can't be read right now (iOS data protection) or is damaged, and `create` refuses to run over an existing vault. Metadata is written last, atomically, and validated on every read: format version, KDF, iteration range, salt, and lockout fields. Anything this version can't use gives `Failed(MetadataUnsupported)` before an attempt is counted.
- **The UI forgets on lock.** On Android the list and editor ViewModels live in a `ViewModelStore` that belongs to one unlocked session and is cleared when the vault locks; the editor gets a fresh store on every visit. On iOS `VaultModel` closes the session's list model on lock and re-reads the vault's state after every `await`. Both apps show a **Retry** screen if the first read of the list fails.

### Secrets kept out of strings

- Passphrases go into the library as `CharArray` (Kotlin) or `KotlinCharArray` (Swift), never as `String`. **The vault wipes them** before `create` or `unlock` returns, including when the call is cancelled.
- Intermediate keys are `ByteArray`s wiped in `finally` blocks. On iOS the passphrase is UTF-8 encoded into a wipeable buffer, and the raw-pointer overload of `CCKeyDerivationPBKDF` avoids a `String`.
- The key literal lives only while the vault is unlocked. `lock()` closes Room, which lets SQLCipher wipe its key schedule, and then zeroes the literal, even if closing fails.
- **Compose:** the passphrase field is an `OutlinedSecureTextField` backed by `TextFieldState`. Characters are copied straight from its buffer into a `CharArray` and the field is cleared, so the app never creates a passphrase `String`. The state is held with plain `remember`, not `rememberTextFieldState()` (which is `rememberSaveable`), so the passphrase never enters the saved instance state.
- **SwiftUI:** `SecureField` binds to a Swift `String`, which can't be wiped. The app clears the field as soon as you submit and copies the UTF-16 units into a `KotlinCharArray`, zeroing its own temporary array.

### Platform hardening in the apps

| | Android | iOS |
| --- | --- | --- |
| Files | `noBackupFilesDir/petlog/`, under file-based encryption | `Application Support/petlog/`, `NSFileProtectionComplete`, excluded from backup |
| Backups | `allowBackup="false"` + `dataExtractionRules` exclude everything | Excluded from backup; Keychain item is `ThisDeviceOnly` |
| Screenshots / app switcher | `FLAG_SECURE` | Privacy cover while the scene isn't active |
| Auto-lock | `ProcessLifecycleOwner` `ON_STOP` → `vault.lock()` | `scenePhase == .background` → `vault.lock()` |
| Logging | No secrets are logged. Release builds use R8, which strips `Log.v/d/i`. | No logging of secrets |

### Prebuilt artifacts, consumed like a third-party library

The Android app depends on a versioned Maven artifact, which carries SQLCipher's R8 keep rule as a consumer rule; the iOS app adds one local Swift package. Because SwiftPM binary targets cannot declare dependencies, the package includes an intentionally empty `PetLogKitSQLCipher` target that makes every consumer link SQLCipher alongside the static `PetLogKit` framework. The library is built in Kotlin's `explicitApi()` mode, with KDoc on its whole public surface.

---

## Incorporating this into your project

The reusable library is in `kmm_room_sqlcipher_library/petlog`. The two apps show its platform integration points.

```kotlin
// Android
val vault = PetLogVault(PlatformContext(applicationContext))
when (val result = vault.unlock(passphraseChars)) {          // passphraseChars is wiped
    is UnlockResult.Success -> result.pets.observePets().collect { pets -> … }
    is UnlockResult.WrongPassphrase -> …                     // result.failedAttempts, result.lockedOutForMillis
    is UnlockResult.Failed -> …                              // result.reason is a VaultFailure
    …
}
vault.lock()
```

```swift
// iOS
let vault = PetLogVault(context: PlatformContext())
let result = try await vault.unlock(passphrase: chars)       // KotlinCharArray, wiped
if let success = result as? UnlockResult.Success {
    let subscription = success.pets.watchPets(
        onChange: { pets in … },
        onStorageError: { … }
    )
}
```

To adapt it to your own data:

1. Replace `PetEntity`, `PetDao`, and `PetRepository` with your schema. The vault, key derivation, and drivers do not depend on the pet model.
2. Keep **one** `PetLogVault` (or your renamed equivalent) per process, and drive navigation from its `state`. Its locks and counters are per instance, so two instances over the same files could lose a failed-attempt count.
3. Pass passphrases as `CharArray`/`KotlinCharArray`, and avoid creating a `String` in your UI where the platform allows it.
4. Map every `VaultFailure` value to your own user-facing text, and treat `KeyUnavailable` as the only result that should lead to erasing.
5. Change the Keystore alias and Keychain service names so they belong to your app.
6. Keep the Apple SQLCipher version in step in `petlog/build.gradle.kts` and `swift/PetLogKit/Package.swift`; `checkSqlCipherVersions` fails the build if they differ. Bump the library's version in the `petlog` entry of `libs.versions.toml`.
7. Plan Room migrations before shipping version 2 of your schema; the exported schema is in `petlog/schemas/`.
8. Review SQLCipher's licensing and export compliance for your distribution. The Community Edition used here is BSD-licensed; an App Store build will need its encryption export-compliance answers (`ITSAppUsesNonExemptEncryption`).
9. Decide on product policy: auto-lock timing, minimum passphrase strength, whether to offer biometric unlock, and what "forgot passphrase" should mean for your users.

---

## Security scope and limitations

This is a focused example, not a certified security product.

**Threats not covered:**

- A compromised (rooted or jailbroken) device with code running inside the app while the vault is unlocked. Root can also reset the lockout counter in the metadata file.
- A weak passphrase guessed on the device despite the lockout. The minimum length is eight characters, and longer is better.
- A device without a passcode. iOS Data Protection and `WhenUnlockedThisDeviceOnly` add protection only when a passcode is set; the device-bound key and the passphrase still apply.
- A forgotten passphrase. There is no recovery by design. "Forgot passphrase?" erases the vault.

**Known limits:**

- Rebooting the device and then moving its clock forward still skips the current lockout.
- JVM and Swift runtimes may keep copies of secrets that no API can reach, including JCA's internal copy of the PBKDF2 output, `SecretKeySpec`, CoreFoundation's `CFData`, and the old buffer behind `TextFieldState.clearText()`. Wiping limits how long secrets stay in memory, but it can't guarantee they are gone.
- SwiftUI's `SecureField` holds the passphrase in a Swift `String` until the field is cleared.
- The Compose secure field still exposes its text to accessibility services. Marking it as sensitive content on Android 14 and newer is a likely fix.
- SQLCipher can't tell a wrong key from a damaged file, so a damaged database still counts as failed attempts; the apps say so after five.
- Wrong-key detection reads the SQLite result code from the exception message, because the `androidx.sqlite` exception does not expose a typed code.
- The iOS library tests cannot reach the Keychain from a bare test process and fall back to an in-memory device key. Only the test hosted in the app uses the real Keychain, and it skips when the app already has a vault.
- The Keychain item survives uninstalling the iOS app. It is useless without the deleted database, and the next `create` replaces it.

**Not in this version:** changing the passphrase, biometric unlock, schema migrations, and sync.

---

## Validation

Development verification has covered the library test suite on the JVM (42 tests), the iOS simulator (76 tests), and an Android emulator (77 tests); the Android app's unit tests (5) and the iOS app's hosted Keychain test (1); an R8 release build of the Android app; publishing both consumer artifacts; and running both apps by hand through vault creation, adding and editing pets, locking, wrong-passphrase lockout, background auto-lock, the privacy cover, and erase.

The repository does **not** currently include UI tests for the consumer apps or CI. Automated tests and manual checks on emulators and simulators do not replace a security review of a real product.

---

## Project structure

```text
kmm_room_sqlcipher/
  README.md
  article_draft.md                   # Tutorial draft
  docs/
    implementation_plan.md           # Original design plan (written before the code)
    interview_explanation.md         # Plain-language and interview-style explanation
  kmm_room_sqlcipher_library/        # Independent Gradle build
    gradle/libs.versions.toml        # Version catalog shared with android_consumer, incl. the library version
    petlog/
      consumer-rules.pro             # SQLCipher's R8 keep rule, shipped inside the AAR
      schemas/                       # Exported Room schema
      src/commonMain/.../
        data/                        # Room entity, DAO, database, fail-closed driver, wrong-key detection
        security/                    # Key derivation, device key interface, secret helpers
        vault/                       # PetLogVault, PetRepository, results, VaultFailure, lockout, metadata
        model/                       # Pet, Species, validation
      src/androidMain/.../           # SQLCipher for Android driver, Keystore key, storage, monotonic clock
      src/iosMain/.../               # SqlCipherNativeDriver, Keychain key, storage, monotonic clock, Swift bridge
      src/commonTest/.../            # Unit tests and the shared vault contract test
      src/androidDeviceTest/.../     # Runs the contract on Android with the real Keystore
      src/iosTest/.../               # Runs the contract on the iOS simulator
      src/nativeInterop/cinterop/    # sqlcipher.def
    swift/PetLogKit/                 # Swift package wrapping PetLogKit.xcframework + SQLCipher
  android_consumer/                  # Android Studio / Jetpack Compose app
    app/src/test/                    # Session-scoped ViewModel tests
  ios_consumer/                      # Xcode / SwiftUI app (Swift 6)
    iosAppTests/                     # Hosted test against the real Keychain
```

---

## Tech stack

These are the project's pinned versions, not a claim that each is the newest available release.

| Component | Configuration |
| --- | --- |
| Kotlin / KSP | 2.5.0 / 2.3.15 |
| Room (KMP) | 3.0.3 (`androidx.room3`) |
| androidx.sqlite | 2.7.1 |
| SQLCipher for Android | 4.21.0 (`net.zetetic:sqlcipher-android`) |
| SQLCipher for Apple | 4.21.0 (`SQLCipher.swift` Swift package) |
| Android Gradle Plugin | 9.3.1 |
| Gradle wrapper / daemon JVM | 9.9.3 / Java 21 |
| Android UI | Jetpack Compose, Material 3; Compose BOM 2026.12.00 |
| iOS UI | SwiftUI, Observation; Swift 6 language mode |
| Android minimum / compile / target SDK | 28 / 37.1 / 37 |
| iOS minimum / library architectures | 17.0 / `iosArm64`, `iosSimulatorArm64` |
| Coroutines / JSON serialization | 1.11.0 / 1.13.0 |
| iOS consumption | Local Swift package wrapping a static XCFramework |

---

## About

Roy Watson is a freelance software developer with decades of experience, including 17 years focused on Android and the past two years working with Kotlin Multiplatform and Compose Multiplatform.

His background includes propellant-management software for NASA's Delta launch vehicles, radiation-detection software for Los Alamos and Sandia National Laboratories, and embedded vision work for IBM's autonomous-vehicle research. His client work has included the New York Public Library, Auddia, Bechtel, and Goodyear. That experience informs the emphasis here on explicit ownership of sensitive data, platform integration, verifiable security properties, and understandable code.

This project is part of a series of public Android and multiplatform examples, including [OAuth and OpenID Connect with Kotlin Multiplatform](https://github.com/roywatson/kmm_auth), [Android BLE Tools](https://github.com/roywatson/android_ble_tools), [Compose Multiplatform Custom Theme](https://github.com/roywatson/cmp_custom_theme), and [HTTP networking with Ktor](https://github.com/roywatson/cmp_ktor).

Questions, corrections, and alternative approaches are welcome. Reach out through [roywatson.app](https://www.roywatson.app) or at rwatson@roywatson.com.

Available for contract and full-time engagements.

[roywatson.app](https://www.roywatson.app) | [LinkedIn](https://linkedin.com/in/roywatson3) | [GitHub](https://github.com/roywatson)
