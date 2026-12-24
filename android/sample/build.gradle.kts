plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    jacoco
}

val ciReleaseTest = providers.gradleProperty("ciReleaseTest").map(String::toBoolean).orElse(false)
val splitApk = providers.gradleProperty("splitApk").map(String::toBoolean).orElse(false)

android {
    namespace = "io.github.pnthang04.vad.sample"
    compileSdk = 35
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/deviceCheckAssets"))
    defaultConfig {
        applicationId = "io.github.pnthang04.vad.sample"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0-alpha.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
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
            if (ciReleaseTest.get()) signingConfig = signingConfigs.getByName("debug")
        }
    }
    splits {
        abi {
            isEnable = splitApk.get()
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = true
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        // R8 cannot shrink the native ONNX Runtime. Compress the shared libraries
        // in distribution APKs; Android extracts them during installation.
        variant.packaging.jniLibs.useLegacyPackaging.set(true)
        variant.packaging.jniLibs.useLegacyPackagingFromBundle.set(true)
    }
}

dependencies {
    if (ciReleaseTest.get()) {
        implementation("io.github.pnthang04.vad:vad:1.2.0-alpha.1")
    } else {
        implementation(project(":vad"))
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// The device check compares this phone with the probabilities of the Python reference.
val copyDeviceCheckVector by tasks.registering(Sync::class) {
    from(rootProject.file("../testvectors")) {
        include("synthetic_low.wav", "synthetic_low.json")
        rename("synthetic_low", "vector")
    }
    into(layout.buildDirectory.dir("generated/deviceCheckAssets/device_check"))
}
tasks.named("preBuild").configure { dependsOn(copyDeviceCheckVector) }

// Preserve the existing entry point while reporting the checks as JUnit tests.
tasks.register("testVadStats") {
    dependsOn("testDebugUnitTest")
}
