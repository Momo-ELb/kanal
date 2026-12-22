plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.protobuf)
}

android {
    namespace = "be.elbejjati.filezz.app"
    // Compose 1.13 (BOM 2026.12) et androidx.core 1.20 exigent de compiler contre l'API 37.1 au moins.
    // targetSdk reste 36 : le comportement à l'exécution ne change pas.
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "be.elbejjati.filezz.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Clé de debug stable (dans le dépôt) : les APK compilés par GitHub Actions
    // s'installent les uns par-dessus les autres sans désinstallation.
    // Clé de production : secrets GitHub décodés dans app/release.keystore (voir le workflow).
    val releaseKeystore = file(System.getenv("KANAL_KEYSTORE") ?: "release.keystore")
    val hasReleaseKey = releaseKeystore.exists() && System.getenv("KANAL_STORE_PASSWORD") != null
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            if (hasReleaseKey) {
                storeFile = releaseKeystore
                storePassword = System.getenv("KANAL_STORE_PASSWORD")
                keyAlias = System.getenv("KANAL_KEY_ALIAS") ?: "kanal"
                keyPassword = System.getenv("KANAL_KEY_PASSWORD") ?: System.getenv("KANAL_STORE_PASSWORD")
            } else {
                storeFile = file("debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            // Couverture des tests JVM (rapport XML lu par SonarQube).
            enableUnitTestCoverage = true
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            // Fichiers en double dans les jar d'Apache FtpServer, MINA SSHD et BouncyCastle.
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/LICENSE.md",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/NOTICE.md",
                "META-INF/INDEX.LIST",
                "META-INF/versions/**",
            )
        }
    }
    // Client Quick Share de test, partagé par les tests JVM et E2E.
    // (Kotlin intégré d'AGP 9 : les dossiers Kotlin supplémentaires se déclarent dans `kotlin`, pas `java`.)
    sourceSets {
        named("test") { kotlin.directories += "src/sharedTest/java" }
        named("androidTest") { kotlin.directories += "src/sharedTest/java" }
    }
    testOptions {
        // Tests JVM : les classes Android non simulées renvoient des valeurs par défaut au lieu de planter.
        unitTests.isReturnDefaultValues = true
        // Robolectric : manifeste fusionné, ressources et écrans réels dans les tests JVM.
        unitTests.isIncludeAndroidResources = true
        animationsDisabled = true
    }
    bundle {
        // La langue se choisit dans Filezz : Google Play doit livrer toutes les langues, pas seulement celle du téléphone.
        language.enableSplit = false
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

// Affiche chaque test dans les logs de la CI, avec la trace complète en cas d'échec.
tasks.withType<Test>().configureEach {
    // SSHD se charge par ServiceLoader : une seule copie pour les tests simples et ceux de Robolectric.
    systemProperty("org.robolectric.packagesToNotAcquire", "org.apache.sshd.")
    // Couverture : les classes chargées par Robolectric n'ont pas d'emplacement connu de JaCoCo.
    extensions.findByType<JacocoTaskExtension>()?.apply {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = false
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.video)
    // Serveurs embarqués : FTP (Apache FtpServer) et SFTP (Apache MINA SSHD).
    implementation(libs.ftpserver.core)
    implementation(libs.sshd.core)
    implementation(libs.sshd.sftp)
    implementation(libs.bouncycastle.prov)
    // Phase 2 : archives (ZIP chiffré, 7z, TAR.GZ, RAR) et partages SMB 2/3
    implementation(libs.zip4j)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.junrar)
    implementation(libs.jcifs.ng)
    // Phase 3 : dates de prise de vue (renommage en masse), lecteur audio et vidéo
    implementation(libs.androidx.exifinterface)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    // Lot 2 : clients FTP (Commons Net) et WebDAV (OkHttp), QR code de la page web (ZXing)
    implementation(libs.commons.net)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    // Lot 4 : réception Quick Share (protocole Nearby Share, fichiers .proto dans src/main/proto)
    implementation(libs.protobuf.javalite)
    // Coffre (empreinte) et sauvegarde automatique (tâches planifiées)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.work.runtime.ktx)
    // Soutenir Filezz : dons facultatifs (produits intégrés consommables tip_small, tip_medium, tip_large)
    implementation(libs.billing)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Tests d'intégration JVM (couche fichiers, serveurs FTP/SFTP avec de vrais clients)
    testImplementation(libs.junit)
    // Le vrai org.json (l'android.jar des tests JVM n'en a que des bouchons)
    testImplementation(libs.org.json)
    // Écrans Compose, préférences et manifeste fusionné sans émulateur
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    // Tests E2E sur émulateur (interface Compose + serveurs + clients FTP/SFTP)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.commons.net)
}

// Quick Share : classes Java « lite » générées depuis src/main/proto (protoc téléchargé par Gradle).
protobuf {
    protoc { artifact = libs.protoc.get().toString() }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") { option("lite") }
            }
        }
    }
}
