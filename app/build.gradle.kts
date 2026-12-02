// AGP 9 compiles Kotlin sources itself (built-in Kotlin), so no Kotlin plugin is applied.
plugins {
    id("com.android.application")
}

android {
    namespace = "com.karamatsu.shinju"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.karamatsu.shinju"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
