plugins {
    id("com.android.library") version "8.7.3" apply false
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.1.21" apply false
}

subprojects {
    configurations.configureEach {
        resolutionStrategy.failOnNonReproducibleResolution()
    }
    // AGP enables JaCoCo for debug unit tests. Export the XML coverage report.
    plugins.withId("jacoco") {
        extensions.configure<org.gradle.testing.jacoco.plugins.JacocoPluginExtension> {
            toolVersion = "0.8.12"
        }
        tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("unitTestCoverage") {
            dependsOn("testDebugUnitTest")
            executionData.from(providers.provider {
                val test = tasks.named<Test>("testDebugUnitTest").get()
                requireNotNull(test.extensions
                    .getByType<org.gradle.testing.jacoco.plugins.JacocoTaskExtension>().destinationFile)
            })
            classDirectories.from(layout.buildDirectory.dir("tmp/kotlin-classes/debug"))
            sourceDirectories.from(file("src/main/java"))
            reports {
                xml.required.set(true)
                html.required.set(true)
            }
        }
    }
}
