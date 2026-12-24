pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The release smoke test consumes the exact Maven artifact staged by CI.
        if (providers.gradleProperty("ciReleaseTest").orNull == "true") {
            exclusiveContent {
                forRepository {
                    maven { url = uri(rootDir.resolve("vad/build/maven-artifact")) }
                }
                filter { includeGroup("io.github.pnthang04.vad") }
            }
        }
    }
}
rootProject.name = "VADOnDevice"
include(":vad", ":sample", ":notes", ":release-smoke")
