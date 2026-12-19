// Top-level build file.
// AGP 9 : Kotlin est intégré au plugin Android (plus de org.jetbrains.kotlin.android) ; la version du
// Kotlin Gradle plugin vient du plugin Compose déclaré ici (même numéro que le compilateur Kotlin).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.protobuf) apply false
}
