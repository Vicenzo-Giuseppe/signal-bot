rootProject.name = "signal-bot"

pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
      }
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
}
