pluginManagement {
  repositories {
    // Android Gradle Plugin markers and implementations are hosted by Google Maven.
    // Keep Plugin Portal and Maven Central as fallbacks for Kotlin and third-party plugins.
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    gradlePluginPortal()
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    // Maven Central occasionally rate-limits GitHub-hosted CI runners (HTTP 429).
    // Use Google's hosted Central mirror first, while retaining Central as fallback.
    maven {
      name = "GoogleHostedMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
  }
}

rootProject.name = "ABYSS"

include(":app")
