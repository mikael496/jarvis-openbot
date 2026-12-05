plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.jarvis.openbot"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jarvis.asistente"
        minSdk = 26
        targetSdk = 34
        // Cada compilación de GitHub sube el número, para que siempre instale encima.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0) + 100
        versionName = "0.2.0"
    }

    // Llave fija (en el repo, decidido por el dueño) para que cada APK nuevo se instale encima del anterior.
    signingConfigs {
        create("jarvis") {
            storeFile = file("jarvis.jks")
            storePassword = "jarvis-openbot"
            keyAlias = "jarvis"
            keyPassword = "jarvis-openbot"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("jarvis")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("jarvis")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // Reconocimiento de voz offline para el "wake word" con los nombres de tus agentes
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
}
