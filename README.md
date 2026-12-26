# Nothing Dumb

**A Nothing OS-styled launcher that turns your keypad dumbphone into a focused 4G companion.**

Nokia S30+ ergonomics meets Nothing's dot-matrix aesthetic. Built for real keypad phones — every pixel designed for a 240×320 screen and fully navigable with a d-pad and softkeys. No touchscreen required; on touchscreen feature phones, taps and swipes mirror the keypad controls.

> 🤖 **Fully vibecoded.** This launcher was built with AI assistance — a human directing, designing, and testing every feature on real hardware, with an AI agent writing the code. Built in the open, on purpose.

---

## Why

Keypad phones running Android (MediaTek "smart feature phone" firmwares) are sold by the millions — but they ship with launchers that ignore both their hardware and their purpose. **Nothing Dumb** treats the keypad as the primary interface: T9 search, softkey bar, focus ring, notification cards — everything works the way a feature phone should, in a clean monochrome Nothing look.

## Features

- **Idle clock screen** — big dot-matrix clock, live battery, real signal bars, notification dot
- **3×4 app grid** — paginated, S30-style header that follows focus, red dot-matrix focus ring
- **T9 app search** — type `9-2-5` on the keypad to find WhatsApp. Wildcards on 0/1, works with any alphabet
- **Notification center** — quick tiles (Wi-Fi / Bluetooth / Sound / Torch / Settings), Clear All, notification cards with app + time + body preview. Open any app straight from its card
- **Quick tiles** — real Wi-Fi, Bluetooth, ringer and flashlight toggles from the shade
- **Dot banner notifications** — incoming notifications flash as a 3-second strip on the idle screen
- **Reorder apps** — pick up an icon, drop it anywhere; order persists
- **Icon packs** — supports Play Store icon packs (Whicons, Minma, Delta…) via `appfilter.xml`
- **Icon styles** — built-in white monochrome rendering, or original colors
- **Wallpapers** — Black / Gray / Dot grid / custom image from gallery (Photo, Glyph fine/medium/bold/red/inverted/matrix)
- **Settings page** — everything configurable on-device with the keypad
- **Mini apps** — Tasks checklist with timed reminder notifications (offline, multi-tap keypad entry) and Weather (Open-Meteo forecast with manual city search, hourly and 7-day views, °C, cached offline)
- **Optional touch** — on touchscreen feature phones, tap tiles, apps, rows and softkeys, swipe pages, and drag-scroll lists; keypad controls still work unchanged
- **Navigation modes** — choose Hybrid (keys + touch, default), D-Pad only, or Touch only in Settings

## Screens

| Idle | Grid | Notification center |
|---|---|---|
| dot-matrix clock, status row | 3×4 focus grid | tiles + notification cards |

<!-- TODO: add screenshots of the real device here -->

## Requirements

- An Android keypad phone ("smart feature phone"), **Android 8.1** class
- D-pad + number keypad sending standard Android key codes
- ~1 MB of storage. Zero dependencies, tiny APK
- Internet access is used only by the Weather mini app (Open-Meteo forecasts); everything else works offline

*Developed and tested on a 240×320 / MT6735M / Android 8.1 device.*

## Install

Grab the APK from [Releases](../../releases), sideload it, press **Home**, and choose **Nothing Dumb**.

## Build from source

Open the project in **Android Studio 2023.1+** (JDK 17) and press Run, or:

```bash
./gradlew installDebug
```

Requires `adb` and a device with USB debugging enabled. First sync downloads Gradle.

## Key map

| Key | Action (idle) | Action (grid) | Action (shade) |
|---|---|---|---|
| D-pad | ↑ tiles · ↓ grid | move focus | move |
| Center | open grid | launch / reorder pick-drop | toggle / open app |
| Left ☰ | notification center | context menu | close |
| Right ← | nothing | back | back |
| Green | dialer | dialer | dialer |
| Digits 0–9 | — | T9 search | — |

## Permissions (and why)

| Permission | Why |
|---|---|
| `ACCESS_/CHANGE_WIFI_STATE` | Wi-Fi quick tile |
| `BLUETOOTH`, `BLUETOOTH_ADMIN` | Bluetooth quick tile |
| Notification access *(user-granted in settings)* | notification banner + center |
| `INTERNET` | Weather mini app forecasts from Open-Meteo (no API key; last forecast cached offline) |
| `RECEIVE_BOOT_COMPLETED` | Re-arm pending task reminders after a reboot |

The launcher collects nothing: no accounts, analytics, or tracking. Internet access is used only by the Weather mini app to request forecasts from Open-Meteo.

## Roadmap

- [ ] Speed dial on digits 2–9
- [ ] Long-press actions
- [ ] Key-repeat acceleration
- [ ] Favorites / pinned apps
- [ ] "Dumb mode" — one-tile switch that greys out distraction apps
- [ ] More wallpapers + accent color options

## Built with AI (vibecoded) 🤖

Honest disclosure: **this project is AI-assisted end to end.** The workflow is "vibe coding":

- A human (Levax) owns the vision — the S30+ × Nothing design direction, feature choices, and every decision about what should and shouldn't exist on a dumbphone
- An AI coding agent wrote the implementation, driven by an iterative test loop on a real keypad phone (key codes probed with `getevent`, crashes diagnosed from `logcat`, every feature verified on-device before shipping)
- Nothing is "generated and forgotten": each feature was tested by hand on 240×320 hardware before it landed

We think that's a feature, not a shame — proof that a focused human + an AI agent can ship a complete, working Android launcher in days. If you're curious how a vibecoded project is structured, poke around: the code is small and readable on purpose.

## Credits & licenses

- **NDot 47** font by [Interactivate](https://fontstruct.com/fontstructions/show/2047444) — bundled under the [SIL Open Font License 1.1](app/src/main/assets/fonts/LICENSE-ndot47.txt)
- Weather data by [Open-Meteo.com](https://open-meteo.com/) — free forecasts and geocoding, no API key
- Design language inspired by [Nothing OS](https://nothing.tech)

## License

[MIT](LICENSE) © 2026 Levax (LevaxGit)
