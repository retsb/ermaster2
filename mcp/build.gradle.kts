plugins {
    alias(libs.plugins.kotlin.jvm)
}

// The MCP tools for AI clients, shared by the app's HTTP server and the standalone stdio server
dependencies {
    api(project(":core:ai-ops"))
    api(platform(libs.ktor.bom))
    api(libs.mcp.kotlin.sdk.server)
    implementation(project(":core:model"))
    implementation(project(":core:edit"))
    implementation(project(":core:dialect"))
    implementation(project(":core:db-import"))
    implementation(project(":core:format"))
    implementation(project(":dialect:all"))
    implementation(project(":render"))
}
