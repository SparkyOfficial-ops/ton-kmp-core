import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

val hasAndroidSdk: Boolean by rootProject.extra
if (hasAndroidSdk) {
    apply(plugin = "com.android.library")
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    if (hasAndroidSdk) {
        androidTarget {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
            }
        }
    }

    // iosArm64()
    // iosSimulatorArm64()
    // TODO: fix xcode on windows

    sourceSets {
        commonMain.dependencies {
            api(project(":ton-core"))
            api(project(":ton-crypto"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

if (hasAndroidSdk) {
    extensions.configure<com.android.build.gradle.LibraryExtension>("android") {
        namespace = "io.github.sparkyofficial.ton.contracts"
        compileSdk = 35
        defaultConfig {
            minSdk = 24
        }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
    }
}
