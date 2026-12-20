plugins {
    id("net.fabricmc.fabric-loom-remap")
    id("maven-publish")
}

fun prop(name: String): String = project.property(name) as String

val minecraftVersion = prop("minecraft_version")
val fabricLoaderVersion = prop("fabric_loader_version")
val fabricApiVersion = prop("fabric_api_version")
val modmenuVersion = prop("modmenu_version")
val javaVersion = prop("java_version")
val modVersion = prop("mod_version")
val mavenGroup = prop("maven_group")
val archivesBaseName = prop("archives_base_name")

version = "$modVersion+$minecraftVersion"
group = mavenGroup

base {
    archivesName.set(archivesBaseName)
}

repositories {
    maven("https://maven.terraformersmc.com/releases/") { name = "TerraformersMC" }
    maven("https://jitpack.io") { name = "JitPack" }
    flatDir { dirs(rootProject.file("libs")) }
    mavenCentral()
}

val newpipeBundle by configurations.creating {
    isTransitive = true
    exclude(group = "com.google.code.gson")
    exclude(group = "org.slf4j")
    exclude(group = "com.google.guava")
    exclude(group = "org.apache.commons")
    exclude(group = "com.google.protobuf")
    exclude(group = "com.google.code.findbugs")
    exclude(group = "com.github.spotbugs")
    exclude(group = "org.jetbrains")
    exclude(group = "org.jspecify")
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:$fabricLoaderVersion")
    modImplementation("net.fabricmc.fabric-api:fabric-api:$fabricApiVersion")
    modCompileOnly("com.terraformersmc:modmenu:$modmenuVersion")
    compileOnly("org.lwjgl:lwjgl-opengl:3.3.3")
    compileOnly("org.lwjgl:lwjgl-openal:3.3.3")
    compileOnly("org.lwjgl:lwjgl-stb:3.3.3")

    // Pure-Java audio decoders bundled via Fabric Jar-in-Jar (zero native .so -> works on Android / Zalith Launcher)
    implementation("io.github.jaredmdobson:concentus:1.0.2")
    include("io.github.jaredmdobson:concentus:1.0.2")
    implementation("javazoom:jlayer:1.0.1")
    include("javazoom:jlayer:1.0.1")

    // Pure-Java NewPipeExtractor (YouTube + SoundCloud with Rhino JS cipher/n-param solver, zero native .so)
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1") {
        exclude(group = "com.google.code.gson")
        exclude(group = "org.slf4j")
        exclude(group = "com.google.guava")
        exclude(group = "org.apache.commons")
        exclude(group = "com.google.protobuf")
        exclude(group = "com.google.code.findbugs")
        exclude(group = "com.github.spotbugs")
        exclude(group = "org.jetbrains")
        exclude(group = "org.jspecify")
    }
    newpipeBundle("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")

    // Pure-Java TikTok Live client (repacked from Client-1.13.1-Release-all.jar without gson & slf4j)
    // Bundles TikTokLiveJava API+Client, DepenDance (Full/Injector/Decorator), protobuf-java, Java-WebSocket
    implementation("local:tiktok-live-java-client:1.13.1-clean")
    include("local:tiktok-live-java-client:1.13.1-clean")
}

afterEvaluate {
    newpipeBundle.resolvedConfiguration.resolvedArtifacts.forEach { art ->
        val id = art.moduleVersion.id
        dependencies.add("include", "${id.group}:${id.name}:${id.version}")
    }
}

loom {
    splitEnvironmentSourceSets()

    mods {
        create("pylive") {
            sourceSet(sourceSets.main.get())
            sourceSet(sourceSets.getByName("client"))
        }
    }
}

java {
    val ver = JavaVersion.toVersion(javaVersion.toInt())
    sourceCompatibility = ver
    targetCompatibility = ver
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(javaVersion.toInt()))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(javaVersion.toInt())
    options.encoding = "UTF-8"
}

tasks.processResources {
    val props = mapOf(
        "version" to project.version.toString(),
        "minecraft_version" to minecraftVersion,
        "fabric_loader_version" to fabricLoaderVersion,
        "java_version" to javaVersion
    )
    inputs.properties(props)
    filesMatching(listOf("fabric.mod.json", "pylive.mixins.json")) {
        expand(props)
    }
}

tasks.jar {
    from(rootProject.file("LICENSE")) {
        rename { "${it}_pylive" }
    }
    from(rootProject.file("NOTICE")) {
        rename { "${it}_pylive" }
    }
}
