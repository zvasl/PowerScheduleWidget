# iOS port — Графік світла

This is a separate iOS implementation. The Android application and its stable 0.9.26 line remain unchanged.

## Product parity requirements

- Reproduce the Android 0.9.26 visual language: dark widget surface, typography, colors, spacing, date row, outage list, swipe hint, refresh footer, and source link.
- Show only outage intervals. Never render rows for periods when electricity is available.
- Display at most two outage intervals at once to keep the widget compact.
- Enable horizontal paging/swipe only when there are more than two outage intervals; show the swipe hint/arrow only in that case.
- In the row containing “Всього N відключень”, show a bulb indicator at the right: illuminated when electricity is currently available, crossed diagonally when electricity is currently unavailable.
- Date navigation must support Today and Tomorrow and request fresh data for the selected date. Update intervals, messages, bulb state, and last-updated time after the request.
- The refresh icon/time area must be an actual refresh action, not decorative. A tap requests fresh data and updates the widget when the system permits.
- Preserve Android message states and exact Ukrainian wording, including:
  - “Сьогодні без вимкнень”
  - “Планових відключень немає”
  - “На завтра графік ще не опубліковано”
  - the appropriate no-published-schedule state when the source has no schedule for the selected queue.
- Preserve the Android source selection (PowerOn/Lapka), separate source profiles/settings, queue/region configuration, refresh preferences, and four widget layout variants where supported by iOS.
- Store each user's Lapka API key locally in iOS Keychain. Never embed a shared key in the app or ask users to send keys in chat.
- Keep the PowerOn source configuration and existing Android data-source behavior; do not expose private/debug credentials in source control.

## iOS platform constraints

- Use Swift and SwiftUI for the app; use WidgetKit for Home Screen widgets.
- WidgetKit controls refresh scheduling and may defer network work. The implementation must request refreshes on manual action and date selection where supported, but must not promise Android-like exact background intervals.
- Use supported interactive widget controls where available. If a required gesture or network action cannot run directly in a widget, provide the closest supported interaction and clearly communicate the limitation.
- Build/sign/test requires macOS with Xcode and an Apple development signing setup for installation on a physical iPhone.

## Implementation sequence

1. Inspect Android 0.9.26 behavior and assets; document the exact message/state mapping.
2. Build the SwiftUI app shell and settings/data models.
3. Implement PowerOn and Lapka data providers without embedding secrets.
4. Build the compact outage-only widget and paging behavior.
5. Add all message states, bulb status, refresh action, and Today/Tomorrow navigation.
6. Add the remaining widget layouts, test on iPhone simulators/devices, and prepare signed distribution.
