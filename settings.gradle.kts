pluginManagement {
  repositories {
    // Android Gradle Plugin markers and implementations are hosted by Google Maven.
    // Keep Plugin Portal and Maven Central as fallbacks for Kotlin and third-party plugins.
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("androidx.*")
        includeGroupByRegex("com\\.google\\.android\\.libraries\\.mapsplatform.*")
      }
    }
    // KSP plugin marker is published on Maven Central. Use the same Google-hosted
    // Central mirror as dependency resolution to avoid intermittent Central throttling
    // on GitHub-hosted runners during plugin marker lookup.
    maven {
      name = "GoogleHostedMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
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

rootProject.name = "My AI"

include(":app")
