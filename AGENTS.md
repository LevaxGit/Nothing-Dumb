# AGENTS.md: Nothing Dumb Launcher

Read this file at the start of every session. Update it when architecture, key map, or decisions change.

## What this project is
An Android launcher for D-pad feature phones (Nokia form factor) that keeps Nokia-style functionality but uses a Nothing OS look: dot-matrix Ndot font, black / white / red accent, circular and rounded tiles.
Personal project by the owner, to be shared on Reddit (r/dumbphones). Keep the code clean enough to publish.

## Status
The original project source was lost (computer died). We are rebuilding from build **0.2**, decompiled with apktool + jadx:
- `reference_build_0.2.apk`: the original APK (151,109 bytes, SHA-256 `49f8045549dca094949b2928a56989f6ce10d44d820979a8d686b2b20c18b693`)
- `reference_decompiled/`: jadx output (about 9,800 lines of Java, names NOT obfuscated)
- apktool output (`res/`, manifest, smali, `apktool.yml`) is kept alongside it. Check `apktool.yml` for the exact minSdk / targetSdk / versionName.

A fresh Gradle project now lives at the repo root and builds with `./gradlew assembleDebug`.
Ported so far: the core shell (`LauncherActivity`, `IdleView`, `MenuView`, key handling) plus its supporting classes (`Ui`, `AppInfo`, `AppRepository`, `SettingsStore`, `IconUtil`).
Not ported yet: context menu, T9 search, notification stack, settings screen, built-in apps, icon packs, wallpapers/reorder UI beyond what `MenuView` already supports.

Reference code is for reading only. Do not ship it as-is: it will not compile cleanly (jadx artifacts, synthetic lambdas). Port it into the clean project with proper names, one class at a time, and make sure each step builds and runs.

## Tech stack
- Java (not Kotlin), plain Android Views. The UI is mostly drawn in code by the `*View` classes. There is only one XML layout (`activity_launcher.xml`).
- **minSdk 27** (the target phone runs Android 8.1). No APIs above 27 without a version check. Note: `reference_apktool/apktool.yml` says minSdk 26; the rebuild uses 27 as decided by the owner.
- **targetSdk 27**, compileSdk 34, versionName 0.2 (versionCode 2).
- Original build used Android Gradle Plugin 8.13.2; the rebuild uses the same version with Gradle 8.14.3.
- Build with JDK 17 (`JAVA_HOME=/usr/lib/jvm/java-17-openjdk ./gradlew assembleDebug`). AGP 8.13 does not support the machine's default JDK 27.
- Package: `com.nothing.dumb.launcher`

## Target devices
- Main phone: Uzbek-branded Android 8.1 feature phone (model TODO). Minimum supported SDK: 27.
- Test phone: ZEFFO 17Pro, Android 11, 240x320 px, density 130 (override 110)
- ZEFFO keys (verified with getevent): KEY_MENU (left softkey), KEY_BACK (right softkey), arrows, KEY_ENTER (OK), KEY_SEND (Call), digits 0-9, # (KEY_NUMERIC_POUND), * (probably KEY_SWITCHVIDEOMODE, to confirm). End = KEY_POWER and cannot be intercepted.
- Phone also has a touch panel; the launcher is D-pad-only.
- Test on both phones before releasing.
## Architecture (from build 0.2)
`LauncherActivity` is a state machine. It holds a `Mode` enum: `IDLE, MENU, CONTEXT, T9, NOTIF, SETTINGS, LOCAL`. `onKeyDown` / `onKeyUp` dispatch the key to the active mode's handler or view.
`LOCAL` hosts the built-in apps through `currentLocal`.

Current rebuild: only `IDLE` and `MENU` exist in the enum. `MenuView` already supports grid/list modes, folders, and reorder; the "Other Apps" folder tile from 0.2 is not created until the built-in apps are ported, so today the menu shows all launchable apps directly.

Classes ported so far:
- Core: `LauncherActivity`, `IdleView`, `MenuView`, `Ui`, `AppInfo`, `AppRepository`, `SettingsStore`, `IconUtil`

Classes still in the reference only:
- Core: `T9` + `T9SearchView`, `ContextMenuView`, `LocalMenu`, `LocalApps`, `SettingsView`
- Notifications: `NotificationListener` (service), `NotifStore`, `NotificationCenterView`
- Apps: `ContactsView`, `CallLogView`, `ClockView` (with `AlarmReceiver`), `CalculatorView`, `NotesView`, `MusicView`, `PhotosView`, `VideoListView`, `SnakeView`
- Data and icons: `IconPacks`

