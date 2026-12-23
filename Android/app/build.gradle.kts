/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val versionMajor = 3
val versionMinor = 7
val versionPatch = 0
val appVersionName = "$versionMajor.$versionMinor.$versionPatch"
val debugVersionSuffix = ".debug"

// Set org.gradle.project.map in gradle.properties to "google_map" or "osm".
val useGoogleMaps = providers.gradleProperty("org.gradle.project.map").orNull == "google_map"

// Set MAPS_API_KEY in ~/.gradle/gradle.properties, outside the repo, so it is never committed.
val mapsApiKey = if (useGoogleMaps) providers.gradleProperty("MAPS_API_KEY").orNull.orEmpty() else ""
if (useGoogleMaps && mapsApiKey.isEmpty()) logger.warn("app: MAPS_API_KEY isn't set in ~/.gradle/gradle.properties, so the Google map shows no tiles.")

android {
    namespace = "org.opendroneid.android"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.opendroneid.android"
        minSdk = 24
        targetSdk = 37
        versionCode = versionMajor * 10000 + versionMinor * 100 + versionPatch
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("boolean", "USE_GOOGLE_MAPS", useGoogleMaps.toString())
        manifestPlaceholders["mapsApiKey"] = mapsApiKey
    }

    buildTypes {
        debug {
            versionNameSuffix = debugVersionSuffix
            resValue("string", "app_version", appVersionName + debugVersionSuffix)
        }
        release {
            resValue("string", "app_version", appVersionName)
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
        resValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:deprecation")
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))

    // UI
    implementation(libs.androidx.preference)

    // Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.runtime.tracing)
    debugImplementation(libs.tracing.perfetto.binary)

    // Lifecycle
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Logging: kotlin-logging at the call sites, logback-android as the SLF4J provider.
    implementation(libs.kotlin.logging)
    implementation(libs.slf4j.api)
    implementation(libs.logback.android)

    // Maps & Location
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
    implementation(libs.osmdroid.android)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // The test transmitter's encoder, to check that what it sends is what the receiver reads.
    testImplementation(project(":broadcast"))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
}
