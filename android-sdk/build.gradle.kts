// ─────────────────────────────────────────────────────────────────────────────
// build.gradle.kts — ROOT build file
//
// Declares plugin VERSIONS only. `apply false` means the plugins are NOT
// applied to the root project itself — each sub-module opts in via its own
// plugins {} block without repeating the version.
//
// Version constraints:
//   AGP 8.3.2     → requires Gradle 8.4+
//   Kotlin 1.9.24 → pairs with Compose compiler extension 1.5.14
//                    (set in demo-app/build.gradle.kts composeOptions {})
//   KSP 1.9.24-1.0.20 is declared with its version directly in
//   groovecast-sdk/build.gradle.kts and does not need an entry here.
// ─────────────────────────────────────────────────────────────────────────────

plugins {
    // Android Application plugin — consumed by :demo-app
    id("com.android.application")      version "8.9.0" apply false

    // Android Library plugin — consumed by :groovecast-sdk
    id("com.android.library")          version "8.9.0" apply false

    // Kotlin Android plugin — consumed by both sub-modules
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
}
