import java.net.URI
import java.security.MessageDigest
import javax.inject.Inject
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
    `maven-publish`
}

group = "com.roywatson.kmm_room_sqlcipher"
version = libs.versions.petlog.get() // Shared with android_consumer through the version catalog.

// ---------------------------------------------------------------------------------------------
// SQLCipher for Apple platforms
//
// Zetetic does not publish a Kotlin/Native artifact, so on iOS we bind SQLCipher's C API ourselves
// (src/nativeInterop/cinterop/sqlcipher.def). The headers and, for tests, the binary come from the
// official SQLCipher.xcframework: the exact same archive the SQLCipher.swift Swift package points
// at, verified against the same SHA-256 checksum. The iOS app links SQLCipher through SwiftPM.
// ---------------------------------------------------------------------------------------------
val sqlCipherAppleVersion = "4.21.0"
val sqlCipherAppleSha256 = "3797c858cee28ee9fca7f58a93cadee1fc461508c5ebd444e083f2cf16a8c03c"

abstract class DownloadSqlCipherXcframework : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val execOperations: ExecOperations
    @get:Inject abstract val fileSystemOperations: FileSystemOperations

    @TaskAction
    fun download() {
        val archive = temporaryDir.resolve("SQLCipher.xcframework.zip")
        val connection = URI(url.get()).toURL().openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 60_000
        }
        connection.getInputStream().use { input ->
            archive.outputStream().use { output -> input.copyTo(output) }
        }
        val actual = MessageDigest.getInstance("SHA-256")
            .digest(archive.readBytes())
            .joinToString("") { "%02x".format(it) }
        check(actual == sha256.get()) {
            "SQLCipher.xcframework.zip checksum mismatch: expected ${sha256.get()}, got $actual"
        }
        fileSystemOperations.delete { delete(outputDir) }
        // `unzip` (not Gradle's zipTree) so framework symlinks and permissions survive.
        execOperations.exec {
            commandLine("unzip", "-q", archive.absolutePath, "-d", outputDir.get().asFile.absolutePath)
        }
    }
}

/** The iOS app gets SQLCipher through SwiftPM, the bindings and tests through this build: they must match. */
abstract class CheckSqlCipherVersions : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val packageSwift: RegularFileProperty
    @get:Input abstract val expectedVersion: Property<String>

    @TaskAction
    fun check() {
        val declared = Regex("""SQLCipher\.swift(?:\.git)?"\s*,\s*exact:\s*"([^"]+)"""")
            .find(packageSwift.get().asFile.readText())?.groupValues?.get(1)
        check(declared == expectedVersion.get()) {
            "SQLCipher versions differ: sqlCipherAppleVersion is ${expectedVersion.get()}, " +
                "but ${packageSwift.get().asFile} has ${declared ?: "no exact version"}"
        }
    }
}

val checkSqlCipherVersions = tasks.register<CheckSqlCipherVersions>("checkSqlCipherVersions") {
    group = "verification"
    description = "Checks that Package.swift uses SQLCipher $sqlCipherAppleVersion, like this build."
    packageSwift.set(rootProject.layout.projectDirectory.file("swift/PetLogKit/Package.swift"))
    expectedVersion.set(sqlCipherAppleVersion)
}
tasks.named("check") { dependsOn(checkSqlCipherVersions) }

val sqlCipherDir = layout.buildDirectory.dir("sqlcipher")
val downloadSqlCipherXcframework = tasks.register<DownloadSqlCipherXcframework>("downloadSqlCipherXcframework") {
    group = "sqlcipher"
    description = "Downloads and verifies the official SQLCipher.xcframework $sqlCipherAppleVersion."
    url.set("https://github.com/sqlcipher/SQLCipher.swift/releases/download/$sqlCipherAppleVersion/SQLCipher.xcframework.zip")
    sha256.set(sqlCipherAppleSha256)
    outputDir.set(sqlCipherDir)
}

kotlin {
    explicitApi()

    compilerOptions {
        // expect/actual classes are still flagged as Beta; we use them deliberately.
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "com.roywatson.kmm_room_sqlcipher.petlog"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
        optimization {
            // Ships SQLCipher's keep rules inside the AAR, so apps don't have to know about them.
            consumerKeepRules.publish = true
            consumerKeepRules.file("consumer-rules.pro")
        }
        withHostTest {}
        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    val petLogKit = XCFramework("PetLogKit")

    // Each iOS target maps to the matching slice of SQLCipher.xcframework.
    mapOf(
        iosArm64() to "ios-arm64",
        iosSimulatorArm64() to "ios-arm64_x86_64-simulator",
    ).forEach { (target, slice) ->
        val sliceDir = sqlCipherDir.map { it.dir("SQLCipher.xcframework/$slice") }

        target.compilations.getByName("main").cinterops {
            create("sqlcipher") {
                definitionFile.set(file("src/nativeInterop/cinterop/sqlcipher.def"))
                includeDirs(sliceDir.map { it.dir("SQLCipher.framework/Headers") })
                tasks.named(interopProcessingTaskName) { dependsOn(downloadSqlCipherXcframework) }
            }
        }

        // The app framework is static: its sqlite3_* references are resolved when the iOS app links
        // SQLCipher.framework (via the swift/PetLogKit package). Nothing here links the system libsqlite3.
        target.binaries.framework {
            baseName = "PetLogKit"
            isStatic = true
            petLogKit.add(this)
        }

        // Test executables are real programs, so they must link SQLCipher themselves.
        target.binaries.withType<TestExecutable>().configureEach {
            val frameworkSearchPath = sliceDir.get().asFile.absolutePath
            linkerOpts("-F$frameworkSearchPath", "-framework", "SQLCipher", "-rpath", frameworkSearchPath)
            linkTaskProvider.configure { dependsOn(downloadSqlCipherXcframework) }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.androidx.room3.runtime)
            implementation(libs.androidx.sqlite)
            api(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.sqlcipher.android)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.testRunner)
            implementation(libs.androidx.testExtJunit)
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

dependencies {
    add("kspAndroid", libs.androidx.room3.compiler)
    add("kspIosArm64", libs.androidx.room3.compiler)
    add("kspIosSimulatorArm64", libs.androidx.room3.compiler)
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

// ---------------------------------------------------------------------------------------------
// Prebuilt artifacts for the consumer apps
//
// The apps never compile this project. They import what publishConsumerArtifacts produces:
//   Android  com.roywatson.kmm_room_sqlcipher:petlog:<version> in the local Maven repository
//   iOS      swift/PetLogKit, a Swift package that wraps PetLogKit.xcframework and SQLCipher
// ---------------------------------------------------------------------------------------------
val syncSwiftPackage = tasks.register<Sync>("syncSwiftPackage") {
    group = "publishing"
    description = "Builds the release PetLogKit.xcframework and copies it into the swift/PetLogKit package."
    dependsOn("assemblePetLogKitReleaseXCFramework", checkSqlCipherVersions)
    from(layout.buildDirectory.dir("XCFrameworks/release/PetLogKit.xcframework"))
    into(rootProject.layout.projectDirectory.dir("swift/PetLogKit/PetLogKit.xcframework"))
}

tasks.register("publishConsumerArtifacts") {
    group = "publishing"
    description = "Publishes everything the Android and iOS consumer apps import."
    dependsOn("publishToMavenLocal", syncSwiftPackage)
}
