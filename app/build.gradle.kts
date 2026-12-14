import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Read API key from local.properties (gitignored)
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) load(file.inputStream())
}

android {
    namespace = "com.aura.mvp"
    compileSdk = 35

    defaultConfig {
        // AURA Pay es una app distinta de AURA (com.aura.mvp, otro repo). Nunca compartir id:
        // instalar este proyecto reemplazaria a la AURA original en el telefono.
        applicationId = "com.aura.mvp.pay"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Provider/model overrides allow comparing results without editing Kotlin code.
        mapOf(
            "LLM_PRIMARY_PROVIDER" to "groq",
            "GROQ_MODELS" to "openai/gpt-oss-120b,openai/gpt-oss-20b,qwen/qwen3.8-27b",
            "GEMINI_MODELS" to "gemini-3.5-flash-lite,gemini-3.1-flash-lite"
        ).forEach { (name, default) ->
            val value = localProperties.getProperty(name, default).replace("\\", "\\\\").replace("\"", "\\\"")
            buildConfigField("String", name, "\"$value\"")
        }

        // Expose API key as BuildConfig.GEMINI_API_KEY
        buildConfigField(
            "String",
            "GEMINI_API_KEY",
            "\"${localProperties.getProperty("GEMINI_API_KEY", "")}\""
        )
        // Backend de pagos (server/). En local.properties: pay.baseUrl=https://...
        buildConfigField(
            "String",
            "PAY_BASE_URL",
            "\"${localProperties.getProperty("pay.baseUrl", "http://10.0.2.2:8000")}\""
        )
        buildConfigField(
            "String",
            "GROQ_API_KEY",
            "\"${localProperties.getProperty("GROQ_API_KEY", "")}\""
        )
    }

    buildTypes {
        release {
            // El modelo local solo corre en teléfonos arm64; reduce el APK de producción.
            ndk { abiFilters += "arm64-v8a" }
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/DEPENDENCIES"
        }
        // El runtime LiteRT-LM trae libs nativas; se conservan tal cual (igual que en spike-gemma).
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
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.timber)
    implementation(libs.zxing.core)
    implementation(libs.litertlm.android)
    implementation(libs.play.services.code.scanner)

    testImplementation(libs.junit5.api)
    testRuntimeOnly(libs.junit5.engine)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
    testImplementation(libs.okhttp.mockwebserver)
    testRuntimeOnly(libs.junit.platform.launcher)

    debugImplementation(libs.androidx.ui.tooling)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}
