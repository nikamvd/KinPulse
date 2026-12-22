plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
}

kotlin {
    androidTarget()
    jvm() // fast desktop tests: ./gradlew :protocol:jvmTest
    iosX64()
    iosArm64()
    iosSimulatorArm64()
    jvmToolchain(17)
    sourceSets.all { languageSettings.optIn("kotlin.time.ExperimentalTime") }

    sourceSets {
        commonMain.dependencies {
            // Pure Kotlin: no dependencies on purpose.
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

android {
    namespace = "app.kinpulse.protocol"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

