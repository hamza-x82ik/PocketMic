// Draws the screens of the phone app on a computer, with made-up sample data.
// It is a developer tool: the app does not depend on it, so nothing from here is in the APK.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
}

// The same files that the app uses. They contain no Android code.
kotlin.sourceSets.named("main") { kotlin.srcDir("../app/src/main/kotlin/io/github/hamzax82ik/pocketmic/ui") }
// The reviewer's own test, exactly as delivered. See tests/independent/README.md.
kotlin.sourceSets.named("test") { kotlin.srcDir("../../tests/independent/screens") }

val system = System.getProperty("os.name").lowercase()
val desktop = if ("windows" in system) "windows-x64" else if ("mac" in system) "macos-arm64" else "linux-x64"

dependencies {
    implementation(project(":core"))
    implementation("org.jetbrains.compose.desktop:desktop-jvm-$desktop:${libs.versions.composeDesktop.get()}")
    implementation("org.jetbrains.compose.material3:material3-desktop:${libs.versions.composeDesktop.get()}")
    testImplementation(libs.junit)
}

// One program per shape, so that they can run at the same time: gradlew :ui-preview:pictures --parallel
val pictures by tasks.registering
for (shape in listOf("dark", "light", "320x700 text 160", "landscape")) {
    val draw = tasks.register<JavaExec>("draw" + shape.filter { it.isLetterOrDigit() }.replaceFirstChar(Char::uppercase)) {
        classpath = sourceSets["main"].runtimeClasspath
        mainClass = "PreviewKt"
        workingDir = rootDir
        args(layout.buildDirectory.dir("screens").get().asFile.path, shape)
    }
    pictures { dependsOn(draw) }
}

// Saves the animations step by step: gradlew :ui-preview:motion
tasks.register<JavaExec>("motion") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "MotionFramesKt"
    workingDir = rootDir
    args(layout.buildDirectory.dir("screens").get().asFile.path)
}

// Opens the same screens in a window to try them: gradlew :ui-preview:tryIt
tasks.register<JavaExec>("tryIt") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass = "TryItKt"
    workingDir = rootDir
}
