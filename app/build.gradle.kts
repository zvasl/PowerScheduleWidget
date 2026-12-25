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
    // 0.9.15: based on 0.9.13; distinguish an unpublished today schedule from a published schedule with no planned outages.
    // 0.9.16: open notification text in a standalone floating dialog, without launching MainActivity.
    // 0.9.17: add a selectable 5-minute refresh cadence using chained one-time work.
    // 0.9.18: move the swipe hint into the empty row below the date; no other UI or behavior changes.
    // 0.9.19: temporarily always show the swipe hint to verify its placement.
    // 0.9.22: align the swipe hint start with the outage-hours column.
    // 0.9.23: add a little more space between the swipe hint and the vertical divider.
    // 0.10.8: add shared notification voice/volume preview and configurable quiet hours.
    // 0.10.10: add selectable saved Android notification sound, silence, and bundled Ukrainian voice recordings.
    // 0.10.10: route bundled speech playback through Android notification audio stream.
    // 0.10.19: validate and synchronously restore complete settings backups, then reload settings UI.
    // 0.10.20: hide Lapka controls behind a 10-tap version unlock and PIN; auto-lock after inactivity.
    // 0.10.21: keep automatic five-minute refresh scheduling alive after network/API errors.
    // 0.10.22: complete the hidden Lapka test-mode unlock handler and refresh retry fix.
    // 0.10.23: persist a separate copyable log of automatic and manual refresh results.
    // 0.10.25: reset one independent five-minute timer after every manual or automatic refresh completion.
    // 0.10.26: separate manual/automatic refresh switches, support 0-minute disable and 15-minute default, deduplicate journal events.
    // 0.10.28: re-arm the five-minute timer before network work and keep active refresh workers from being replaced.\n    // 0.10.30: route widget taps through direct Activity PendingIntents instead of custom broadcasts.
    // 0.10.31: restore direct AppWidgetProvider broadcasts for responsive day switching.
    // 0.10.35: stop refresh-on-resume timer resets and log the exact source of manual worker launches.
    // 0.10.37: remove the separate automatic-refresh switch; 0 minutes disables the timer and the APK is version-named.
    // 0.10.40: place the empty-schedule label inside the outage-hours viewport and hide the empty list.
    // 0.10.41: add independent whole-widget size scaling to each design profile.
    // 0.9.25: match swipe hint font size to date and add a red vertical marker.
    defaultConfig {
        applicationId = "ua.zvasl.powerschedulewidget"
        minSdk = 26
        targetSdk = 35
        versionCode = 137
        versionName = "0.10.42"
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
