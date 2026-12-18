plugins {
    id("com.android.application")
}

// Flight Deck on Wear OS: three tiles (Up next, Ticket Rail) and a watch-face complication, fed by the phone.
android {
    namespace = "uk.tomlowndes.capture.wear"
    compileSdk = 37
    defaultConfig {
        applicationId = "uk.tomlowndes.capture.wear"
        // Wear OS 4 and later (Pixel Watch 5 runs Wear OS 6).
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = providers.gradleProperty("captureVersion").get()
    }
    // Same debug key as the phone app, so the Data Layer accepts the watch and phone together.
    signingConfigs {
        getByName("debug") {
            storeFile = file("../app/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/versions/**", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*") } }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.wear.tiles:tiles:1.4.0")
    implementation("androidx.wear.protolayout:protolayout:1.2.0")
    implementation("androidx.wear.watchface:watchface-complications-data-source-ktx:1.2.1")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("androidx.activity:activity:1.9.3")
}
