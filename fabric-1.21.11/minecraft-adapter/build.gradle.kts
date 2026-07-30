plugins {
    id("net.fabricmc.fabric-loom-remap")
}

dependencies {
    minecraft("com.mojang:minecraft:1.21.11")
    mappings("net.fabricmc:yarn:${property("yarn_1_21_11")}:v2")
    modImplementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${property("fabric_api_1_21_11")}")

    api(project(":platform:minecraft-api"))
    api(project(":platform:navigation-api"))
    api(project(":common:context-api"))
    api(project(":common:safety"))
}
