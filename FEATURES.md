# Features

## Home screen

### What it can do
- **Status Bar Display:** Shows signal strength bars (0–4 derived from LTE RSRP or modem signal), network service status, top-center digital time, battery percentage with icon (blinking animation while charging, red when battery ≤15%), unseen notification dot indicator, and a 3-second popup banner for incoming notifications.
- **Clock & Date:** Displays large NDot matrix time (HH:mm) and date (EEEE dd.MM) in Nothing OS dot-matrix style.
- **Screen Time Counter:** Displays daily screen time app usage ("USED XH YM" or "USED XM"), excluding launcher foreground time, when enabled in settings.
- **Visual Motifs & Themes:** Renders Nothing OS aesthetic with dark background (supports Black, Gray, or Dot grid wallpaper options), 5-dot decorative motif, dotted line dividers, and softkey bar hints (Hamburger icon for Left Softkey, SELECT for Center, Chevron for Right Softkey).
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
- **App Displays:** Displays grid/list of pinned built-in apps (Calculator, Notes, Snake, Music, Contacts, Call Log, Photos, Video, Clock), resolved system/firmware shortcuts (Camera, Gallery, Video, Calendar), and the synthetic "Other Apps" folder tile for non-pinned installed apps.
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
