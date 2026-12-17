plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Il numero di build arriva da GitHub Actions; in locale vale 1.
val runNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "io.github.evora.welfareveneto"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.evora.welfareveneto"
        minSdk = 26
        targetSdk = 35
        versionCode = runNumber
        versionName = "1.0.$runNumber"
    }

    // La chiave privata arriva dai secrets di GitHub (mai nel repository).
    // Senza secrets (es. in un fork) l'APK viene firmata con la chiave di debug.
    val ksPath = System.getenv("SIGNING_KEYSTORE_PATH")
    val hasPrivateKey = !ksPath.isNullOrBlank()

    signingConfigs {
        if (hasPrivateKey) {
            create("release") {
                storeFile = file(ksPath!!)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasPrivateKey) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.webkit:webkit:1.12.1")
    // Lettura del codice OTP via SMS solo col consenso esplicito dell'utente (nessun permesso SMS)
    implementation("com.google.android.gms:play-services-auth-api-phone:18.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
