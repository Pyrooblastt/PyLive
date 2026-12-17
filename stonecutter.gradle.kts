plugins {
    id("dev.kikugie.stonecutter")
}

stonecutter active "26.3"

tasks.register("buildAll") {
    group = "build"
    dependsOn(subprojects.map { "${it.path}:build" })
}
