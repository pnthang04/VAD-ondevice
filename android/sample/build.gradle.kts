plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android { namespace = "com.example.vad.sample"; compileSdk = 35
    defaultConfig { applicationId = "com.example.vad.sample"; minSdk = 23; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/modelAssets"))
}
val copyVadModel by tasks.registering(Sync::class) {
    from(rootProject.file("../models/silero_vad.onnx"))
    into(layout.buildDirectory.dir("generated/modelAssets"))
}
tasks.named("preBuild").configure { dependsOn(copyVadModel) }
dependencies { implementation(project(":vad")) }
