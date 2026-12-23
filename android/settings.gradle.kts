pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Duovaaz"
include(":core", ":sender-cli", ":ui-preview", ":apk-sign")

// The app needs the Android SDK. The other modules can be built and tested without it.
val hasAndroidSdk = file("local.properties").exists() || System.getenv("ANDROID_HOME") != null
if (hasAndroidSdk) include(":app") else println("Android SDK not found: skipping :app")
