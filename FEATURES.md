# Features

## Navigation modes

The launcher supports three selectable navigation modes, set from **Settings → Navigation mode**:

- **Hybrid** (default): D-pad/softkeys and touch both work together.
- **D-Pad**: all screen touches are ignored; navigation is keypad-only.
- **Touch**: launcher keys (D-pad, OK/Enter, softkeys, dial, digits) are ignored on launcher screens and navigation is touch-only. Built-in mini apps stay keypad-driven, so their keys still work while a mini app is open.

Touch is a complementary input layer on the core launcher screens; every action still has a keypad equivalent. Built-in mini apps (Calculator, Notes, Weather, etc.) remain keypad-driven for now.

### What it can do
- **Home:** Tap the screen or center softkey area to open the App Menu; tap the top status area or left softkey area for Notification Center. Swipe up for the App Menu, swipe down for Notification Center.
- **App menu / folder / list:** Tap an app icon or list row to launch it (or pick/drop in reorder mode); tap `MENU` area for Context Menu, tap `BACK` area to go back. Swipe left/right to change grid pages (or jump list pages); drag vertically to scroll lists.
- **Context menu:** Tap an item to select it; tap outside the panel to dismiss; drag inside a long panel to scroll.
- **T9 search:** Tap a result to launch it; drag to scroll results; tap the bottom-left area to backspace (or dismiss when empty), bottom-right to close, bottom-center to launch the selected result.
- **Notification center:** Tap a quick tile to toggle it, tap `CLEAR ALL` to clear notifications, tap a card to open its app; drag cards to scroll; tap the bottom-right back area to close.
- **Settings:** Tap a row to select/change it; drag to scroll; tap the bottom-right back area to exit.
- **Intro:** Swipe left/right or tap to change pages; tap a permission row to request it; tap `SKIP` / `DONE` / back areas on the softkey bar.

### Keys used
- Navigation mode is set by tapping/selecting the **Navigation mode** row (cycles Hybrid → D-Pad → Touch). Touch gestures are optional and never replace or block the D-pad/softkey key map on the screens below in Hybrid/D-Pad modes.

## Home screen

### What it can do
- **Status Bar Display:** Shows signal strength bars (0–4 derived from LTE RSRP or modem signal), network service status, top-center digital time, battery percentage with icon (blinking animation while charging, red when battery ≤15%), unseen notification dot indicator, and a 3-second popup banner for incoming notifications.
- **Clock & Date:** Displays large NDot matrix time (HH:mm) and date (EEEE dd.MM) in Nothing OS dot-matrix style.
- **Screen Time Counter:** Displays daily screen time app usage ("USED XH YM" or "USED XM"), excluding launcher foreground time, when enabled in settings.
- **Visual Motifs & Themes:** Renders Nothing OS aesthetic with dark background (supports Black, Gray, or Dot grid wallpaper options), 5-dot decorative motif, dotted line dividers, and softkey bar hints (Hamburger icon for Left Softkey, SELECT for Center; the Right Softkey has no action or icon on the Home screen).
- **Launcher Actions:** Quick access to Notification Center, App Menu, Phone Dialer, Speed Dial app shortcuts (digits 2–9), and Dumb mode toggle.

### Keys used
- `UP` or `MENU (Left Softkey)`: Opens Notification Center.
- `DOWN`: Opens App Menu.
- `CENTER / OK / ENTER`:
  - Short press: Opens App Menu.
  - Long press (hold): Toggles Dumb mode.
- `CALL (Green Call key)`: Opens system phone dialer.
- `Digits 2–9`: Speed dial (launches app assigned to that digit key; 0 and 1 are unassigned).
- `BACK (Right Softkey)`: Consumed (stays on Home screen, no action).

## App menu

