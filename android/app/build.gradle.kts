import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing uses a key that the owner keeps outside the repository.
val signing = Properties().apply {
    val file = rootDir.resolve("signing.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "io.github.hamzax82ik.pocketmic"
    // The current Compose libraries need 37.1. This only affects compiling, not which phones work.
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        // Android knows the app by this ID. It keeps the project's first name, so that an update
        // stays an update. It can never change after the first public release.
        applicationId = "io.github.hamzax82ik.pocketmic"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        // GitHub adds the commit, like .NET does it for the Windows program: "0.1.0+ab12cd3". Then
        // the phone and tests/tools/candidate.mjs can tell two test builds apart.
        versionName = "0.1.0" + providers.gradleProperty("commit").map { "+${it.take(7)}" }.getOrElse("")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // One needs a denied permission, one an older version, the others change the PIN. The build job runs them separately.
        testInstrumentationRunnerArguments["notClass"] =
            listOf("KeptPairingTest", "NotificationsOffTest", "NotificationCardTest", "LockPageTest", "LockPageWithoutNotificationsTest").joinToString(",") { "io.github.hamzax82ik.pocketmic.$it" }
    }

    signingConfigs {
        if (signing.containsKey("storeFile")) {
            create("release") {
                storeFile = file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    sourceSets.getByName("androidTest").kotlin.directories.add("../core/src/testShared/kotlin")

    lint {
        warningsAsErrors = false
        abortOnError = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.android)
    implementation(libs.zxing.embedded)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.test.core)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.rules)
}
