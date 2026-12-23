plugins {
    alias(libs.plugins.kotlin.jvm)
}

// The command line (launcher ermaster2-cli): the MCP tools as commands on an .erm2 file
dependencies {
    implementation(project(":mcp"))
    implementation(project(":core:model"))
    implementation(project(":core:dialect"))
    testImplementation(project(":core:format"))
}

// the examples of the manuals and the tutorial are run
tasks.test { inputs.files(rootProject.files("docs/manual.md", "docs/manual.en.md", "docs/tutorial-cli.md", "docs/tutorial-cli.en.md")).withPathSensitivity(PathSensitivity.RELATIVE) }

// the SQL examples of the website are compared with the export, its screenshots must exist
tasks.test { inputs.files(rootProject.fileTree("site") { include("**/*.html", "examples/*") }, rootProject.fileTree("docs/images")).withPathSensitivity(PathSensitivity.RELATIVE) }
