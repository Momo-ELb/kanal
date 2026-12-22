// Top-level build file.
// AGP 9 : Kotlin est intégré au plugin Android (plus de org.jetbrains.kotlin.android) ; la version du
// Kotlin Gradle plugin vient du plugin Compose déclaré ici (même numéro que le compilateur Kotlin).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.protobuf) apply false
    alias(libs.plugins.sonarqube)
}

// SonarQube (.github/workflows/sonarqube.yml) : qualité, bugs, vulnérabilités et couverture des tests JVM.
// Adresse et jeton viennent de l'environnement (SONAR_HOST_URL, SONAR_TOKEN) ; sans eux, rien ne tourne.
sonar {
    properties {
        property("sonar.projectKey", "filezz")
        property("sonar.projectName", "Filezz")
        property("sonar.sourceEncoding", "UTF-8")
    }
}
project(":app") {
    sonar {
        setAndroidVariant("debug")
        properties {
            property("sonar.coverage.jacoco.xmlReportPaths", "build/reports/coverage/test/debug/report.xml")
            property("sonar.androidLint.reportPaths", "build/reports/lint-results-debug.xml")
            // Les écrans Compose sont couverts par les tests E2E sur émulateur, que JaCoCo ne mesure pas ici.
            property("sonar.coverage.exclusions", "src/main/java/be/elbejjati/filezz/app/ui/**,src/androidTest/**,src/main/resources/**")
        }
    }
}
