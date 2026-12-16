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
        testInstrumentationRunner = "ru.chumakov.nutric.NutricChecks"
        versionCode = 2
        versionName = "1.1"
    }
}
