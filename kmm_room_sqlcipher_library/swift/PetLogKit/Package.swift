// swift-tools-version: 5.9
import PackageDescription

// Wraps the prebuilt Kotlin framework for iOS apps. Build the XCFramework first:
//
//     cd kmm_room_sqlcipher_library && ./gradlew publishConsumerArtifacts
//
// PetLogKit is a static framework whose sqlite3_* symbols are unresolved on purpose. The
// PetLogKitSQLCipher target makes every consumer of this package link SQLCipher to supply them, so
// an app can't end up on the system libsqlite3, which has no encryption.
let package = Package(
    name: "PetLogKit",
    platforms: [.iOS(.v17)],
    products: [
        .library(name: "PetLogKit", targets: ["PetLogKit", "PetLogKitSQLCipher"]),
    ],
    dependencies: [
        // Keep in step with sqlCipherAppleVersion in petlog/build.gradle.kts (checkSqlCipherVersions enforces it).
        .package(url: "https://github.com/sqlcipher/SQLCipher.swift.git", exact: "4.21.0"),
    ],
    targets: [
        .binaryTarget(name: "PetLogKit", path: "PetLogKit.xcframework"),
        .target(
            name: "PetLogKitSQLCipher",
            dependencies: [
                "PetLogKit",
                .product(name: "SQLCipher", package: "SQLCipher.swift"),
            ]
        ),
    ]
)
