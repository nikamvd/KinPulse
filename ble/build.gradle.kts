plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
}

kotlin {
    androidTarget()
    jvm() // fast desktop tests with FakeTransport; Kable is only wired for mobile targets
    iosX64()
    iosArm64()
    iosSimulatorArm64()
    jvmToolchain(17)
    sourceSets.all { languageSettings.optIn("kotlin.time.ExperimentalTime") }

    // Adds a shared "mobileMain" source set (Android + iOS) for the Kable implementation.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("mobile") {
                withAndroidTarget()
                withIos()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        getByName("mobileMain").dependencies {
            api(libs.kable.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

android {
    namespace = "app.kinpulse.ble"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}
