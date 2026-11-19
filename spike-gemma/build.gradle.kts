plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Spike de la Fase 0: mide Gemma 4 en el telefono. Es una app independiente de :app.
android {
    namespace = "com.aura.spike.gemma"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aura.spike.gemma"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1-spike"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
        // litertlm-android 0.19.1 y sus dependencias (kotlin-stdlib/reflect 2.4.0) traen metadatos Kotlin 2.4,
        // mas nuevos que el compilador 2.0.21 del proyecto. Solo usamos clases simples de su API, asi que se
        // omite la comprobacion de version en ESTE modulo en vez de subir Kotlin globalmente.
        freeCompilerArgs += "-Xskip-metadata-version-check"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/DEPENDENCIES"
        }
        // El runtime trae libs nativas; se conservan tal cual.
        jniLibs.useLegacyPackaging = true
    }
    testOptions {
        unitTests.all { it.useJUnitPlatform() }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Runtime oficial de Google para Gemma 4 en Android (Google Maven).
    implementation(libs.litertlm.android)

    testImplementation(libs.junit5.api)
    testRuntimeOnly(libs.junit5.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}
