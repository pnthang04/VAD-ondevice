plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.vad"
    compileSdk = 35
    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets["androidTest"].assets.srcDir(layout.buildDirectory.dir("generated/androidTestModel"))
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
            it.inputs.file(repoRoot.resolve("models/silero_vad.onnx"))
        }
    }
}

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
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

val testModel = rootProject.file("../models/silero_vad.onnx")
val copyTestModel by tasks.registering(Sync::class) {
    from(testModel)
    into(layout.buildDirectory.dir("generated/androidTestModel"))
}
tasks.named("preBuild").configure {
    dependsOn(copyTestModel)
    doLast { check(testModel.isFile) { "Missing model: ${testModel.absolutePath}" } }
}
