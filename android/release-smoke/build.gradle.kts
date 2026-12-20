plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// A separately signed instrumentation APK. It has no dependency on the VAD
// implementation and instruments the installed, non-debuggable release APK.
android {
    namespace = "io.github.pnthang04.vad.sample.smoke"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.pnthang04.vad.sample.smoke"
        minSdk = 24
        targetSdk = 35
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.test:runner:1.6.2")
    implementation("androidx.test:rules:1.6.1")
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("junit:junit:4.13.2")
}
