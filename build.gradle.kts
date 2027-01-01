import com.vanniktech.maven.publish.MavenPublishBaseExtension
import org.gradle.api.publish.PublishingExtension

plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.vanniktech.maven.publish) apply false
    alias(libs.plugins.kover)
}

allprojects {
    group = "io.github.sparkyofficial-ops"
    version = "0.1.0"
}

// Enable Android target when an Android SDK is available (or -Pton.enableAndroid=true).
// On JVM-only machines without an Android SDK, the JVM target builds and runs tests cleanly.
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

val publishedModules = mapOf(
    "ton-core" to "TON core primitives for Kotlin: Address, 128-bit Coins, BitString, Cell, CellBuilder, CellSlice, and BoC serialization.",
    "ton-crypto" to "TON cryptographic primitives for Kotlin: Ed25519 keypairs and signatures, HMAC-SHA512, PBKDF2, and 24-word TON mnemonics.",
    "ton-contracts" to "TON smart-contract builders for Kotlin: Wallet v4r2, Wallet W5 (v5r1), and TEP-74 Jetton transfer and burn payloads.",
    "ton-client" to "Lightweight Ktor HTTP client for TON Center API v2 with typed models, rate-limit metadata, and MockEngine test support."
)

val hasSigningConfig = !providers.gradleProperty("signingInMemoryKey").orNull.isNullOrBlank() ||
    !providers.gradleProperty("signing.keyId").orNull.isNullOrBlank()

subprojects.filter { it.name in publishedModules }.forEach { proj ->
    proj.apply(plugin = "org.jetbrains.kotlinx.kover")
    proj.apply(plugin = "com.vanniktech.maven.publish")
    proj.extensions.configure<MavenPublishBaseExtension>("mavenPublishing") {
        publishToMavenCentral(automaticRelease = true)
        if (hasSigningConfig) {
            signAllPublications()
        }
        coordinates(proj.group.toString(), proj.name, proj.version.toString())

        pom {
            name.set(proj.name)
            description.set(publishedModules.getValue(proj.name))
            inceptionYear.set("2026")
            url.set("https://github.com/SparkyOfficial-ops/ton-kmp-core")
            licenses {
                license {
                    name.set("MIT License")
                    url.set("https://opensource.org/licenses/MIT")
                    distribution.set("https://opensource.org/licenses/MIT")
                }
            }
            developers {
                developer {
                    id.set("SparkyOfficial-ops")
                    name.set("SparkyOfficial-ops")
                    url.set("https://github.com/SparkyOfficial-ops")
                }
            }
            scm {
                url.set("https://github.com/SparkyOfficial-ops/ton-kmp-core")
                connection.set("scm:git:git://github.com/SparkyOfficial-ops/ton-kmp-core.git")
                developerConnection.set("scm:git:ssh://git@github.com/SparkyOfficial-ops/ton-kmp-core.git")
            }
        }
    }

    proj.extensions.configure<PublishingExtension>("publishing") {
        repositories {
            maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/SparkyOfficial-ops/ton-kmp-core")
                credentials {
                    username = providers.gradleProperty("gpr.user").orNull
                        ?: System.getenv("GITHUB_ACTOR")
                    password = providers.gradleProperty("gpr.key").orNull
                        ?: System.getenv("GITHUB_TOKEN")
                }
            }
        }
    }
}

kover {
    merge {
        subprojects()
    }
}
