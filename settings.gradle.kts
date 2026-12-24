pluginManagement {
  repositories {
    // Google hosts Android Gradle Plugin, Google Services and Maps Secrets markers.
    google()
    // KSP and other third-party plugin markers are available from Central/Plugin Portal.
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
    // Use Google's hosted Central mirror first to reduce direct Central throttling in CI.
    maven {
      name = "GoogleHostedMavenCentralMirror"
      url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
    }
    mavenCentral()
  }
}

rootProject.name = "My AI"

include(":app")
