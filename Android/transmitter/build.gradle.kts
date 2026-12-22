/*
 * Test transmitter: broadcasts a fake drone's Remote ID over Bluetooth and Wi-Fi Aware (with the
 * :broadcast module), to test the receiver app from a second phone. Its own package, so it installs next to any OpenDroneID receiver build.
 */
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "org.opendroneid.transmitter"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.opendroneid.transmitter"
        // Advertising sets (and the LE Coded PHY) need Android 8.
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":broadcast"))
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlin.logging)
    implementation(libs.slf4j.api)
    implementation(libs.logback.android)

}
