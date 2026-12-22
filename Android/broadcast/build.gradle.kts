/*
 * Broadcasts a fake drone's Remote ID over Bluetooth and Wi-Fi Aware. Used by the test
 * transmitter app, and later by the receiver's debug drawer. minSdk 23 so the receiver can use
 * it; the broadcasting itself needs Android 8 and is marked @RequiresApi(26).
 */
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "org.opendroneid.broadcast"
    compileSdk = 37

    defaultConfig {
        minSdk = 23
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.annotation)
    implementation(libs.kotlin.logging)
    implementation(libs.slf4j.api)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
