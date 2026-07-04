// ─────────────────────────────────────────────────────────────────────────────
// GrooveCast SDK — build.gradle.kts
//
// This module builds an Android Library (.aar) that is published via JitPack.
// Dependency philosophy: keep the footprint minimal. Every dependency here
// becomes a transitive dependency for every host app that uses the SDK.
// ─────────────────────────────────────────────────────────────────────────────

// ── Dependency version pins ───────────────────────────────────────────────────
// Pinned to specific patch versions so JitPack builds are fully reproducible.
private val media3Version        = "1.3.1"   // ExoPlayer successor (AndroidX Media3)
private val roomVersion          = "2.6.1"   // SQLite ORM — offline heartbeat cache
private val retrofitVersion      = "2.11.0"  // Type-safe HTTP client for batch ingest
private val okhttpVersion        = "4.12.0"  // OkHttp (Retrofit transport + interceptors)
private val workManagerVersion   = "2.9.0"   // Deferred background sync
private val coroutinesVersion    = "1.8.0"   // Kotlin Coroutines + Flow
private val startupVersion       = "1.1.1"   // androidx.startup — silent auto-init
private val gsonVersion          = "2.10.1"  // JSON serialization (Retrofit converter)
private val coreKtxVersion       = "1.13.1"  // Kotlin extension functions for Android APIs

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    // KSP (Kotlin Symbol Processing) is required by Room for annotation processing.
    // If the root build.gradle.kts already declares KSP, remove the version suffix.
    id("com.google.devtools.ksp") version "1.9.24-1.0.20"
    // maven-publish is required to produce the artifact consumed by JitPack.
    id("maven-publish")
}

