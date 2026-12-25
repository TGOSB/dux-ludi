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
        versionCode = 12
        versionName = "0.10.0"
        // Every two-screen handheld is arm64. -Puniversal makes the bigger file for older devices, Chromebooks and emulators.
        ndk { abiFilters += if (project.hasProperty("universal")) listOf("arm64-v8a", "armeabi-v7a", "x86_64") else listOf("arm64-v8a") }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } } // Compressed, so the download is half the size.
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    implementation("me.zhanghai.android.libarchive:library:1.1.7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
