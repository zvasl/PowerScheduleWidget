# PowerScheduleWidget

Android app and home-screen widget for electricity outage schedules.

## Current status

- Initial Android Gradle project scaffold.
- GitHub Actions workflow builds a debug APK and uploads it as an artifact.
- Lapka API integration, encrypted per-user API-key storage, widget provider, schedule rendering, and refresh scheduling are still to be implemented.

## Requirements and privacy

- Each user supplies their own Lapka API key in the app.
- Never commit API keys or put a shared key in the APK.
- Store the key locally using Android Keystore-backed encryption.
- Lapka is the only schedule data source. The official regional outage page is a manual reference link, not a fallback API.

## Build

The GitHub Actions workflow uses JDK 17 and Android SDK platform 35 to build a debug APK.
