plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ua.zvasl.powerschedulewidget"
    compileSdk = 35

    // 0.8.16: restore the bounded two-row ListView; remove the overlapping StackView experiment.
    // 0.9.6: notification tap opens a confirmation dialog; settings include a test notification.
    // 0.9.7: clarify the notification and dialog text so users know to find the widget.
    // 0.9.8: scale the status badge together with the status text.
    // 0.9.10: show the app version at the bottom of settings with extra navigation space.
    // 0.9.11: add an independent scale control for the status icon.
    // 0.9.12: move the single Save and Update button to immediately above the app version.
    // Build trigger: independent status icon scaling control.
    defaultConfig {
        applicationId = "ua.zvasl.powerschedulewidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 74
        versionName = "0.9.12"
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

dependencies { implementation("androidx.work:work-runtime-ktx:2.10.1") }
