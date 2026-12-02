plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.anfaal.albumartwallpaper"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.anfaal.albumartwallpaper"
        minSdk = 24
        targetSdk = 34
        versionCode = (project.findProperty("vCode") as String?)?.toInt() ?: 1
        versionName = "1.0"
    }
    signingConfigs {
        create("fixed") {
            storeFile = file("coverwall.keystore")
            storePassword = "coverwall"
            keyAlias = "coverwall"
            keyPassword = "coverwall"
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("fixed")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
