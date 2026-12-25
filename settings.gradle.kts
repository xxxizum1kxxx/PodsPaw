pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "PodsPaw"
include(":app")

val yoinSymbolsBuild = file("third_party/yoin-symbols/android")
check(yoinSymbolsBuild.isDirectory) {
    "Missing third_party/yoin-symbols/android checkout."
}
includeBuild(yoinSymbolsBuild)
