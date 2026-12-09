pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ton-kmp-core"

include(":ton-core")
include(":ton-crypto")
include(":ton-contracts")
include(":ton-client")
// include(":ios-stub") // TODO: buy a Mac first
