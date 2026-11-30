import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.2.20"
    kotlin("plugin.compose") version "2.2.20"
    id("org.jetbrains.compose") version "1.9.3"
}

// Version of the Windows release, e.g. -PappVersionName=1.4.0 (the release workflow passes it). MSI needs three plain numbers.
val appVersionName = (project.findProperty("appVersionName") as String?) ?: "0.1.0"
val msiVersion = Regex("""^(\d+)\.(\d+)\.(\d+)""").find(appVersionName)?.value ?: "0.1.0"

val androidApp = rootDir.resolve("../app")
val generated = layout.buildDirectory.dir("generated/shared")

kotlin {
    jvmToolchain(21)
    sourceSets {
        main {
            kotlin.srcDir(generated.map { it.dir("main-kotlin") })
            resources.srcDir(generated.map { it.dir("resources") })
        }
        test {
            kotlin.srcDir(generated.map { it.dir("test-kotlin") })
        }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    // Android's own org.json, so the shared stores parse and print JSON exactly as on the phone.
    implementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")

    testImplementation("junit:junit:4.13.2")
}

// ---- code shared with the Android app: copied verbatim at build time, from an explicit allow-list ----------------------------
fun names(file: String) = file(file).readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

val syncSharedMain by tasks.registering(Sync::class) {
    val wanted = names("shared-sources.txt")
    val appSources = androidApp.resolve("src/main/java/com/kinescope/app")
    from(appSources) { include(wanted) }
    into(generated.map { it.dir("main-kotlin/com/kinescope/app") })
    doFirst {
        val missing = wanted.filterNot { appSources.resolve(it).isFile }
        check(missing.isEmpty()) { "shared-sources.txt lists files that no longer exist in app/: $missing" }
    }
}

val syncSharedTests by tasks.registering(Sync::class) {
    val wanted = names("shared-tests.txt")
    from(androidApp.resolve("src/test/java/com/kinescope/app")) { include(wanted) }
    into(generated.map { it.dir("test-kotlin/com/kinescope/app") })
}

// The phone app's texts (EN + RU) and the bundled strategy list are used as they are.
val syncSharedResources by tasks.registering(Sync::class) {
    from(androidApp.resolve("src/main/res/values/strings.xml")) { into("android-res/values") }
    from(androidApp.resolve("src/main/res/values-ru/strings.xml")) { into("android-res/values-ru") }
    from(androidApp.resolve("src/main/assets")) { into("assets") }
    into(generated.map { it.dir("resources") })
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    dependsOn(syncSharedMain, syncSharedTests)
}
tasks.named("processResources") { dependsOn(syncSharedResources) }

tasks.test {
    useJUnit()
    // The shared tests read the phone app's resources by relative path, so they run from app/.
    workingDir = androidApp
    systemProperty("kinescope.windows.dir", projectDir.path)
    // Set by the release workflow after it builds ciadpi.exe; without it the engine round-trip test skips itself.
    systemProperty("kinescope.ciadpi", System.getenv("CIADPI_EXE") ?: "")
    // Tests must never touch the real per-user folder.
    environment("LOCALAPPDATA", layout.buildDirectory.dir("test-appdata").get().asFile.path)
}

compose.desktop {
    application {
        mainClass = "com.kinescope.desktop.MainKt"
        jvmArgs += listOf("-Dkinescope.version=$appVersionName", "-Xmx512m")

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Kinescope"
            packageVersion = msiVersion
            description = "Download YouTube and Instagram videos for offline viewing"
            vendor = "Kinescope"
            // The tools the installer carries (yt-dlp, ffmpeg, qjs, ciadpi); the release workflow fills build/bundled-tools/common.
            appResourcesRootDir.set(layout.buildDirectory.dir("bundled-tools"))
            includeAllModules = true

            windows {
                menuGroup = "Kinescope"
                // Patch 81: the program file, the Start Menu entry and the shortcuts carry the phone's television icon.
                iconFile.set(project.file("icons/kinescope.ico"))
                shortcut = true
                dirChooser = true
                // Installs for the current user only: no administrator rights, and the app can update its own tools.
                perUserInstall = true
                upgradeUuid = "6f3c1c64-5a0e-4a53-9d54-2d1f3a8f0b71"
            }
        }
    }
}
