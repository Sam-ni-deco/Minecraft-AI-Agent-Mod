plugins {
    id("net.fabricmc.fabric-loom-remap")
}

dependencies {
    minecraft("com.mojang:minecraft:1.21.11")
    mappings("net.fabricmc:yarn:${property("yarn_1_21_11")}:v2")
    modImplementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_1_21_11")}")

    implementation(project(":fabric-1.21.11:skill-implementation"))
    implementation(project(path = ":fabric-1.21.11:minecraft-adapter", configuration = "namedElements"))
    implementation(project(":cloud-agent:websocket-client"))
    implementation(project(":cloud-agent:api-client"))
    include(project(":fabric-1.21.11:skill-implementation"))
    include(project(":fabric-1.21.11:minecraft-adapter"))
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
    archivesName.set("minecraft-ai-agent-fabric-1.21.11")
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("fabric.mod.json") {
        expand(mapOf("version" to inputs.properties["version"]))
    }
}
