import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    // The simulated laptop is also used by the app's tests on a device.
    sourceSets.named("test") { kotlin.srcDir("src/testShared/kotlin") }
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    api(libs.serialization.json)
    testImplementation(libs.junit)
}

tasks.test {
    systemProperty("fixtures", rootDir.resolve("../protocol/fixtures/frames.json").path)
    inputs.file(rootDir.resolve("../protocol/fixtures/frames.json"))
    maxParallelForks = 4
}
