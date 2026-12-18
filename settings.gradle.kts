// CodeAssist Wireless Install: installs CodeAssist's Runs over this phone's own Wireless debugging or Shizuku.
// The APK file names come from this, which the release workflow expects.
rootProject.name = "codeassist-wireless-install"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        google()
    }
}

include(":adb-client", ":app")
