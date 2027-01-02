import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

kotlin {
    android {
        namespace = "com.nuvio.distribution.full"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        withHostTest { }
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }

    sourceSets {
        androidMain {
            kotlin.srcDir("src/sharedMain/kotlin")
            dependencies {
                implementation(project(":distribution-contracts"))
                implementation(project(":composeApp"))
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kermit)
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
            }
        }
        getByName("androidHostTest") {
            dependencies {
                implementation(libs.kotlin.test)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:${libs.versions.kotlinx.coroutines.get()}")
                implementation("com.squareup.okhttp3:mockwebserver:5.3.2")
            }
        }
    }
}

// These moved host regressions retain fresh execution when explicitly selected.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    if (name == "testAndroidHostTest") {
        outputs.upToDateWhen { false }
        outputs.cacheIf("Full trailer regression evidence requires a fresh execution") { false }
    }
}
