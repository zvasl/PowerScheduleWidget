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
    // 0.9.13: rebuild from the 0.9.11 baseline with the single save/update button moved above the version.
    // 0.9.14: distinguish a missing PowerOn schedule from a published schedule with no planned outages today; reuse the no-outages message scale.
    defaultConfig {
        applicationId = "ua.zvasl.powerschedulewidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 76
        versionName = "0.9.14"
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
