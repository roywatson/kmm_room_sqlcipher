rootProject.name = "android_consumer"

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        // The prebuilt pet log library, published by ./gradlew publishConsumerArtifacts in
        // ../kmm_room_sqlcipher_library. Nothing else may come from the local repository.
        mavenLocal {
            mavenContent { includeGroup("com.roywatson.kmm_room_sqlcipher") }
        }
    }
    // One version catalog for the library and this app. It is only a list of versions: no library
    // sources are compiled here.
    versionCatalogs {
        create("libs") {
            from(files("../kmm_room_sqlcipher_library/gradle/libs.versions.toml"))
        }
    }
}

include(":app")
