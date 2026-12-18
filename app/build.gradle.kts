plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ua.zvasl.powerschedulewidget"
    compileSdk = 35

    // 0.8.16: restore the bounded two-row ListView; remove the overlapping StackView experiment.
    defaultConfig {
        applicationId = "ua.zvasl.powerschedulewidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 58
        versionName = "0.8.23"
    }

    signingConfigs {
        create("stable") {
            storeFile = file("signing/release.jks")
            storePassword = System.getenv("SIGNING_STORE_PASSWORD")
            keyAlias = System.getenv("SIGNING_KEY_ALIAS")
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("stable")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {\n    implementation("androidx.work:work-runtime-ktx:2.10.1")\n    implementation("androidx.core:core-remoteviews:1.0.0")\n}
