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

rootProject.name = "ColorOS16-LiquidGlass"
include(":app")
include(":demo")
include(":testnotif")

include(":probe-alive")
project(":probe-alive").projectDir = file("tools/probe-alive")
