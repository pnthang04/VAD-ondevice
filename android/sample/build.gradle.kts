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
        versionCode = 2
        versionName = "1.1.0-alpha.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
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