// ── Android library configuration ─────────────────────────────────────────────
android {
    namespace  = "com.groovecast.sdk"
    compileSdk = 34

    defaultConfig {
        minSdk = 21 // Minimum required by Media3 / ExoPlayer

        // Expose immutable constants that host apps and internal code can read at
        // runtime without shipping an extra metadata file.
        buildConfigField("String", "SDK_VERSION", "\"1.0.0\"")
        buildConfigField("String", "SDK_NAME",    "\"GrooveCast\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // consumer-rules.pro ships inside the .aar and is automatically applied by
        // every host app's ProGuard/R8 pass — no manual rule copying required.
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            // The SDK itself is not minified; host apps decide their own shrinking
            // rules. Keeping isMinifyEnabled = false avoids stripping symbols that
            // host apps may call via reflection.
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        // Required for BuildConfig.SDK_VERSION / BuildConfig.SDK_NAME above.
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
        freeCompilerArgs = freeCompilerArgs + listOf(
            // Strict explicit API mode: every public declaration must carry an
            // explicit visibility modifier. This keeps the SDK surface intentional
            // and prevents accidental exposure of internal types.
            "-Xexplicit-api=strict"
        )
    }

    // Tell AGP to expose a "release" variant for the maven-publish block below.
    // withSourcesJar() and withJavadocJar() produce the companion artifacts that
    // IDEs use to show inline documentation.
    publishing {
        singleVariant("release") {
            withSourcesJar()
            withJavadocJar()
        }
    }

    sourceSets {
        // Make Room-exported schema files available as test assets so migration
        // tests can validate schema history in CI.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

// ── Room KSP options ──────────────────────────────────────────────────────────
// Must live outside the android{} block when using the KSP Gradle plugin.
ksp {
    // Export the Room schema JSON to a versioned directory so schema migrations
    // can be audited in git history and verified in androidTest.
    arg("room.schemaLocation",    "$projectDir/schemas")
    // Incremental annotation processing — speeds up partial recompilation.
    arg("room.incremental",       "true")
    // Rewrites queries to use SQL column aliases instead of wildcard projections,
    // which avoids ambiguous column name issues in complex JOIN queries.
    arg("room.expandProjection",  "true")
}

// ── Dependencies ──────────────────────────────────────────────────────────────
dependencies {

    // ── Media3 / ExoPlayer ──────────────────────────────────────────────────
    // media3-exoplayer: core adaptive streaming playback engine.
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    // media3-session: MediaSession / MediaController wiring that enables
    // background playback, lock-screen controls, and Bluetooth headset events.
    implementation("androidx.media3:media3-session:$media3Version")
    // media3-ui: PlayerView and related UI widgets.
    // Included so host apps don't need a separate dependency for basic UI.
    implementation("androidx.media3:media3-ui:$media3Version")

    // ── Room (offline heartbeat cache) ───────────────────────────────────────
    implementation("androidx.room:room-runtime:$roomVersion")
    // room-ktx adds suspend and Flow DAO extension functions.
    implementation("androidx.room:room-ktx:$roomVersion")
    // KSP annotation processor — generates DAO implementations at compile time.
    ksp("androidx.room:room-compiler:$roomVersion")

    // ── Retrofit + OkHttp (batch ingest networking) ──────────────────────────
    implementation("com.squareup.retrofit2:retrofit:$retrofitVersion")
    // Gson converter bridges Retrofit's response bodies to our data models.
    implementation("com.squareup.retrofit2:converter-gson:$retrofitVersion")
    implementation("com.squareup.okhttp3:okhttp:$okhttpVersion")
    // HttpLoggingInterceptor is used by ApiKeyInterceptor and LoggingInterceptor.
    implementation("com.squareup.okhttp3:logging-interceptor:$okhttpVersion")

    // ── WorkManager (offline sync) ───────────────────────────────────────────
    // work-runtime-ktx adds Coroutine-based CoroutineWorker support.
    implementation("androidx.work:work-runtime-ktx:$workManagerVersion")

    // ── Kotlin Coroutines ────────────────────────────────────────────────────
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutinesVersion")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:$coroutinesVersion")

    // ── App Startup (silent auto-initialization) ─────────────────────────────
    // Allows GrooveCastInitializer to run automatically via ContentProvider
    // without requiring the host app to call an init() method manually.
    implementation("androidx.startup:startup-runtime:$startupVersion")

    // ── Gson (standalone, for Room TypeConverters and internal serialization) ─
    implementation("com.google.code.gson:gson:$gsonVersion")

    // ── Core Android KTX ────────────────────────────────────────────────────
    implementation("androidx.core:core-ktx:$coreKtxVersion")

    // ── Unit tests ───────────────────────────────────────────────────────────
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$coroutinesVersion")
    testImplementation("io.mockk:mockk:1.13.10")

    // ── Android instrumented tests ───────────────────────────────────────────
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    // room-testing provides MigrationTestHelper for verifying schema upgrades.
    androidTestImplementation("androidx.room:room-testing:$roomVersion")
    androidTestImplementation("androidx.work:work-testing:$workManagerVersion")
}

// ── Maven Publish — JitPack artifact ─────────────────────────────────────────
// JitPack builds the :groovecast-sdk:publishReleasePublicationToMavenLocal task
// and serves the produced .aar to consumers via:
//
//   repositories { maven { url = "https://jitpack.io" } }
//   implementation("com.github.GrooveCast:GrooveCast-SDK:TAG")
//
// The afterEvaluate wrapper is required because the Android "release" component
// is not created until AGP's evaluation phase completes.
afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                // Attach the compiled .aar, sources, and javadoc jars.
                from(components["release"])

                // JitPack overrides groupId at serve-time using the GitHub org/user,
                // but setting it here ensures correct local Maven installs.
                groupId    = "com.github.GrooveCast"
                artifactId = "groovecast-sdk"
                version    = "1.0.0"

                pom {
                    name.set("GrooveCast SDK")
                    description.set(
                        "End-to-end Android SDK for audio playback (ExoPlayer/Media3) " +
                        "and real-time listening analytics with offline batching support."
                    )
                    url.set("https://github.com/GrooveCast/GrooveCast-SDK")

                    licenses {
                        license {
                            name.set("The Apache License, Version 2.0")
                            url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                        }
                    }

                    developers {
                        developer {
                            id.set("groovecast")
                            name.set("GrooveCast SDK Team")
                        }
                    }

                    scm {
                        connection.set("scm:git:git://github.com/GrooveCast/GrooveCast-SDK.git")
                        developerConnection.set("scm:git:ssh://github.com/GrooveCast/GrooveCast-SDK.git")
                        url.set("https://github.com/GrooveCast/GrooveCast-SDK")
                    }
                }
            }
        }
    }
}
