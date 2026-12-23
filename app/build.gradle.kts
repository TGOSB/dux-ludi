plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.duxludi"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    // Same key for every build, so updates install over the old version.
    val key = file(System.getenv("DUXLUDI_KEYSTORE") ?: "none")
    if (key.exists()) signingConfigs.getByName("debug") {
        storeFile = key
        storePassword = System.getenv("DUXLUDI_KEYSTORE_PASSWORD")
        keyAlias = "duxludi"
        keyPassword = System.getenv("DUXLUDI_KEYSTORE_PASSWORD")
    }
    defaultConfig {
        applicationId = "app.duxludi"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.17.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
