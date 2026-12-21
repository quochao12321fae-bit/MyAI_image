pluginManagement {
  repositories {
    // Resolve Kotlin/Compose marker plugins from the Plugin Portal first.
    // Google and Maven Central remain available as fallbacks for Android and Kotlin plugins.
    gradlePluginPortal()
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "My AI"

include(":app")