### What it can do
- **App Displays:** Displays grid/list of pinned built-in apps (Calculator, Notes, Tasks, Weather, Snake, Music, Contacts, Call Log, Photos, Video, Clock), resolved system/firmware shortcuts pinned to the grid (Camera, Video), and the synthetic "Other Apps" folder tile containing non-pinned installed apps plus the system Gallery and Calendar shortcuts when present.
- **Layout Modes:** Switches between a 3x4 Grid view (with red dotted focus ring and dotted grid separators) and a vertical S30-style List view (with inverted high-contrast focus bar).
- **Header & Page Indicators:** Shows dynamic top header displaying focused app title, folder title ("OTHER APPS (count)"), or reorder status ("MOVE: [App Name]"). Displays page indicator dots when multiple pages exist.
- **Favorites Visual Indicator:** Shows a small red dot marker on favorited/starred app cells and list rows.
- **Folder View:** Opens "Other Apps" sub-menu list view showing installed non-pinned apps (filtered to favorited apps only when Dumb Mode is active).
- **Reorder Mode:** Allows picking up, moving focus, and dropping/swapping position of app icons within grid or list layout.
- **Context Menu:** Opens context popup menu for app management (Favorite/Unfavorite, Speed dial assignment, App info, Hide app) and launcher settings (Reorder, Dumb mode, Icon style, Icon pack, Wallpaper, T9 search, Settings).
- **T9 Search Quick Launch:** Typing any numeric key (0–9) immediately opens T9 app search with the typed digit.

### Keys used
- `D-pad Arrows (UP, DOWN, LEFT, RIGHT)`: Moves focus across cells/rows with page boundary wrapping. In List and Folder views, LEFT/RIGHT jump by list page height (7 items).
- `CENTER / OK / ENTER`:
  - Short press: Launches focused app, or opens "Other Apps" folder if focused on the folder tile. In Reorder mode, picks up or drops/swaps selected app.
  - Long press (hold): Opens system App Info details screen for external non-built-in apps (in normal mode).
- `MENU (Left Softkey)`: Opens Context Menu.
- `BACK (Right Softkey)`: Exits Reorder mode if in reorder mode; exits "Other Apps" folder if inside folder; returns to Home screen (IDLE mode) otherwise.
- `Digits 0–9`: Opens T9 app search with the pressed numeric digit.

## Notification / action center and quick settings

### What it can do
- **Quick Tiles Row:** 5 toggleable quick settings tiles with monochrome glyph icons:
  - **Wi-Fi (signal waves icon):** Toggles Wi-Fi state ON/OFF.
  - **Bluetooth (rune icon):** Toggles Bluetooth state ON/OFF.
  - **Sound (speaker icon):** Toggles ringer mode between Normal and Vibrate.
  - **Torch (flashlight icon):** Toggles camera LED flashlight ON/OFF.
  - **Settings (gear icon):** Shortcut to open launcher Settings.
  - Tile Styling: Filled white square with black glyph when ON; dotted rectangle with white glyph when OFF; solid red border when focused.
- **Clear All Notifications:** Dedicated "CLEAR ALL" action with notification count badge to wipe all current notifications from memory.
- **Notification Cards List:** Displays up to 20 recent notification cards (newest first). Each card displays the notification title, source app label, time (HH:mm), and body text preview. Focused card highlights with dark gray background. Selecting a notification launches its app.
- **Multi-Section D-pad Navigation:** Seamless navigation between 3 focus sections: Quick Tiles row (section 0), Clear All row (section 1), and Notification cards list (section 2).

### Keys used
- `LEFT / RIGHT`: Moves focus between tiles in the Quick Tiles row (when section 0 is focused).
- `UP / DOWN`: Moves focus vertically between sections (Quick tiles → Clear All → Notification cards) and scrolls through notification cards when in the cards list.
- `CENTER / OK / ENTER`:
  - In Quick Tiles section: Toggles selected quick tile state (Wi-Fi, Bluetooth, Sound, Flashlight) or opens Settings (gear tile).
  - In Clear All section: Clears all notifications from memory.
  - In Notification Cards section: Launches the source app of the selected notification card.
- `BACK` or `MENU`: Dismisses the Notification / Action Center and returns to Home screen.

## Tasks

