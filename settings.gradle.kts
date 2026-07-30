pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/")
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "minecraft-ai-agent"

include(
    "common:context-api",
    "common:skill-api",
    "common:skill-registry",
    "common:protocol",
    "common:memory",
    "common:safety",
    "common:agent-core",
    "platform:minecraft-api",
    "platform:navigation-api",
    "cloud-agent:websocket-client",
    "cloud-agent:api-client",
    "fabric-1.21.11:minecraft-adapter",
    "fabric-1.21.11:skill-implementation",
    "fabric-1.21.11:mod-entry",
    "fabric-26.2:minecraft-adapter",
    "fabric-26.2:skill-implementation",
    "fabric-26.2:mod-entry",
    "tests"
)
