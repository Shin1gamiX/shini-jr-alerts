plugins {
    id("com.android.application") version "9.1.1" apply false
    // AGP 9.1 supplies Kotlin 2.2.10. Match its Compose compiler plugin.
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}
