plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("maven-publish")
}

android {
    namespace = "com.example.vad"
    publishing { singleVariant("release") }
    compileSdk = 35
    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
val copyVadAssets by tasks.registering(Sync::class) {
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

group = "com.example.vad"
version = "1.1.0-alpha.1"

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
                }
            }
        }
    }
}