### What it can do
- **Offline Task List:** Persistent checklist stored in its own prefs file (kept across "Reset settings").
- **Done / Undone Checkboxes:** Each row shows a box with a red check when done and strikes through completed tasks; header shows done/total count.
- **Add & Edit:** Notes-style multi-tap keypad entry with English/Russian character sets, punctuation, case toggle, cursor movement and multi-line wrapping.
- **Task Reminders:** Each task can have one reminder (`HHMM` for the next 24 hours, or `DDMMHHMM` for a date and time). The list shows the reminder time/date in red. At the set time, `AlarmManager` posts a system notification with the task text and adds a card to the launcher notification center/banner. Marking a task done or deleting it cancels its reminder; future reminders are re-armed after reboot.
- **Options Menu:** New task, Edit task, Set reminder, Clear reminder, Delete task, Clear done, Exit.

### Keys used
- `UP / DOWN`: Moves selection in the list (scrolls with focus).
- `CENTER / OK / ENTER`:
  - List: tap toggles done/undone; hold deletes the selected task (opens the editor if the list is empty).
  - Editor: tap saves; hold inserts a newline.
  - Reminder: saves the typed time (4 or 8 digits).
- `MENU (Left Softkey)`:
  - List: opens Options menu.
  - Editor: backspace (hold repeats).
  - Reminder: backspace.
- `BACK (Right Softkey)`:
  - Editor: saves and returns to the list.
  - Reminder: cancels without changing the reminder.
  - List: exits Tasks back to the previous screen.
- `Digits 0–9` (editor): Multi-tap letters/digits (same mapping as Notes).
- `Digits 0–9` (reminder): Type `HHMM` or `DDMMHHMM`.
- `0` (editor): Space (tap again quickly for digit `0`).
- `1`: Punctuation `.,!?`.
- `#`: Switches typing language English/Russian.
- `*`: Toggles lowercase/uppercase in the editor; clears the typed reminder in the reminder screen.
- `LEFT / RIGHT` (editor): Moves cursor.
- `UP / DOWN` (editor): Jumps to start/end of text.

## Weather

### What it can do
- **Open-Meteo Forecast:** Current temperature, condition icon/text, high/low, feels-like, humidity and wind, plus compact next-3-day rows on the main screen. Default units: °C and km/h.
- **Tabbed Screens:** `NOW`, `HOURLY` and `7 DAYS` tabs at the top; switch with `LEFT` / `RIGHT` (wraps around).
- **Hourly Screen:** Next 24 hours from the current hour, each row showing time (`NOW` for the current hour), condition icon, condition text, rain probability (when above 0%) and temperature. `UP` / `DOWN` moves the red focus ring and scrolls the list.
- **7-Day Forecast Screen:** Lists each day with weekday/date, condition icon, rain probability (when above 0%) and high/low.
- **Manual City Search:** First run or Change city opens a multi-tap search box (English/Russian sets, `0` or hold OK = space). Results come from Open-Meteo geocoding and are picked from a list (name, region, country). No GPS/location permission.
- **Cached Offline:** The chosen city and last forecast (including hourly data) are cached in SharedPreferences; the last data still displays when offline with an `OFFLINE` marker. Refreshes automatically on open if older than 30 minutes.
- **No API Key:** Uses Open-Meteo public endpoints; no accounts or secrets.

### Keys used
- `CENTER / OK / ENTER`:
  - Main / Hourly / Forecast: refreshes weather (or opens city search if no city is set yet).
  - City search: tap runs the search; hold inserts a space.
  - City results: picks the focused city.
- `MENU (Left Softkey)`:
  - Main: opens options (Change city / Refresh / Exit when a city is set; Set city / Exit otherwise).
  - Hourly / Forecast: opens options (Change city / Refresh / Back / Exit).
  - City search: backspace (hold repeats).
  - City results: opens options (Search again / Exit).
- `BACK (Right Softkey)`:
  - Main: exits Weather.
  - Hourly / Forecast: returns to the Now (main weather) tab.
  - City search: cancels search and returns to main.
  - City results: returns to the search editor.
- `UP / DOWN` (Hourly): moves selection up/down through the hourly rows and scrolls.
- `UP / DOWN`: Moves selection in city results; in search editor jumps to start/end of text.
- `LEFT / RIGHT` (Main / Hourly / Forecast): switches tabs (`NOW` ↔ `HOURLY` ↔ `7 DAYS`).
- `LEFT / RIGHT` (search editor): Moves cursor.
- `Digits 0–9` (search editor): Multi-tap letters (`0` = space, then digit 0).
- `1`: Punctuation `.,!?`.
- `#`: Switches typing language English/Russian.
- `*`: Toggles lowercase/uppercase.

