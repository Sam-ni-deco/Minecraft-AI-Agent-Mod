dependencies {
    testImplementation(project(":common:agent-core"))
    testImplementation(project(":common:memory"))
    testImplementation(project(":common:safety"))
    testImplementation(project(":platform:minecraft-api"))
    testImplementation(project(":platform:navigation-api"))
    testImplementation(project(":cloud-agent:api-client"))
    testImplementation(project(":cloud-agent:websocket-client"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
