# PowerScheduleWidget

Android app and home-screen widget for electricity outage schedules, using the Lapka Developer API as its only schedule source.

## Implemented in the current development branch

- Android app screen with personal API-key entry and queue settings.
- API key encryption with AES-GCM and Android Keystore; no shared key is embedded in the APK or repository.
- Lapka REST API v1 queue endpoint integration and parsing of live status, today/tomorrow intervals, update time and source.
- Home-screen widget provider, dark widget layout and tap-to-open app action.
- Periodic background refresh with WorkManager (15 / 30 / 60 / 120 minute settings).
- Today / tomorrow display; missing tomorrow schedule is explicitly shown as unpublished.
- Manual official operator schedule link for Ternopil region: https://poweron.toe.com.ua/
- Widget minimum height adjusted for better launcher layout compatibility.
- Widget minimum width increased to 300dp so compatible launchers allocate the full home-screen row; the card stays visually inset evenly on both sides.

## Current defaults

- Region slug: `ternopil`
- Operator: Ternopiloblenergo (API default operator)
- Queue: `3.1`
- Refresh: 30 minutes

## Setup

1. Sign in at https://api.lapka.help using the official Telegram bot flow.
2. Create your own API key.
3. Enter that key in the app settings. The key is stored locally using Android Keystore-backed AES-GCM encryption.
4. Add the widget to the Android home screen.

Never share the API key in chat, screenshots, issue reports, or GitHub commits.

## API

Production base URL: https://api.lapka.help

Queue endpoint: `GET /v1/regions/{slug}/queues/{queue}`

Authentication: `Authorization: Bearer lpk_live_...`

OpenAPI: https://api.lapka.help/openapi.json

The API and schedules are provided "as is"; check the official operator page for critical decisions.

## App version

- Version name: `0.7.3`
- Android version code: `10` (incremented for each release build).

## Build

GitHub Actions builds a debug APK with JDK 17 and Android SDK platform 35. The APK is a development build until the current workflow completes and the app is tested on a real device.

## Widget interval collection implementation (0.8.23)

- Outage rows are submitted as an inline `RemoteCollectionItems` collection through AndroidX `RemoteViewsCompat`, instead of refreshing a `RemoteViewsService` factory.
- The widget receives the interval rows and its requested scroll position in the same update; the existing two-row ListView layout and swipe interaction are retained.
