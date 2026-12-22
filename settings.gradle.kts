pluginManagement {
  resolutionStrategy {
    eachPlugin {
      // Resolve the Kotlin Compose compiler implementation directly from Maven Central.
      // This avoids relying on the Gradle Plugin Portal marker lookup during CI.
      if (requested.id.id == "org.jetbrains.kotlin.plugin.compose") {
        useModule("org.jetbrains.kotlin:compose-compiler-gradle-plugin:${requested.version}")
      }
    }
  }
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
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

rootProject.name = "My AI"

include(":app")
