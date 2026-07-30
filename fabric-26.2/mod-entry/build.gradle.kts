import org.gradle.jvm.toolchain.JavaLanguageVersion

plugins {
    id("net.fabricmc.fabric-loom")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

dependencies {
    minecraft("com.mojang:minecraft:26.2")
    implementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    implementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_26_2")}")

    implementation(project(":fabric-26.2:skill-implementation"))
    implementation(project(":fabric-26.2:minecraft-adapter"))
    implementation(project(":cloud-agent:websocket-client"))
    implementation(project(":cloud-agent:api-client"))
    include(project(":fabric-26.2:skill-implementation"))
    include(project(":fabric-26.2:minecraft-adapter"))
    include(project(":common:agent-core"))
    include(project(":common:safety"))
    include(project(":common:memory"))
    include(project(":common:protocol"))
    include(project(":common:skill-registry"))
    include(project(":common:skill-api"))
    include(project(":common:context-api"))
    include(project(":platform:minecraft-api"))
    include(project(":platform:navigation-api"))
    include(project(":cloud-agent:websocket-client"))
    include(project(":cloud-agent:api-client"))
}

base {
    archivesName.set("minecraft-ai-agent-fabric-26.2")
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand(mapOf("version" to inputs.properties["version"]))
    }
}
