rootProject.name = "Nuvio"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        // Keep the stable Media3 1.11.1 API level. Both independently
        // qualified UI and official-source ExoPlayer backports are exact
        // local publications; all other modules retain normal Maven resolution.
        // exclusiveContent prevents silent fallback to unpatched copies.
        exclusiveContent {
            forRepository {
                maven {
                    name = "nuvioPatchedMedia3"
                    url = uri(settingsDir.resolve("tools/media3/repository"))
                }
            }
            filter {
                includeModule("androidx.media3", "media3-ui")
                includeModule("androidx.media3", "media3-exoplayer")
            }
        }
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

include(":composeApp")
include(":composeResources")
project(":composeResources").projectDir = file("composeApp/resources")
include(":androidApp")
include(":baselineProfile")
