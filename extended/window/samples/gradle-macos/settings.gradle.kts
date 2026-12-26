pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
        // A build of the fork's own, published with extended/compose/publish-local.sh.
        mavenLocal()
    }
}
rootProject.name = "gradle-macos"
