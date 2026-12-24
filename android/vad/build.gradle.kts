import java.security.MessageDigest

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    jacoco
    id("maven-publish")
}

val benchmarkEvidence = providers.gradleProperty("vadBenchmarkEvidence").orElse("false")

android {
    namespace = "io.github.pnthang04.vad"
    publishing { singleVariant("release") }
    compileSdk = 35
    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["vadBenchmarkEvidence"] = benchmarkEvidence.get()
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/modelAssets"))
    sourceSets["androidTest"].assets.srcDir(layout.buildDirectory.dir("generated/androidTestVectors"))
    sourceSets["test"].java.srcDir("src/sharedTest/java")
    sourceSets["androidTest"].java.srcDir("src/sharedTest/java")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testCoverage { jacocoVersion = "0.8.12" }
    buildTypes { debug { enableUnitTestCoverage = true } }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        xmlReport = true
        textReport = true
        showAll = true
    }
    testOptions {
        unitTests.all {
            val repoRoot = rootProject.projectDir.parentFile
            it.systemProperty("vad.repoRoot", repoRoot.absolutePath)
            it.inputs.dir(repoRoot.resolve("testvectors"))
            it.inputs.files(repoRoot.resolve("models/silero_vad.onnx"), repoRoot.resolve("models/optimized/silero_vad_16k.onnx"))
        }
    }
}

kotlin { explicitApi() }

// Native desktop libraries are required by JVM tests. Keep the Android AAR out
// of their classpath so there is only one copy of the ONNX Runtime Java API.
configurations.matching {
    it.name.endsWith("UnitTestCompileClasspath") ||
        it.name.endsWith("UnitTestRuntimeClasspath")
}.configureEach {
    exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("com.google.code.gson:gson:2.11.0")
}

val optimizedModel = rootProject.file("../models/optimized/silero_vad_16k.onnx")
val testVectors = rootProject.file("../testvectors")
val upstreamModel = rootProject.file("../models/silero_vad.onnx")
val verifyModelIntegrity by tasks.registering {
    inputs.files(optimizedModel, upstreamModel)
    doLast {
        val expected = mapOf(
            optimizedModel to "4e3a3358bba74ff7cd2c9a34ad22104ffd74638d2e2d6802b5d8f38f3d88e39c",
            upstreamModel to "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31",
        )
        expected.forEach { (file, hash) ->
            val actual = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            check(actual == hash) { "SHA-256 mismatch for ${file.name}: $actual" }
        }
    }
}
val copyVadAssets by tasks.registering(Sync::class) {
    dependsOn(verifyModelIntegrity)
    from(optimizedModel) { rename { "silero_vad.onnx" } }
    into(layout.buildDirectory.dir("generated/modelAssets"))
}
val copyAndroidTestVectors by tasks.registering(Sync::class) {
    from(testVectors)
    into(layout.buildDirectory.dir("generated/androidTestVectors/testvectors"))
}
tasks.named("preBuild").configure {
    dependsOn(copyVadAssets, copyAndroidTestVectors)
    doLast {
        check(optimizedModel.isFile) { "Missing optimized model: ${optimizedModel.absolutePath}" }
        check(testVectors.isDirectory) { "Missing test vectors: ${testVectors.absolutePath}" }
    }
}

group = "io.github.pnthang04.vad"
version = "1.4.0-alpha.1"

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                groupId = project.group.toString()
                artifactId = "vad"
                version = project.version.toString()
                pom {
                    name.set("VAD on-device")
                    description.set("On-device voice activity detection SDK")
                    licenses {
                        license {
                            name.set("MIT License")
                            url.set("https://opensource.org/license/mit")
                            distribution.set("repo")
                        }
                    }
                }
            }
        }
    }
}
