import com.nuvio.build.OutlineStringLayoutsTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// Stock Compose generation only: keep the original public package, resource
// paths and default Res class so existing callers need no import/path changes.
compose.resources {
    publicResClass = true
    packageOfResClass = "nuvio.composeapp.generated.resources"
    generateResClass = always
}

kotlin {
    android {
        namespace = "com.nuvio.app.resources"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        androidResources.enable = true
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.components.resources)
            // Compose's compiler validates the runtime on the compile classpath.
            // The resources Android API variant alone exposes only Kotlin stdlib.
            implementation(libs.compose.runtime)
        }
    }
}

// Android qualification only. Leave the normal KMP source graph intact unless
// explicitly testing the pinned Compose generator in an Android build.
val stringLayouts = providers.gradleProperty("nuvio.android.stringLayouts").orElse("false").get()
if (stringLayouts != "false") {
    require(stringLayouts in setOf("true", "indexed", "packed")) {
        "Use false, true, indexed or packed for string layouts"
    }
    require(libs.versions.composeMultiplatform.get() == "1.13.0") { "Recheck the Compose accessor format" }
    val accessors = layout.buildDirectory.dir("generated/compose/resourceGenerator/kotlin/commonMainResourceAccessors")
    val outlined = tasks.register<OutlineStringLayoutsTask>("outlineAndroidStringLayouts") {
        dependsOn("generateResourceAccessorsForCommonMain")
        original.set(accessors)
        indexed.set(stringLayouts != "true")
        packed.set(stringLayouts == "packed")
        destination.set(layout.buildDirectory.dir("generated/nuvio/layoutAccessors"))
    }
    kotlin.sourceSets.named("commonMain").configure {
        // KGP also consumes directory roots directly. A file exclusion here
        // would leave duplicate declarations in the Android compilation.
        val originalRoot = accessors.get().asFile.absoluteFile.normalize()
        val roots = kotlin.srcDirs.map { it.absoluteFile.normalize() }
        require(roots.count { it == originalRoot } == 1) { "Unexpected Compose source roots" }
        val producers = kotlin.sourceDirectories.buildDependencies.getDependencies(null)
        val retained = project.files(roots - originalRoot).builtBy(producers)
        kotlin.setSrcDirs(listOf(retained, outlined.flatMap { it.destination }))
        if (stringLayouts == "packed") kotlin.srcDir("src/packedStrings/kotlin")
        check(originalRoot !in kotlin.srcDirs.map { it.absoluteFile.normalize() })
    }
}
