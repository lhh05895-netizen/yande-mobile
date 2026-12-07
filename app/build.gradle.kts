import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // AGP 9's built-in Kotlin is disabled (see gradle.properties) because KSP is not
    // compatible with it, so the Kotlin Android plugin has to be applied explicitly.
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

/**
 * Release signing material, read from `local.properties`.
 *
 * The keystore lives outside the repository and the credentials never enter version
 * control: `local.properties` is gitignored, so a clone or CI checkout simply has no
 * signing config and still builds debug. A release build there fails loudly at signing
 * time, which is the correct outcome - there is no way to produce a legitimate release
 * without the key.
 */
val signingProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

val releaseStoreFile = signingProperties.getProperty("YANDE_STORE_FILE")
    ?.let { rootProject.file(it) }
    ?.takeIf { it.exists() }

android {
    namespace = "app.yandemobile.client"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.yandemobile.client"
        minSdk = 24
        targetSdk = 37
        // versionCode scheme: MMmmpp -> 1 = major 0, minor 1, patch 0.
        // Major bumps reserve 10000, so shipping 1.0.0 as 10000 leaves room for
        // 99 minor releases and 99 patches before the next major.
        //
        // Overridable from local.properties so a release build can bump without editing
        // tracked files. Android refuses to install an APK whose versionCode does not
        // exceed the installed one, so this must be incremented for every published
        // build; the in-app updater compares versionName, which is why both move together.
        // Current: 1.2.1. The patch bump carries two schema versions (8 -> 10: favourite
        // artists, artist style tags), so upgrading from 1.2.0 migrates the database in
        // place; every favourite, download and folder row survives untouched.
        versionCode = signingProperties.getProperty("YANDE_VERSION_CODE")?.toIntOrNull() ?: 10102
        versionName = signingProperties.getProperty("YANDE_VERSION_NAME") ?: "1.2.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        // Only registered when the keystore is present, so a machine without the key
        // still configures the project instead of failing at sync time.
        releaseStoreFile?.let { storeFile ->
            create("release") {
                this.storeFile = storeFile
                storePassword = signingProperties.getProperty("YANDE_STORE_PASSWORD")
                keyAlias = signingProperties.getProperty("YANDE_KEY_ALIAS")
                keyPassword = signingProperties.getProperty("YANDE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
            // Attach signing when it was configured above. Without it the build still
            // produces an APK, just unsigned - which the installer will reject, so the
            // absence is impossible to miss at release time.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    /**
     * Name the artifact after the app and its version.
     *
     * The default `app-release.apk` says nothing about which build it is, and the
     * updater's feed points at an exact filename, so a mismatch there is a silent 404.
     * Deriving the name from the same `versionName` the updater compares against removes
     * that whole class of mistake: the release asset, the `update.json` entry and the
     * installed version are guaranteed to agree.
     */
    applicationVariants.all {
        outputs.all {
            val output = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
            output.outputFileName = "yande-mobile-${versionName}.apk"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Keep Kotlin aligned with android.compileOptions.targetCompatibility (Java 11).
// Without this the Kotlin Android plugin defaults to the JDK's target and the build
// fails with "Inconsistent JVM-target compatibility".
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11
    }
}

// Room schema export location
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// MigrationTestHelper reads the exported schema JSON at runtime, so the schemas directory
// has to ship inside the instrumentation APK's assets. Without this the tests fail with
// "Cannot find the schema file in the assets folder" rather than with a real migration bug.
android {
    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

// Coil 3.6.3 depends on org.jetbrains.compose 1.12.0, which in turn depends on
// kotlin-stdlib 2.4.10. That metadata is newer than the Kotlin 2.2.10 compiler used
// here and fails with "Class 'kotlin.Unit' was compiled with an incompatible version
// of Kotlin". Force every Kotlin artifact back onto the compiler's own version.
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin") {
            useVersion(libs.versions.kotlin.get())
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // --- Yande.re client ---
    // Serialization
    implementation(libs.kotlinx.serialization.json)
    // Networking
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    // Image loading
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // Navigation
    implementation(libs.androidx.navigation.compose)
    // Lifecycle aware state collection
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Persistence
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    // OkHttp 5 uses SLF4J; without a provider it logs a warning on every request
    implementation(libs.slf4j.nop)

    testImplementation(libs.kotlinx.coroutines.test)

    // MigrationTestHelper opens the exported 5.json, applies MIGRATION_5_6, and validates
    // the result against 6.json. Runs on a device, so the shipped schema -- not a
    // hand-written approximation of it -- is what gets tested.
    androidTestImplementation(libs.androidx.room.testing)
}