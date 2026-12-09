plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.library) apply false
}

allprojects {
    group = "io.github.sparkyofficial.ton"
    version = "0.0.4-alpha"
}

// Helper: Android target is enabled when Android SDK is available (or -Pton.enableAndroid=true).
// On headless JVM-only machines without Android SDK, JVM target still builds and runs tests cleanly.
val hasAndroidSdk: Boolean by extra {
    val explicit = findProperty("ton.enableAndroid")?.toString()?.toBooleanStrictOrNull()
    if (explicit != null) {
        explicit
    } else {
        val envSdk = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        val localProps = rootProject.file("local.properties")
        val hasLocalSdk = localProps.exists() && localProps.readText().contains("sdk.dir=")
        !envSdk.isNullOrBlank() || hasLocalSdk
    }
}
