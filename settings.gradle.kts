rootProject.name = "KinPulse"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Lets Gradle download the JDK 17 toolchain automatically if it is not installed.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(
    ":protocol",
    ":domain",
    ":ble",
    ":devices",
    ":data",
    ":shared-ui",
    ":androidApp",
    ":simulator",
)
