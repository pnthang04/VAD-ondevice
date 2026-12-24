// Resolves the published SDK and its dependencies the way an Android host would.
val sdk by configurations.creating {
    isCanBeConsumed = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
    }
}

repositories {
    maven {
        url = uri(providers.gradleProperty("repository").get())
        content { includeGroup("io.github.pnthang04.vad") }
    }
    google()
    mavenCentral()
}

dependencies {
    sdk("io.github.pnthang04.vad:vad:${providers.gradleProperty("sdkVersion").get()}")
}

tasks.register("resolveSdk") {
    val files: FileCollection = sdk
    doLast {
        val names = files.files.map { it.name }
        println(names)
        check(names.any { it.startsWith("vad-") && it.endsWith(".aar") }) { "SDK archive was not resolved" }
        check(names.any { it.startsWith("onnxruntime-android") && it.endsWith(".aar") }) { "ONNX Runtime was not resolved" }
    }
}
