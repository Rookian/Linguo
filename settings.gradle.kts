pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "linguo"
include(":core")
// CORE_ONLY=1 builds and tests the pure-Kotlin logic without the Android SDK.
if (System.getenv("CORE_ONLY") == null) {
    include(":app")
}
