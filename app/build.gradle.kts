buildscript {
    if (providers.gradleProperty("withPush").orNull == "true") {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            classpath("com.google.gms:google-services:4.6.0")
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
        versionCode = 10
        versionName = "0.5.1"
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
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    constraints {
        implementation("androidx.lifecycle:lifecycle-runtime:2.10.0") {
            because("Lifecycle 2.9.4 bundles lint checks incompatible with Android Gradle Plugin 9.5")
        }
    }
    // Compose 1.12+ requires compileSdk 37. Keep the UI family aligned on SDK 36.
    val composeVersion = "1.11.4"
    implementation("androidx.compose.ui:ui:$composeVersion")
    implementation("androidx.compose.foundation:foundation:$composeVersion")
    implementation("androidx.compose.runtime:runtime:$composeVersion")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    if (withPush) {
        add("pushImplementation", "com.google.firebase:firebase-messaging:26.0.3")
    }

    // Both DynamicAnimation and Play services stats bring in this old aggregate.
    // Only prune its unused broadcast library. Other direct consumers retain their own edges.
    components.withModule("androidx.legacy:legacy-support-core-utils") {
        if (id.version == "1.0.0") {
            allVariants {
                withDependencies {
                    removeAll { it.group == "androidx.localbroadcastmanager" && it.name == "localbroadcastmanager" }
                }
            }
        }
    }
}
