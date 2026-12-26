# AGENTS.md: Nothing Dumb Launcher

Read this file at the start of every session. If you change the architecture, key map, or build setup, update this file in the same commit.

## What this project is
An Android launcher for D-pad feature phones (Nokia form factor). It keeps classic Nokia-style functionality but uses a Nothing OS look: Ndot dot-matrix font, black / white with a red accent, dotted grid lines, circular and rounded elements.
Personal project by the owner, to be shared publicly on Reddit (r/dumbphones). The README already states that the project is AI-assisted ("vibecoded"); keep that disclosure.

## Tech stack
- Java (not Kotlin), plain Android Views. Most UI is drawn in code by the `*View` classes; there is only one XML layout (`activity_launcher.xml`).
- Package / applicationId: release builds use `com.nothing.dumb.launcher` with no suffix; debug builds use the `.dev` suffix (`com.nothing.dumb.launcher.dev`), set via `applicationIdSuffix` on the debug build type only.
- minSdk 26, targetSdk 27, compileSdk 34 (see `app/build.gradle`). targetSdk is pinned to 27 (Android 8.1) on purpose: it keeps the launcher free of newer background-execution, runtime-prompt and adaptive-icon requirements on the target phones. Raising it is not a cosmetic change: at targetSdk 30+ Android applies package-visibility filtering, so the manifest needs a `<queries>` block or the app menu silently loses entries; at targetSdk 29+ scoped storage breaks the `MediaStore` / file-path reads in Photos, Music and Video. Do both before touching targetSdk. Do not use APIs above 27 without a version check.
- Build needs JDK 17–21 (AGP 8.5; newer JDKs break jlink). `gradle.properties` pins `org.gradle.java.home` to a local JDK 17 path, so a fresh clone must point that at its own JDK 17–21 install.
- Gradle wrapper 8.13. Build: `./gradlew assembleDebug`
- Install: `adb install -r app/build/outputs/apk/debug/app-debug.apk`
  If it fails with INSTALL_FAILED_UPDATE_INCOMPATIBLE, the phone has a build signed with a different debug key: `adb uninstall com.nothing.dumb.launcher` first (this deletes the app's data on the phone, which is fine on test phones).
- Debug builds are signed with `~/.android/debug.keystore`. Release builds are signed with `keystore.properties` (gitignored, must be present locally).

## Target devices
- Main phone: Uzbek-branded Android 8.1 feature phone (model TODO).
- Test phone: ZEFFO 17Pro, Android 11, 240x320 px, density 130 (an override of 110 was active).
- ZEFFO keys (verified with `adb shell getevent -l`): KEY_MENU (left softkey), KEY_BACK (right softkey), arrows, KEY_ENTER (OK), KEY_SEND (Call), digits 0-9, `#` (KEY_NUMERIC_POUND), `*` (probably KEY_SWITCHVIDEOMODE, to be confirmed). End sends KEY_POWER, which apps cannot intercept. The phone also has a touch panel; the launcher is D-pad-only.
- The main phone's key codes have NOT been verified yet.
- Test on both phones before any release. Android 11 differs from 8.1 in package visibility and storage access, but targetSdk 27 currently shields the launcher from both (see Known risks).

## Architecture
`LauncherActivity` is a state machine with a `Mode` enum: `IDLE, MENU, CONTEXT, T9, NOTIF, SETTINGS, LOCAL`. `onKeyDown` / `onKeyUp` pass the key to the active mode's handler or view. `LOCAL` hosts the built-in apps via `currentLocal`.

Classes (29): `LauncherActivity`, `IdleView` (home), `MenuView` (app menu, reorder, folders, "Other Apps" folder), `LocalMenu` + `LocalApps` (built-in apps menu), `T9` + `T9SearchView`, `ContextMenuView`, `SettingsView`, `SettingsStore`, `NotificationListener` (service), `NotifStore`, `NotificationCenterView`, `ContactsView`, `CallLogView`, `ClockView` (with alarm receiver), `CalculatorView`, `NotesView`, `TasksView`, `WeatherView`, `MusicView`, `PhotosView`, `VideoListView`, `SnakeView`, `AppRepository`, `AppInfo`, `IconPacks`, `IconUtil`, `Ui`.
Built-in apps menu: Calculator, Notes, Tasks, Weather, Snake, Music, Contacts, Call log, Photos, Video, Clock, plus the "Other Apps" folder (everything else installed). Gallery and Calendar are not built-ins: when the firmware ships them their resolved shortcuts live inside "Other Apps" (Camera and Video firmware shortcuts stay pinned on the grid).
Weather uses Open-Meteo (geocoding + forecast) over HTTPS with no API key; the chosen city and last forecast are cached in SharedPreferences (`nothing_weather`). Tasks (including optional reminder timestamps) and Notes persist in their own prefs files (`nothing_tasks`, `nothing_notes`). Task reminders fire through `AlarmManager` + a system notification channel (`task_reminders`) and are re-armed on `BOOT_COMPLETED` or when Tasks opens. Built-in app icons (except Music's drawn icon) and the control-center tiles load from `assets/glyphs`; missing glyphs fall back to in-code drawn icons.

Manifest: HOME launcher activity, notification listener service, alarm receiver, task reminder receiver.
Permissions: READ_CONTACTS, READ_CALL_LOG, READ_EXTERNAL_STORAGE, PACKAGE_USAGE_STATS, BLUETOOTH, BLUETOOTH_ADMIN, ACCESS_WIFI_STATE, CHANGE_WIFI_STATE, INTERNET, RECEIVE_BOOT_COMPLETED, BIND_NOTIFICATION_LISTENER_SERVICE.

## Key map (read from build 0.2; verify against the current source before relying on it)
Android key codes: 4 BACK, 5 CALL, 7-16 digits 0-9, 19 UP, 20 DOWN, 21 LEFT, 22 RIGHT, 23 DPAD_CENTER, 66 ENTER, 82 MENU.
Left softkey = MENU (82), right softkey = BACK (4).

| Mode | Key | Action |
|---|---|---|
| IDLE | UP (19) or MENU (82) | open notification center |
| IDLE | DOWN (20) | open app menu |
| IDLE | CENTER (23/66) short | open app menu |
| IDLE | CENTER long | toggle "dumb mode" |
| IDLE | CALL (5) | open dialer |
| IDLE | digits 2–9 | speed dial (0 and 1 are unassigned) |
| IDLE | BACK (4) | consumed, nothing happens |
| MENU | digits | open T9 search with that digit |
| MENU | D-pad | move focus |
| MENU | CENTER short / long | launch app / app details (not in reorder mode) |
| MENU | MENU (82) | open context menu |
| MENU | BACK (4) | exit reorder, else exit folder, else go home |

Center-key handling uses `centerLong` and `suppressCenterUp` so a held OK press does not also fire a short press. Preserve this behavior.
`*` and `#` are currently unused.

Touch input is optional and complementary. The custom `*View` classes override `onTouchEvent` and dispatch taps/swipes/drag-scrolls to the same callbacks as the key handlers; the touch layout uses the same pixel geometry constants as `onDraw` (`CELL_W`, `ROW_H`, `TILE_Y`, etc.). Keep them in sync when changing a screen's layout. Built-in mini apps are not touch-enabled yet.

Navigation mode is persisted in `SettingsStore.navMode` and enforced centrally in `LauncherActivity`: `NAV_DPAD` makes `dispatchTouchEvent` swallow all touch, `NAV_TOUCH` drops launcher keys in `onKeyDown`/`onKeyUp` while still allowing keys inside `Mode.LOCAL` mini apps and non-launcher keys (volume etc.), and `NAV_HYBRID` (default) allows both.

## Design rules
- Nothing OS style. Dark theme first. A light theme may come later as an optional toggle, only after the dark theme is finished and tested on the real screen.
- Font: NDOT 47 (inspired by Nothing) by "Interactivate", SIL Open Font License 1.1. Keep `assets/fonts/LICENSE-ndot47.txt` and `README-ndot47.txt` next to the font file in the repo and in every release.
- The screen is tiny (240x320). Prefer large readable text, few items per screen, clear D-pad focus states, no 1px details. Every screen must be fully usable with the D-pad and softkeys only.

## Known risks and issues
- Android 11 package visibility: currently a non-issue, because targetSdk 27 exempts the app from filtering. If targetSdk is raised to 30+, add a `<queries>` block for the intents the launcher resolves, or the app menu and firmware shortcuts will list too few apps.
- Storage: Photos, Music and Video read `MediaStore` and file paths. They work on 8.1 and, thanks to targetSdk 27, still on Android 11. At targetSdk 29+ scoped storage would require reworking those queries (and `READ_MEDIA_*` on 33+).
- `NotificationCenterView` has javac deprecation/unchecked notes, and `app/build.gradle` has a deprecated property-assignment warning. Harmless; fix only when touching those files.
- Small-screen text size changes with the display density override (110 vs 130).

## Bugs and tasks
(Owner fills this in after testing on the phone. Work on one item at a time.)
- TODO

## Working rules
- One task per session step. Make small changes, build, install on the phone, and confirm before moving on.
- Commit after every working step with a clear message. Push often.
- Do not delete or rewrite existing features without asking the owner.
- Before adding a feature, state which Mode it belongs to and what each key does in it.
- Never commit secrets: keystores (`*.jks`, `*.keystore`), `keystore.properties`, `local.properties`, passwords, or API keys. Do not print them in chat.
- Do not change `applicationId`, signing config, or the font license files unless the owner asks.
- Do not guess about the device: if a task depends on hardware behavior, ask the owner to test on the phone.
