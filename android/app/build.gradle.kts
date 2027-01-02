plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "it.franco.garmincoach"
    compileSdk = 36

    defaultConfig {
        applicationId = "it.franco.garmincoach"
        minSdk = 28
        targetSdk = 35
        versionCode = 23
        versionName = "1.5.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val googleWebClientId = (System.getenv("GOOGLE_WEB_CLIENT_ID") ?: "").replace("\"", "")
        val appSyncSecret = (System.getenv("APP_SYNC_SECRET") ?: "").replace("\"", "")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        buildConfigField("String", "APP_SYNC_SECRET", "\"$appSyncSecret\"")
    }

    signingConfigs {
        create("release") {
            val keystoreFile = file("keystore/release-key.jks")
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "garmin_coach_release_2026"
                keyAlias = System.getenv("KEY_ALIAS") ?: "appkey"
                keyPassword = System.getenv("KEY_PASSWORD") ?: "garmin_coach_release_2026"
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    // Blur glass Apple/Revolut (Haze)
    implementation("dev.chrisbanes.haze:haze:1.3.1")

    // WorkManager per sync mattutino alle 06:00
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // Health Connect (sola lettura opzionale + background Android 15/16)
    implementation("androidx.health.connect:connect-client:1.1.0")

    // Google Play Services Identity AuthorizationClient (OAuth2 drive.file)
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // Networking e sicurezza locale
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("io.coil-kt:coil-compose:2.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
