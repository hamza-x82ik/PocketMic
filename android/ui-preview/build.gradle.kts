// Draws the screens of the phone app on a computer, with made-up sample data.
// It is a developer tool: the app does not depend on it, so nothing from here is in the APK.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    application
}

// The same files that the app uses. They contain no Android code.
kotlin.sourceSets.named("main") { kotlin.srcDir("../app/src/main/kotlin/io/github/hamzax82ik/pocketmic/ui") }

val system = System.getProperty("os.name").lowercase()
val desktop = if ("windows" in system) "windows-x64" else if ("mac" in system) "macos-arm64" else "linux-x64"

dependencies {
    implementation("org.jetbrains.compose.desktop:desktop-jvm-$desktop:${libs.versions.composeDesktop.get()}")
    implementation("org.jetbrains.compose.material3:material3-desktop:${libs.versions.composeDesktop.get()}")
    testImplementation(libs.junit)
}

application { mainClass = "PreviewKt" }

tasks.named<JavaExec>("run") {
    workingDir = rootDir
    args(layout.buildDirectory.dir("screens").get().asFile.path)
}
