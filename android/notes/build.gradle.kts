import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    jacoco
}

// Shared with the Python evaluation, which measures this exact recognizer. Ignored by Git.
val recognizerFolder = rootProject.file("../data/asr")
// Written by reference/notes_fixture.py from public recordings that are not committed.
val fixtureFolder = rootProject.file("../data/notes_fixture")
val splitApk = providers.gradleProperty("splitApk").map(String::toBoolean).orElse(false)

android {
    namespace = "io.github.pnthang04.vad.notes"
    compileSdk = 35
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/recognizerAssets"))
    sourceSets["androidTest"].assets.srcDir(fixtureFolder)
    sourceSets["test"].java.srcDir("src/sharedTest/java")
    sourceSets["androidTest"].java.srcDir("src/sharedTest/java")
    defaultConfig {
        applicationId = "io.github.pnthang04.vad.notes"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "1.6.0-alpha.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // The recognizer is mapped from the APK, which needs it uncompressed.
    androidResources { noCompress += "onnx" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        xmlReport = true
        textReport = true
        showAll = true
    }
    testCoverage { jacocoVersion = "0.8.12" }
    buildTypes {
        debug { enableUnitTestCoverage = true }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // A test key until the project has a distribution channel, as for the sample app.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    splits {
        abi {
            isEnable = splitApk.get()
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    testOptions {
        unitTests.all {
            it.systemProperty("notes.recognizer", recognizerFolder.absolutePath)
            it.systemProperty("notes.fixture", fixtureFolder.absolutePath)
            it.inputs.files(fileTree(recognizerFolder), fileTree(fixtureFolder), fileTree(rootProject.file("../models/punctuation")),
                fileTree(rootProject.file("../reference")) { include("*.json") })
            it.maxHeapSize = "1g"
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
    }
}

// JVM tests run the recognizer on the desktop runtime, so only one copy of its Java API may be present.
configurations.matching {
    it.name.endsWith("UnitTestCompileClasspath") || it.name.endsWith("UnitTestRuntimeClasspath")
}.configureEach {
    exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
}

dependencies {
    implementation(project(":vad"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.32.0")
    testImplementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("com.google.code.gson:gson:2.11.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

/** Downloads the recognizer once and refuses any file that is not the one that was measured. */
abstract class FetchRecognizer : DefaultTask() {
    @get:Input abstract val source: Property<String>
    @get:Input abstract val digests: MapProperty<String, String>
    @get:OutputDirectory abstract val folder: DirectoryProperty

    @TaskAction
    fun fetch() = digests.get().forEach { (name, digest) ->
        val file = folder.get().asFile.resolve(name)
        if (!file.isFile || sha256(file) != digest) {
            val partial = file.resolveSibling("$name.partial")
            val connection = URI(source.get() + name).toURL().openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }
            connection.getInputStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            check(sha256(partial) == digest) { "SHA-256 mismatch for $name" }
            check((!file.exists() || file.delete()) && partial.renameTo(file)) { "Cannot replace $file" }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

val fetchRecognizer by tasks.registering(FetchRecognizer::class) {
    source.set("https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-vi-int8-2025-04-20/resolve/" +
        "b2745a435379992ad3f299635468db0c34918e1e/")
    digests.set(mapOf(
        "encoder-epoch-12-avg-8.int8.onnx" to "b3abdef7a660fea7faf5e076b3c7613b0fc98406707103784d018189bb522124",
        "decoder-epoch-12-avg-8.onnx" to "d1d27cca84c824a8acf5ce6edf0f2c0880cfe295d2e69b95134de1707e1d9998",
        "joiner-epoch-12-avg-8.int8.onnx" to "38ec49e1c18e4feb0cad4de13e25c83a866cf56f4a66f22e8ff579d591a69a46",
        "tokens.txt" to "f536d03c2e95ebd2930cf0abec88e823bd17d3c1933da7ae6a82db3b80605e15",
    ))
    folder.set(recognizerFolder)
}
val copyRecognizer by tasks.registering(Sync::class) {
    dependsOn(fetchRecognizer)
    from(recognizerFolder) {
        include("*.onnx", "tokens.txt")
        rename { if (it.endsWith(".onnx")) it.substringBefore('-') + ".onnx" else it }
    }
    into(layout.buildDirectory.dir("generated/recognizerAssets/recognizer"))
}
val copyPunctuation by tasks.registering(Sync::class) {
    from(rootProject.file("../models/punctuation"))
    into(layout.buildDirectory.dir("generated/recognizerAssets/punctuation"))
}
tasks.named("preBuild").configure { dependsOn(copyRecognizer, copyPunctuation) }
