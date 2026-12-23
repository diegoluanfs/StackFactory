
plugins {
    id("com.google.firebase.crashlytics") version "3.0.8" apply false
    id("com.google.gms.google-services") version "4.6.0" apply false
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Authentication is mandatory. Fail configuration rather than ship an APK with no Firebase app.
check(file("google-services.json").isFile) {
    "Missing app/google-services.json. Restore the StackFactory Firebase configuration before building."
}
apply(plugin = "com.google.gms.google-services")
apply(plugin = "com.google.firebase.crashlytics")

android {
    namespace = "com.diegoluan.stackfactory"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.diegoluan.stackfactory"

        minSdk = 24
        targetSdk = 37

        // StackFactory 1.9.4. Confirm code 14 exceeds every previously used Play versionCode.
        versionCode = 14
        versionName = "1.9.4"

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isShrinkResources = true
            isMinifyEnabled = true
            // Mantemos a configuração já validada
            optimization {
                enable = false
            }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    implementation("com.google.firebase:firebase-crashlytics")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-auth")
    // Lumis Core: Firebase SDK versions are managed by the existing BoM.
    implementation("com.google.firebase:firebase-functions")
    implementation("com.google.firebase:firebase-appcheck")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    // Lumis cosmetics: Billing v8 product details and one-time offers.
    implementation("com.android.billingclient:billing:8.3.0")
    implementation("com.android.installreferrer:installreferrer:2.2")
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.zxing:core:3.5.4")
    // Login Google (Credential Manager) — versão estável compatível com Kotlin 2.2.
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // Firebase compatível com Kotlin 2.2
    implementation(platform("com.google.firebase:firebase-bom:34.19.0"))
    // Google Play Games Services v2 - leaderboard e conquistas
    implementation("com.google.android.gms:play-services-games-v2:22.1.0")

    // =========================================
    // JETPACK COMPOSE
    // =========================================

    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // =========================================
    // ANDROIDX
    // =========================================

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // =========================================
    // NOTIFICAÇÕES E TAREFAS AGENDADAS
    // =========================================

    implementation(
        "androidx.work:work-runtime-ktx:2.10.5"
    )

    // =========================================
    // GOOGLE ADMOB
    // =========================================

    implementation(
        "com.google.android.gms:play-services-ads:25.5.0"
    )

    // Consentimento e privacidade
    implementation(
        "com.google.android.ump:user-messaging-platform:4.0.0"
    )

    // =========================================
    // GOOGLE PLAY IN-APP UPDATES
    // =========================================

    implementation(
        "com.google.android.play:app-update:2.1.0"
    )

    implementation(
        "com.google.android.play:app-update-ktx:2.1.0"
    )

    // =========================================
    // CORREÇÃO ANDROIDX FRAGMENT
    // =========================================

    constraints {
        implementation("com.google.guava:guava:33.7.2-android") {
            because("Security fix for CVE-2026-102554")
        }

        implementation("androidx.fragment:fragment:1.9.1") {
            because(
                "Atualizar Fragment e corrigir aviso de SDK desatualizado da Google Play"
            )
        }
    }

    // =========================================
    // TESTES
    // =========================================

    testImplementation(libs.junit)

    androidTestImplementation(
        platform(libs.androidx.compose.bom)
    )

    androidTestImplementation(
        libs.androidx.compose.ui.test.junit4
    )

    androidTestImplementation(
        libs.androidx.espresso.core
    )

    androidTestImplementation(libs.androidx.junit)

    // =========================================
    // DEBUG E FERRAMENTAS
    // =========================================

    debugImplementation(
        libs.androidx.compose.ui.test.manifest
    )

    debugImplementation(
        libs.androidx.compose.ui.tooling
    )
}
