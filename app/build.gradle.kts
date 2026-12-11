plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.lingolens.overlay"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.lingolens.overlay"
        // Supports Samsung One UI 5 (Android 13 / API 33) through One UI 9 (Android 17 / API 37)
        // and the 3 newest Android versions: Android 15 (35), Android 16 (36), Android 17 (37).
        minSdk = 33
        targetSdk = 37
        versionCode = 3
        versionName = "1.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val releaseStoreFile = rootProject.file("signing/lingolens-release.jks")
    val releaseStorePassword = System.getenv("LINGOLENS_STORE_PASSWORD") ?: "lingolens-release-2026"
    val releaseKeyAlias = System.getenv("LINGOLENS_KEY_ALIAS") ?: "lingolens"
    val releaseKeyPassword = System.getenv("LINGOLENS_KEY_PASSWORD") ?: "lingolens-release-2026"

    signingConfigs {
        if (releaseStoreFile.exists()) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                // 64-bit ARM (all modern Samsung Galaxy S25 Ultra / One UI 5–9 & Android 13–17 phones).
                // Keeps bundled 5-script offline OCR + Language ID + Neural Translate APK compact (~48 MB).
                abiFilters += listOf("arm64-v8a")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (releaseStoreFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        // Required for 16 KB memory page-size compatibility on Android 15, 16, and 17 devices.
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.window)
    implementation(libs.google.material)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)

    // Bundled 16 KB-aligned ML Kit Text Recognition v2 (Latin, Chinese, Japanese, Korean, Devanagari)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.mlkit.text.recognition.japanese)
    implementation(libs.mlkit.text.recognition.korean)
    implementation(libs.mlkit.text.recognition.devanagari)
    implementation(libs.mlkit.language.id)

    // 16 KB-aligned Tesseract 5.5.1 offline OCR (Persian/Farsi, Arabic, Urdu, Thai, Cyrillic, Greek, Hebrew, Indic, Georgian)
    implementation(libs.tesseract4android)

    // On-device offline neural translation (59 languages including major Asian & global languages)
    implementation(libs.mlkit.translate)

    testImplementation(libs.junit)
}
