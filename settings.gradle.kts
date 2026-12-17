pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
        maven("https://maven.kikugie.dev/snapshots") { name = "KikuGie Snapshots" }
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("net.fabricmc.fabric-loom") version providers.gradleProperty("loom_version").get()
        id("net.fabricmc.fabric-loom-remap") version providers.gradleProperty("loom_version").get()
        id("dev.kikugie.stonecutter") version providers.gradleProperty("stonecutter_version").get()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("dev.kikugie.stonecutter")
}

rootProject.name = "pylive-multiversion"

stonecutter {
    create(rootProject) {
        version("1.21.11", "1.21.11").buildscript("build.remap.gradle.kts")
        version("26.2", "26.2").buildscript("build.unobf.gradle.kts")
        version("26.3", "26.3").buildscript("build.unobf.gradle.kts")
        vcsVersion = "26.3"
    }
}
