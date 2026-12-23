plugins { id("com.android.application") }
android {
    namespace = "app.duxludi.thortest"
    compileSdk = 37
    // Same key for every build, so updates install over the old version.
    val key = file(System.getenv("DUXLUDI_KEYSTORE") ?: "none")
    if (key.exists()) signingConfigs.getByName("debug") {
        storeFile = key
        storePassword = System.getenv("DUXLUDI_KEYSTORE_PASSWORD")
        keyAlias = "duxludi"
        keyPassword = System.getenv("DUXLUDI_KEYSTORE_PASSWORD")
    }
    defaultConfig {
        applicationId = "app.duxludi.thortest"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
}
