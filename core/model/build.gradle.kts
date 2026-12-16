plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvm()
    // the web viewer runs in the browser
    wasmJs { browser() }
}
