plugins {
    id("com.android.application")
}

android {
    namespace = "ru.chumakov.nutric"
    compileSdk {
        version = release(37)
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "ru.chumakov.nutric"
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
}
