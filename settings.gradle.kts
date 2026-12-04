pluginManagement {
    // Resolve the reviewed Kotlin JVM implementation directly when the marker is unavailable.
    // Keep the version pin and all repository/cache boundaries unchanged.
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "org.jetbrains.kotlin.jvm" && requested.version == "2.4.21") {
                useModule("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
            }
        }
    }
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        exclusiveContent {
            forRepository {
                maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
            }
            filter {
                includeVersion("org.robolectric", "android-all-instrumented", "14-robolectric-10818077-i7")
                includeVersion("org.robolectric", "android-all-instrumented", "16-robolectric-13921718-i7")
            }
        }
        google()
        mavenCentral()
    }
}
rootProject.name = "sablehealth-bridge"
include(":core", ":app")