## Settings

### What it can do
- **Full-Screen S30 List View:** Vertical list displaying setting label on the left, current state/option on the right, dotted separators, and high-contrast inverted white bar on focused row.
- **Launcher Option Management:**
  - **Icon style:** Toggles between Monochrome (white outline dot matrix icons) and Original (full-color app icons).
  - **Icon pack:** Cycles through installed third-party icon packs or "None".
  - **Wallpaper:** Cycles wallpaper themes (Black, Gray, Dot grid, Custom). A separate **Custom wallpaper** row opens the system image picker; the chosen picture is rotated per EXIF, center-cropped to the screen and saved inside the launcher so no storage permission is needed. A **Wallpaper style** setting switches the custom wallpaper between Photo, Glyph fine, Glyph medium, Glyph bold, Glyph red (red dots on black), Glyph inverted (black dots on white) and Glyph matrix (white dots with red highlights), regenerating instantly from the saved crop. Also available from the app-menu context menu as "Custom wallpaper…".
  - **Grid style:** Toggles main app menu display mode between Grid (3x4) and List view.
  - **Navigation mode:** Cycles input mode between Hybrid (both keys and touch, default), D-Pad (touch ignored) and Touch (launcher keys ignored; mini apps keep keypad controls).
  - **Screen time:** Toggles home screen daily app usage counter (prompts system Usage Access settings if permission needed).
  - **Typing language:** Toggles notes typing keyboard language between English (`abc`) and Russian (`рус`).
  - **Notifications:** Displays notification listener status or opens system permission settings.
  - **Set as home:** Shows whether the launcher is the system default HOME app and opens the system prompt/settings to set it.
  - **Dumb mode:** Toggles Dumb Mode ON/OFF (requires at least one starred favorite app).
  - **Hidden apps:** Opens unhide picker to manage and restore hidden apps.
  - **T9 search:** Opens T9 app search directly.
  - **Reset settings:** Wipes saved settings (order, wallpaper, icon pack, style) back to default defaults.
  - **About:** Displays launcher version info (`v0.2`).

### Keys used
- `UP / DOWN`: Scrolls focus up and down through the settings list with automatic scrolling.
- `CENTER / OK / ENTER`: Selects, toggles, or triggers the focused setting item.
- `BACK` or `MENU`: Exits Settings and returns to App Menu (or previous view).

## Clock

### What it can do
- **4 Built-in Clock Utilities (Tabbed):**
  - **CLOCK:** Large dot-matrix digital clock (HH:mm) and date (DD.MM.YYYY) with decorative dot accents.
  - **ALARM:** Persistent alarm manager. Type 4 digits (HHMM) via keypad to set alarm time. Toggle alarm ON/OFF. Alarm triggers via system `AlarmManager` with rising beeps and toast notification even if the launcher is idle or killed.
  - **STOPWATCH:** Digital stopwatch with millisecond precision (`MM:SS.d`). Start/pause and reset.
  - **TIMER:** Countdown timer with seconds duration typed via numeric keypad (up to 9999s). Start/pause countdown and play alarm tone when finished ("TIME'S UP").

### Keys used
- `LEFT / RIGHT`: Switches active tab (CLOCK ↔ ALARM ↔ STOPWATCH ↔ TIMER).
- `CENTER / OK / ENTER`:
  - On **ALARM** tab: Toggles alarm ON/OFF (once time is set).
  - On **STOPWATCH** tab: Starts or pauses the stopwatch.
  - On **TIMER** tab: Starts or pauses the timer countdown.
- `Digits 0–9`:
  - On **ALARM** tab: Types 4 digits (HHMM) to set alarm time (automatically saves & arms alarm upon 4th digit).
  - On **STOPWATCH** tab: `0` key resets stopwatch to `00:00.0`.
  - On **TIMER** tab: Types duration in seconds before starting countdown.
- `* (Star Key)`: Clears typed digit buffer on ALARM and TIMER tabs.
- `BACK` or `MENU`: Exits Clock app and returns to App Menu / previous view.
