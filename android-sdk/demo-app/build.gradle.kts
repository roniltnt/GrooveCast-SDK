// ─────────────────────────────────────────────────────────────────────────────
// demo-app/build.gradle.kts
//
// Standalone Android application that exercises the GrooveCast SDK locally.
// Consumes the SDK as a project-module dependency so the demo always runs
// against the latest source without a JitPack publish step.
// ─────────────────────────────────────────────────────────────────────────────

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace  = "com.groovecast.demo"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.groovecast.demo"
        minSdk        = 24
        targetSdk     = 34
        versionCode   = 1
        versionName   = "1.0.0"
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        // Compose compiler 1.5.14 is the correct pairing for Kotlin 1.9.24
        // (declared in the root build.gradle.kts via the Kotlin Android plugin).
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {

    // ── GrooveCast SDK ────────────────────────────────────────────────────────
    // Local project dependency — always uses the current source of :groovecast-sdk
    // so the demo stays in sync without a separate publish/install step.
    implementation(project(":groovecast-sdk"))

    // ── Jetpack Compose BOM ───────────────────────────────────────────────────
    // Pins all androidx.compose.* artifact versions in one place.
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Extended icon set — PlayArrow, Pause, SkipNext, SkipPrevious, MusicNote …
    implementation("androidx.compose.material:material-icons-extended")

    // ── Material Components ───────────────────────────────────────────────────
    // Provides the XML theme style "Theme.Material3.DayNight.NoActionBar"
    // referenced in AndroidManifest.xml. Required for proper window chrome
    // (status bar, navigation bar) styling before Compose takes over.
    implementation("com.google.android.material:material:1.12.0")

    // ── Activity + ViewModel Compose integration ──────────────────────────────
    implementation("androidx.activity:activity-compose:1.9.0")
    // viewModel() factory composable
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    // collectAsStateWithLifecycle() — lifecycle-aware StateFlow collection
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")

    // ── Core Android KTX ─────────────────────────────────────────────────────
    implementation("androidx.core:core-ktx:1.13.1")

    // ── Compose debug tooling (layout inspector, previews) ───────────────────
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
