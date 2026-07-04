// ─────────────────────────────────────────────────────────────────────────────
// settings.gradle.kts — Gradle project root settings
//
// This file is evaluated FIRST by Gradle, before any build.gradle.kts files.
// It defines:
//   1. pluginManagement   — where Gradle looks for build-system plugins
//   2. dependencyResolutionManagement — where modules look for libraries
//   3. The project name and the list of included sub-modules
// ─────────────────────────────────────────────────────────────────────────────

pluginManagement {
    repositories {
        // Google's Maven repository — AGP, Compose, AndroidX, KSP, etc.
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // Kotlin, Kotlin coroutines, Gradle plugins
        mavenCentral()
        // Community Gradle plugins (KSP lives here as well as in google())
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // FAIL_ON_PROJECT_REPOS: child modules must NOT declare their own repositories{}
    // blocks. All dependency sources are centralised here for reproducibility.
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)

    repositories {
        google()
        mavenCentral()
        // JitPack — used by host apps that consume groovecast-sdk via JitPack.
        // Also needed here so Android Studio can resolve any JitPack transitive deps
        // during local development.
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "GrooveCast"

// ── Sub-modules ───────────────────────────────────────────────────────────────
include(":groovecast-sdk")
include(":demo-app")
