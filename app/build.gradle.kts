import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.kai.harness"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.kai.harness"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0"
        vectorDrawables { useSupportLibrary = true }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        // Secrets live in the untracked root keystore.properties (or the
        // KAI_KEYSTORE_PASSWORD / KAI_KEY_PASSWORD env vars), never in this file.
        val keystoreProps = Properties().apply {
            val f = rootProject.file("keystore.properties")
            if (f.exists()) f.inputStream().use { load(it) }
        }
        val storePassword = keystoreProps.getProperty("storePassword")
            ?: System.getenv("KAI_KEYSTORE_PASSWORD")
            ?: error("Missing signing password: create keystore.properties (see keystore.properties.example) or set KAI_KEYSTORE_PASSWORD")
        create("release") {
            // Stable personal key: keep keystore/kai-release.jks for every future update,
            // otherwise Android treats the APK as a different app and wipes its data.
            storeFile = rootProject.file("keystore/kai-release.jks")
            this.storePassword = storePassword
            keyAlias = keystoreProps.getProperty("keyAlias") ?: "kai"
            keyPassword = keystoreProps.getProperty("keyPassword")
                ?: System.getenv("KAI_KEY_PASSWORD")
                ?: storePassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
