plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.vad.sample"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.vad.sample"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/modelAssets"))
}

val modelFile = rootProject.file("../models/silero_vad.onnx")
val copyVadModel by tasks.registering(Sync::class) {
    from(modelFile)
    into(layout.buildDirectory.dir("generated/modelAssets"))
}

// Fail even if Sync would otherwise be skipped for a missing source file.
tasks.named("preBuild").configure {
    dependsOn(copyVadModel)
    doLast {
        check(modelFile.isFile) { "Missing model: ${modelFile.absolutePath}" }
    }
}

dependencies {
    implementation(project(":vad"))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Run the dependency-free JVM checks compiled from src/test.
val debugUnitTest = tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }
tasks.register<JavaExec>("testVadStats") {
    dependsOn("compileDebugUnitTestKotlin")
    classpath = files(debugUnitTest.map { files(it.testClassesDirs, it.classpath) })
    mainClass.set("com.example.vad.sample.SessionStatsTestKt")
}
