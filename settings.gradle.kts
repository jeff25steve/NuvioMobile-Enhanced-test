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
        // Keep the stable Media3 1.11.1 API level, but use Nuvio's reviewed
        // BidiUtils backport for media3-ui. exclusiveContent prevents Gradle
        // from silently falling back to Google's unpatched copy.
        exclusiveContent {
            forRepository {
                maven {
                    name = "nuvioPatchedMedia3"
                    url = uri(settingsDir.resolve("tools/media3/repository"))
                }
            }
            filter {
                includeModule("androidx.media3", "media3-ui")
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
include(":androidApp")
include(":baselineProfile")

// Qualification only; standard app project graph stays unchanged by default.
if (providers.gradleProperty("nuvio.icon.subset").orNull == "on") {
    include(":materialIconsSubset")
}
