import com.nuvio.build.ExtractMaterialIconSourcesTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

// The original Compose asset is frozen upstream at 1.7.3. On Android it
// resolves the 1.7.6 AAR; every selected source was verified byte-identical.
val extendedIconSources = configurations.create("extendedIconSources") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
dependencies.add(extendedIconSources.name, "org.jetbrains.compose.material:material-icons-extended:1.7.3:sources@jar")
val extractSelectedIcons = tasks.register<ExtractMaterialIconSourcesTask>("extractSelectedMaterialIcons") {
    sourceArchive.set(layout.file(extendedIconSources.elements.map { artifacts ->
        require(artifacts.size == 1) { "Expected one pinned Material icon source archive" }
        artifacts.single().asFile
    }))
    selectionManifest.set(layout.projectDirectory.file("selected-icons.txt"))
    expectedArchiveSha256.set("4e23237644f7da35c391cc4c0263b95248605f499ab46f6d2c92d4fe48793d5a")
    ownedProjectDirectory.set(layout.projectDirectory)
    outputDirectory.set(layout.projectDirectory.dir("build/generated/nuvio/materialIcons"))
}

kotlin {
    android {
        namespace = "com.nuvio.materialicons.subset"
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
    sourceSets {
        commonMain {
            kotlin.srcDir(extractSelectedIcons.flatMap { it.outputDirectory })
            dependencies {
                api("org.jetbrains.compose.material:material-icons-core:1.7.3")
                implementation(libs.compose.ui)
            }
        }
    }
}
