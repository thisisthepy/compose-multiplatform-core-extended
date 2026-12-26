// A Kotlin/Native macOS application built by Gradle that hosts Compose content in the fork's
// AppKit and Metal window, org.thisisthepy.compose.window:native-macos. The window modules are
// built with Amper; a consumer needs only their Maven coordinates.
//
//   ./gradlew runDebugExecutableMacosArm64
//
// Kotlin has to be at least the version the klibs were compiled with (their .module files name
// it under kotlin-stdlib): a klib from a newer compiler does not link.
plugins {
    kotlin("multiplatform") version "2.4.20"
    kotlin("plugin.compose") version "2.4.20"
}

// One version for every library of the fork, Material 3 included.
//   ./gradlew -PcomposeExtended=<version> ...   for another one, such as a local -dev build
val compose = providers.gradleProperty("composeExtended").getOrElse("1.13.0-rc01-ext.2")

kotlin {
    macosArm64 {
        binaries.executable {
            entryPoint = "hello.main"
        }
    }
    sourceSets.macosMain.dependencies {
        implementation("org.thisisthepy.compose.window:common:$compose")
        implementation("org.thisisthepy.compose.window:native-macos:$compose")
        implementation("org.thisisthepy.compose.runtime:runtime:$compose")
        implementation("org.thisisthepy.compose.foundation:foundation:$compose")
        implementation("org.thisisthepy.compose.ui:ui:$compose")
        implementation("org.thisisthepy.compose.material3:material3:$compose")
    }
}
