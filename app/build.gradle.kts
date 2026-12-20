buildscript {
    if (providers.gradleProperty("withPush").orNull == "true") {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            classpath("com.google.gms:google-services:4.4.3")
        }
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val withPush = providers.gradleProperty("withPush").orNull == "true"
if (withPush) {
    check(file("src/push/google-services.json").isFile) {
        "Place the Firebase Android client configuration at app/src/push/google-services.json."
    }
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.shin1gamix.shinijralerts"
    compileSdk = 36
    defaultConfig {
        applicationId = providers.gradleProperty("alertsApplicationId")
            .getOrElse("io.github.shin1gamix.shinijralerts")
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "0.3.3"
    }
    flavorDimensions += "delivery"
    productFlavors {
        create(if (withPush) "push" else "local") {
            dimension = "delivery"
        }
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.8.2")
    implementation("androidx.compose.foundation:foundation:1.8.2")
    implementation("androidx.compose.runtime:runtime:1.8.2")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    if (withPush) {
        add("pushImplementation", "com.google.firebase:firebase-messaging:24.1.2")
    }
}
