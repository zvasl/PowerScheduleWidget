plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ua.zvasl.powerschedulewidget"
    compileSdk = 35

    defaultConfig {
        applicationId = "ua.zvasl.powerschedulewidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    dependencies {\n        implementation("androidx.work:work-runtime-ktx:2.10.1")\n    }\n\n    kotlinOptions {
        jvmTarget = "17"
    }
}
