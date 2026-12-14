pluginManagement {
    repositories {
        maven {
            name = "Fabric"
            url = uri("https://maven.fabricmc.net/")
        }
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "saddle-mod"

include("core", "neoforge:1.21.1", "fabric:1.20.1", "fabric:1.21.1", "forge:1.20.1")