Reference manifest: HOME launcher activity, notification listener service, alarm receiver.
Reference permissions: READ_CONTACTS, READ_CALL_LOG, READ_EXTERNAL_STORAGE, PACKAGE_USAGE_STATS, BLUETOOTH, BLUETOOTH_ADMIN, ACCESS_WIFI_STATE, CHANGE_WIFI_STATE, BIND_NOTIFICATION_LISTENER_SERVICE.
The current manifest keeps the HOME activity and permissions; the notification service and alarm receiver will return with their classes.

## Current key map (read from the decompiled code)
Android key codes: 4 BACK, 5 CALL, 7-16 digits 0-9, 19 UP, 20 DOWN, 21 LEFT, 22 RIGHT, 23 DPAD_CENTER, 66 ENTER, 82 MENU.
The left softkey is believed to send MENU (82) and the right softkey BACK (4). **Verify on the device.**

| Mode | Key | Action |
|---|---|---|
| IDLE | UP (19) or MENU (82) | open notification center (not ported yet; key is consumed) |
| IDLE | DOWN (20) | open app menu |
| IDLE | CENTER (23/66) short | open app menu |
| IDLE | CENTER long | toggle "dumb mode" (refuses while no favorites are set) |
| IDLE | CALL (5) | open dialer |
| IDLE | digits 0-9 | speed dial |
| IDLE | BACK (4) | consumed, nothing happens |
| MENU | digits 0-9 | open T9 search with that digit (not ported yet; key is consumed) |
| MENU | D-pad | move focus |
| MENU | CENTER short / long | launch app / app details (not in reorder mode) |
| MENU | MENU (82) | open context menu (not ported yet; key is consumed) |
| MENU | BACK (4) | exit reorder, else exit folder, else go home |

Center-key handling uses `centerLong` and `suppressCenterUp` so a held OK press does not also fire a short press. Preserve this behavior when porting. `handleCenterKey` in `LauncherActivity` encapsulates the down half of it.

## Design rules
- Nothing OS style: dot-matrix typography, black / white with a red accent, circular and rounded elements. Dark mode first.
- Font: **NDOT 47 (inspired by Nothing)** by "Interactivate", SIL Open Font License 1.1. Keep `assets/fonts/LICENSE-ndot47.txt` and `README-ndot47.txt` next to the font in the repo and in every release.
- A light theme is a possible later toggle. Do not start it until the dark theme is finished and tested on the real screen.
- Design for a small, low-resolution screen and for D-pad focus, not touch. Every screen must be fully usable with D-pad + softkeys, and every focus state must be clearly visible.

## Known issues
- `NotificationCenterView.onDraw(Canvas)` did NOT decompile (jadx type inference failed, 726 instruction units). Recover it from smali (`smali_classes2/.../NotificationCenterView.smali`) or rewrite it to match the original look. Several other methods in that class carry jadx type warnings that need explicit types.
- Some lambda-heavy classes (`LauncherActivity$1`..`$15`, `MusicView$1`..`$10`) will need manual cleanup into named listeners.
- `IdleView` still has unused hooks for the notification banner and screen time (`showBanner`, `setScreenTime`); they are kept for the notification/settings ports.
- Lint flags `targetSdk 27` and `PACKAGE_USAGE_STATS` as errors. Both are intentional for the target phone (the permission is granted through the usage-access settings screen), so `assembleDebug` is the build check, not `lint`.
- Grid navigation can focus empty cells on the last page, same as build 0.2.

## Working rules
- Commit after every working step. Push to the remote often. We lost the project once already.
- Make small, testable changes. Build with `./gradlew assembleDebug`, install with `adb install -r`, and confirm on the phone.
- Do not delete features that exist in 0.2 without asking the owner.
- Before adding a new feature, state which Mode it belongs to and what each key does in it.
- Keep this file current: if you change the key map or architecture, edit the sections above.

## Next steps
1. Port `ContextMenuView` and `T9SearchView`, then restore the MENU key and digit-key actions in `LauncherActivity`.
2. Port the notification stack and recover `NotificationCenterView.onDraw`.
3. Port the built-in apps one at a time through `LocalApps`, restoring the "Other Apps" folder tile.
4. Confirm softkey codes and screen size on the device, then fill in the Target device section.
