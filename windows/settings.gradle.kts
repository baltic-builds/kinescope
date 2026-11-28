// Standalone build for the Windows app. It is deliberately NOT part of the Android build (../settings.gradle.kts):
// `./gradlew assembleDebug` at the repository root never touches this folder, so a problem here cannot break the phone app.
// Run it with the root wrapper:  ./gradlew -p windows <task>
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "kinescope-windows"
