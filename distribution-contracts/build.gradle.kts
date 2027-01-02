import com.nuvio.build.GenerateDistributionSelectorAbi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

// Public contract only: no runtime implementation, generated credentials, or core dependency.
val selectorAbi = tasks.register<GenerateDistributionSelectorAbi>("generateDistributionSelectorAbi") {
    outputJar.set(layout.buildDirectory.file("generated/distribution-selector-abi/selector.jar"))
}

kotlin {
    android {
        namespace = "com.nuvio.distribution.contracts"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    iosArm64()
    iosSimulatorArm64()
}

// Use the public KotlinCompilation output API, not undocumented AGP intermediates.
kotlin.targets.named("android").configure {
    compilations.named("main").configure {
        val contractOutput = output.classesDirs
        val contractCompile = compileTaskProvider
        selectorAbi.configure {
            contractClasses.from(contractOutput)
            dependsOn(contractCompile)
        }
    }
}

configurations.create("distributionSelectorAbi") {
    isCanBeConsumed = true
    isCanBeResolved = false
    isVisible = false
    outgoing.artifact(selectorAbi.flatMap { it.outputJar }) {
        builtBy(selectorAbi)
    }
}
