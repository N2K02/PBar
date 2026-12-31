plugins { id("com.android.application") }
android {
    namespace = "com.n2k02.pbar.nativeverify"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.n2k02.pbar.nativeverify"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
