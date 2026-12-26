package com.nothing.dumb.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.role.RoleManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The HOME activity. Owns three modes:
 * IDLE (clock) -> MENU (3x4 grid) -> CONTEXT (popup list overlay).
 *
 * Physical key map (from getevent analysis of this device):
 *   d-pad        -> DPAD_*        move focus
 *   left softkey -> KEYCODE_MENU  context menu
 *   center       -> DPAD_CENTER   select / confirm
 *   right softkey-> KEYCODE_BACK  back
 *   green call   -> KEYCODE_CALL  dialer
 */
public class LauncherActivity extends Activity {

    private enum Mode {IDLE, MENU, CONTEXT, T9, NOTIF, SETTINGS, LOCAL, INTRO}

    private static final int REQ_INTRO_PERM = 500;
    private static final int REQ_HOME_ROLE = 501;
    private static final int REQ_WALLPAPER = 502;

    private final Handler main = new Handler(Looper.getMainLooper());
    private IdleView idleView;
    private MenuView menuView;
    private ContextMenuView contextView;
    private T9SearchView t9View;
    private NotificationCenterView notifCenter;
    private SettingsView settingsView;
    private IntroView introView;
    private Mode introReturn = Mode.IDLE;   // where to go when the tour ends
    private CalculatorView calculatorView;
    private NotesView notesView;
    private TasksView tasksView;
    private WeatherView weatherView;
    private SnakeView snakeView;
    private MusicView musicView;
    private ContactsView contactsView;
    private CallLogView callLogView;
    private PhotosView photosView;
    private VideoListView videoListView;
    private ClockView clockView;
    private LocalApps.Local currentLocal;
    private Mode mode = Mode.IDLE;
    private Mode prevMode = Mode.IDLE;
    private volatile List<AppInfo> loadedApps = new ArrayList<>();
    private volatile List<AppInfo> shownApps = new ArrayList<>();
    private volatile List<AppInfo> folderApps = new ArrayList<>();
    private volatile List<AppInfo> systemTiles = new ArrayList<>();
    private volatile List<IconPacks.Pack> packList = java.util.Collections.emptyList();
    private java.util.Set<String> favSet = java.util.Collections.<String>emptySet();
    private int unseenCount = 0;
    private TelephonyManager telephony;
    private TelephonyManager simTelephony; // active-subscription instance

    // context menu state: 0 = app menu, 1 = speed-dial digit picker,
    // 2 = hidden-apps unhide picker
    private int contextKind = 0;
    private AppInfo speedDigitApp;
    private List<String> hiddenList = new ArrayList<>();
    private List<AppInfo> shortcutPickerApps = new ArrayList<>();
    private String hiddenActionPkg;
    private String introPermLabel = "Permission";

    // center-key long-press tracking (no ACTION_LONG_PRESS on this kernel mapping,
    // so we detect holds via event repeat counts and act on key-up)
    private boolean centerLong = false;
    // set when a sub-view (context menu, T9, shade, settings) consumed the center
    // key-DOWN; its key-UP must then be swallowed instead of triggering the
    // grid/idle center action
    private boolean suppressCenterUp = false;

    private final PhoneStateListener phoneListener = new PhoneStateListener() {
        @Override
        public void onSignalStrengthsChanged(SignalStrength s) {
            idleView.setSignal(s == null ? 0 : bestSignalLevel(s));
        }

        @Override
        public void onServiceStateChanged(ServiceState st) {
            idleView.setServiceOk(st != null
                    && st.getState() == ServiceState.STATE_IN_SERVICE);
        }
    };

    private final BroadcastReceiver notifReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (NotificationListener.ACTION_POSTED.equals(intent.getAction())) {
                String label = intent.getStringExtra(NotificationListener.EXTRA_LABEL);
                unseenCount++;
                idleView.showBanner(label);
                idleView.setUnseen(true);
            }
            if (mode == Mode.NOTIF) notifCenter.refresh();
        }
    };

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean chg = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;
            if (level >= 0 && scale > 0) {
                idleView.setBattery(level * 100 / scale, chg);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        GlyphIcons.init(this);
        setContentView(R.layout.activity_launcher);

        idleView = findViewById(R.id.idleView);
        menuView = findViewById(R.id.menuView);
        contextView = findViewById(R.id.contextView);
        t9View = findViewById(R.id.t9View);
        notifCenter = findViewById(R.id.notifCenter);
        settingsView = findViewById(R.id.settingsView);
        introView = findViewById(R.id.introView);
        calculatorView = findViewById(R.id.calculatorView);
        notesView = findViewById(R.id.notesView);
        tasksView = findViewById(R.id.tasksView);
        weatherView = findViewById(R.id.weatherView);
        snakeView = findViewById(R.id.snakeView);
        musicView = findViewById(R.id.musicView);
        contactsView = findViewById(R.id.contactsView);
        callLogView = findViewById(R.id.callLogView);
        photosView = findViewById(R.id.photosView);
        videoListView = findViewById(R.id.videoListView);
        clockView = findViewById(R.id.clockView);
        menuView.setVisibility(View.GONE);
        contextView.setVisibility(View.GONE);
        t9View.setVisibility(View.GONE);
        notifCenter.setVisibility(View.GONE);
        settingsView.setVisibility(View.GONE);
        introView.setVisibility(View.GONE);
        calculatorView.setVisibility(View.GONE);
        notesView.setVisibility(View.GONE);
        tasksView.setVisibility(View.GONE);
        weatherView.setVisibility(View.GONE);
        snakeView.setVisibility(View.GONE);
        musicView.setVisibility(View.GONE);
        contactsView.setVisibility(View.GONE);
        callLogView.setVisibility(View.GONE);
        photosView.setVisibility(View.GONE);
        videoListView.setVisibility(View.GONE);
        clockView.setVisibility(View.GONE);
        Runnable close = new Runnable() {
            @Override
            public void run() {
                closeLocal();
            }
        };
        calculatorView.setOnClose(close);
        notesView.setOnClose(close);
        tasksView.setOnClose(close);
        weatherView.setOnClose(close);
        snakeView.setOnClose(close);
        musicView.setOnClose(close);
        contactsView.setOnClose(close);
        callLogView.setOnClose(close);
        photosView.setOnClose(close);
        videoListView.setOnClose(close);
        clockView.setOnClose(close);

        idleView.setCallbacks(new IdleView.Callbacks() {
            @Override
            public void onOpenMenu() {
                if (mode == Mode.IDLE) showMenu();
            }

            @Override
            public void onOpenNotif() {
                if (mode == Mode.IDLE) openNotificationCenter();
            }
        });
        menuView.setCallbacks(new MenuView.Callbacks() {
            @Override
            public void onLaunch(AppInfo app) {
                launchApp(app);
            }

            @Override
            public void onOpenContext() {
                if (mode == Mode.MENU) openGlobalContext();
            }

            @Override
            public void onBack() {
                if (mode != Mode.MENU) return;
                if (menuView.isReorder()) {
                    menuView.exitReorder();
                } else if (menuView.isInFolder()) {
                    menuView.exitFolder();
                } else {
                    showIdle();
                }
            }

            @Override
            public void onOrderChanged() {
                List<AppInfo> shown = menuView.appsList();
                // Full order = the reordered (possibly favorites-only) list first,
                // then everything not currently shown (dumb mode hides the rest).
                List<String> fullOrder = new ArrayList<>();
                for (AppInfo a : shown) fullOrder.add(a.packageName);
                for (AppInfo a : loadedApps) {
                    if (!fullOrder.contains(a.packageName)) fullOrder.add(a.packageName);
                }
                SettingsStore.setAppOrder(LauncherActivity.this, fullOrder);
                // rebuild loadedApps to match the new order
                List<AppInfo> rebuilt = new ArrayList<>();
                for (String pkg : fullOrder) {
                    for (AppInfo a : loadedApps) {
                        if (a.packageName.equals(pkg)) {
                            rebuilt.add(a);
                            break;
                        }
                    }
                }
                loadedApps = rebuilt;
                shownApps = shown;
                if (!SettingsStore.dumbMode(LauncherActivity.this)) {
                    t9View.setApps(rebuilt);
                }
            }
        });
        contextView.setCallbacks(new ContextMenuView.Callbacks() {
            @Override
            public void onDismiss() {
                closeContext();
            }

            @Override
            public void onSelect(int index, String item) {
                handleContextItem(index, item);
            }
        });
        t9View.setCallbacks(new T9SearchView.Callbacks() {
            @Override
            public void onLaunch(AppInfo app) {
                closeT9();
                launchApp(app);
            }

            @Override
            public void onDismiss() {
                closeT9();
            }
        });
        notifCenter.setCallbacks(new NotificationCenterView.Callbacks() {
            @Override
            public void onDismiss() {
                closeNotificationCenter();
            }

            @Override
            public void onLaunchApp(String pkg) {
                closeNotificationCenter();
                launchByPackage(pkg);
            }

            @Override
            public void onOpenSettings() {
                closeNotificationCenter();
                openSettings();
            }
        });
        settingsView.setCallbacks(new SettingsView.Callbacks() {
            @Override
            public void onSelect(int index) {
                handleSettingsSelect(index);
            }

            @Override
            public void onExit() {
                closeSettings();
            }
        });
        introView.setCallbacks(new IntroView.Callbacks() {
            @Override
            public void onFinish() {
                closeIntro();
            }

            @Override
            public String permissionStatus(int row) {
                switch (row) {
                    case 0:
                        return notifAccessGranted() ? "On" : "Off";
                    case 1:
                        return SettingsStore.screenTime(LauncherActivity.this)
                                ? (usageAccessGranted() ? "On" : "Pending") : "Off";
                    case 2:
                        return hasPermission(Manifest.permission.READ_CONTACTS) ? "On" : "Off";
                    case 3:
                        return hasPermission(Manifest.permission.READ_CALL_LOG) ? "On" : "Off";
                    case 4:
                        return hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                                ? "On" : "Off";
                    default:
                        return isDefaultHome() ? "On" : "Off";
                }
            }

            @Override
            public void onPermission(int row) {
                switch (row) {
                    case 0:
                        if (notifAccessGranted()) {
                            Toast.makeText(LauncherActivity.this, "Notifications: On",
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            startActivity(new Intent(
                                    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                        }
                        break;
                    case 1:
                        toggleScreenTime();
                        break;
                    case 2:
                        requestIntroPermission(Manifest.permission.READ_CONTACTS, "Contacts");
                        break;
                    case 3:
                        requestIntroPermission(Manifest.permission.READ_CALL_LOG, "Call log");
                        break;
                    case 4:
                        requestIntroPermission(
                                Manifest.permission.READ_EXTERNAL_STORAGE, "Storage");
                        break;
                    default:
                        requestDefaultHome();
                        break;
                }
            }
        });

        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registerReceiver(notifReceiver, new IntentFilter(NotificationListener.ACTION_POSTED));
        registerReceiver(notifReceiver, new IntentFilter(NotificationListener.ACTION_CHANGED));
        telephony = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        if (telephony != null) {
            // dual-SIM MTK devices: the default TelephonyManager can report
            // the wrong SIM slot, so listen on the active voice subscription
            int subId = android.telephony.SubscriptionManager.getDefaultVoiceSubscriptionId();
            if (subId == android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                subId = android.telephony.SubscriptionManager.getDefaultDataSubscriptionId();
            }
            simTelephony = (subId != android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                    ? telephony.createForSubscriptionId(subId) : telephony;
            simTelephony.listen(phoneListener,
                    PhoneStateListener.LISTEN_SIGNAL_STRENGTHS
                            | PhoneStateListener.LISTEN_SERVICE_STATE);
        }
        int wp = SettingsStore.wallpaper(this);
        if (wp == 3) {
            if (Ui.hasCustomWallpaper(this)) Ui.loadCustomWallpaper(this);
            else {
                wp = 0;
                SettingsStore.setWallpaper(this, 0);
            }
        }
        Ui.setWallpaper(wp);
        menuView.setListMode(SettingsStore.listView(this));
        loadApps();
        findIconPacks();
        if (!SettingsStore.introSeen(this)) {
            SettingsStore.setIntroSeen(this, true);   // show it once
            openIntro(Mode.IDLE);
        }
        // Force full-screen mode on launch
        hideSystemBars();
    }

    /** Hides the status bar and navigation bar for a true full-screen launcher. */
    private void hideSystemBars() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    /** Keeps the system bars hidden even after interacting with dialogs/notifications. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // back from a system settings screen opened by the intro or settings
        if (mode == Mode.INTRO) introView.refresh();
        else if (mode == Mode.SETTINGS) settingsView.refresh(buildSettingsItems());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (mode == Mode.INTRO) {
            introView.refresh();
            if (grantResults.length > 0) {
                boolean granted = grantResults[0] == PackageManager.PERMISSION_GRANTED;
                Toast.makeText(this, introPermLabel + (granted ? ": On" : ": Off"),
                        Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (mode == Mode.LOCAL && currentLocal instanceof LocalApps.LocalExtras) {
            ((LocalApps.LocalExtras) currentLocal)
                    .onPermissionsResult(grantResults.length > 0
                            && grantResults[0] == PackageManager.PERMISSION_GRANTED);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_HOME_ROLE) {
            boolean on = isDefaultHome();
            Toast.makeText(this, "Set as home: " + (on ? "On" : "Off"),
                    Toast.LENGTH_SHORT).show();
            if (mode == Mode.INTRO) introView.refresh();
            else if (mode == Mode.SETTINGS) settingsView.refresh(buildSettingsItems());
            return;
        }
        if (requestCode == REQ_WALLPAPER) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                final Uri uri = data.getData();
                final Context app = getApplicationContext();
                Toast.makeText(this, "Setting wallpaper\u2026", Toast.LENGTH_SHORT).show();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final boolean ok = Ui.saveCustomWallpaper(app, uri);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (ok) {
                                    Ui.loadCustomWallpaper(LauncherActivity.this);
                                    SettingsStore.setWallpaper(LauncherActivity.this, 3);
                                    Ui.setWallpaper(3);
                                    refreshWallpaperViews();
                                    Toast.makeText(LauncherActivity.this,
                                            "Wallpaper: Custom", Toast.LENGTH_SHORT).show();
                                } else {
                                    Toast.makeText(LauncherActivity.this,
                                            "Couldnt load image", Toast.LENGTH_SHORT).show();
                                }
                                if (mode == Mode.SETTINGS) {
                                    settingsView.refresh(buildSettingsItems());
                                }
                            }
                        });
                    }
                }).start();
            }
            return;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (currentLocal instanceof LocalApps.LocalExtras) {
            try {
                ((LocalApps.LocalExtras) currentLocal).onActivityDestroy();
            } catch (Exception ignored) {
            }
        }
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Exception ignored) {
        }
        try {
            unregisterReceiver(notifReceiver);
        } catch (Exception ignored) {
        }
        if (telephony != null) {
            TelephonyManager sim = (simTelephony != null) ? simTelephony : telephony;
            sim.listen(phoneListener, PhoneStateListener.LISTEN_NONE);
        }
    }

    /** HOME pressed again while we are running -> reset to the idle clock. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        stopLocal();
        contextView.close();
        t9View.close();
        notifCenter.close();
        settingsView.close();
        introView.close();
        showIdle();
    }

    private void loadApps() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppInfo> apps = AppRepository.loadApps(LauncherActivity.this);
                // built-ins ride along as regular grid entries ("local:" pkgs)
                LocalApps.addBuiltIns(apps);
                applyOrder(apps);
                // S30-style firmware shortcuts: Camera, Gallery, Videos,
                // Calendar (whichever the phone actually has)
                final List<AppInfo> sys = resolveSystemTiles();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        systemTiles = sys;
                        loadedApps = apps;
                        applyAppMode();
                        regenerateIcons();
                    }
                });
            }
        }).start();
    }

    /** Firmware app tiles, resolved against standard intents. */
    private List<AppInfo> resolveSystemTiles() {
        List<AppInfo> out = new ArrayList<>();
        android.content.pm.PackageManager pm = getPackageManager();
        AppInfo cam = systemTile(pm, new Intent(
                android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        if (cam != null) {
            cam.sysKind = "camera";
            out.add(cam);
        }
        AppInfo gal = systemTile(pm, new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_APP_GALLERY));
        if (gal != null && !dupOf(out, gal)) {
            gal.sysKind = "gallery";
            out.add(gal);
        }
        AppInfo vid = systemTile(pm, new Intent(Intent.ACTION_MAIN)
                .addCategory("android.intent.category.APP_VIDEO"));
        if (vid != null && !dupOf(out, vid)) {
            vid.sysKind = "video";
            out.add(vid);
        }
        AppInfo cal = systemTile(pm, new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_APP_CALENDAR));
        if (cal != null && !dupOf(out, cal)) {
            cal.sysKind = "calendar";
            out.add(cal);
        }
        return out;
    }

    /** True if an already-resolved tile points at the same activity. */
    private static boolean dupOf(List<AppInfo> list, AppInfo a) {
        for (AppInfo x : list) {
            if (x.packageName.equals(a.packageName)) return true;
        }
        return false;
    }

    /** Resolves one probe intent into a pinned tile (null = not present). */
    private AppInfo systemTile(android.content.pm.PackageManager pm,
            Intent probe) {
        try {
            android.content.pm.ResolveInfo ri = pm.resolveActivity(probe,
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            if (ri == null || ri.activityInfo == null) return null;
            if ("android".equals(ri.activityInfo.packageName)) return null;
            AppInfo a = new AppInfo(ri.activityInfo.packageName,
                    ri.loadLabel(pm).toString(), ri.loadIcon(pm));
            a.component = new android.content.ComponentName(
                    ri.activityInfo.packageName, ri.activityInfo.name)
                    .flattenToString();
            return a;
        } catch (Exception e) {
            return null;
        }
    }

    /** Finds installed icon packs off the main thread. */
    private void findIconPacks() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                packList = IconPacks.find(LauncherActivity.this);
            }
        }).start();
    }

    /** Renders every app icon: icon pack if available, else mono/original style. */
    private void regenerateIcons() {
        final boolean mono = SettingsStore.monochromeIcons(this);
        final String pack = SettingsStore.iconPack(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.util.Map<String, String> map = pack.isEmpty()
                        ? java.util.Collections.<String, String>emptyMap()
                        : IconPacks.loadAppfilter(LauncherActivity.this, pack);
                for (AppInfo a : loadedApps) {
                    Bitmap b = null;
                    if (LocalApps.isLocal(a.packageName)) {
                        // built-ins: in-code dot-matrix icon, no pack lookup
                        a.monoIcon = IconUtil.localIcon(a.packageName);
                        continue;
                    }
                    String name = map.get(a.packageName);
                    if (name != null) {
                        b = IconPacks.packIcon(LauncherActivity.this,
                                pack, name, 32, mono);
                    }
                    // monochrome style: well-known apps get a glyph from the
                    // Nothing glyph set, everything else its own silhouette
                    if (b == null && mono) {
                        b = GlyphIcons.forPackage(a.packageName);
                    }
                    if (b == null) b = IconUtil.render(a.icon, 32, mono);
                    a.monoIcon = b;
                }
                // firmware shortcut tiles live outside loadedApps
                for (AppInfo a : systemTiles) {
                    String name = map.get(a.packageName);
                    Bitmap b = null;
                    if (name != null) {
                        b = IconPacks.packIcon(LauncherActivity.this,
                                pack, name, 32, mono);
                    }
                    // monochrome style: firmware shortcuts get the same
                    // dot-matrix line icons as the built-in apps instead of
                    // the phone's own (colored or grey) icons
                    if (b == null && mono && a.sysKind != null) {
                        b = IconUtil.systemIcon(a.sysKind);
                    }
                    if (b == null) b = IconUtil.render(a.icon, 32, mono);
                    a.monoIcon = b;
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        menuView.invalidate();
                    }
                });
            }
        }).start();
    }

    /** Re-renders all icons in the currently selected style. */
    private void setMonochromeIcons(final boolean mono) {
        SettingsStore.setMonochromeIcons(this, mono);
        regenerateIcons();
        Toast.makeText(this, mono ? "Icons: Monochrome" : "Icons: Original",
                Toast.LENGTH_SHORT).show();
    }

    private String iconPackLabel() {
        String cur = SettingsStore.iconPack(this);
        if (cur.isEmpty()) return "Icon pack: None";
        for (IconPacks.Pack p : packList) {
            if (p.pkg.equals(cur)) return "Icon pack: " + p.label;
        }
        return "Icon pack: Other";
    }

    private String wallpaperLabel() {
        switch (SettingsStore.wallpaper(this)) {
            case 1: return "Wallpaper: Gray";
            case 2: return "Wallpaper: Dot grid";
            case 3: return "Wallpaper: Custom";
            default: return "Wallpaper: Black";
        }
    }

    private void cycleIconPack() {
        String cur = SettingsStore.iconPack(this);
        if (packList.isEmpty()) {
            if (!cur.isEmpty()) {
                SettingsStore.setIconPack(this, "");
                regenerateIcons();
            }
            Toast.makeText(this, "No icon packs installed", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> options = new ArrayList<>();
        options.add("");
        for (IconPacks.Pack p : packList) options.add(p.pkg);
        int idx = Math.max(0, options.indexOf(cur));
        String next = options.get((idx + 1) % options.size());
        SettingsStore.setIconPack(this, next);
        regenerateIcons();
        Toast.makeText(this, next.isEmpty() ? "Icon pack: None" : iconPackLabel(),
                Toast.LENGTH_SHORT).show();
    }

    private void cycleWallpaper() {
        int cur = SettingsStore.wallpaper(this);
        int next = (cur >= 2) ? 0 : cur + 1;
        SettingsStore.setWallpaper(this, next);
        Ui.setWallpaper(next);
        refreshWallpaperViews();
        Toast.makeText(this, wallpaperLabel(), Toast.LENGTH_SHORT).show();
    }

    private String wallpaperStyleLabel() {
        switch (SettingsStore.wallpaperStyle(this)) {
            case 0: return "Photo";
            case 1: return "Glyph fine";
            case 3: return "Glyph bold";
            case 4: return "Glyph red";
            case 5: return "Glyph inverted";
            case 6: return "Glyph matrix";
            default: return "Glyph medium";
        }
    }

    private void cycleWallpaperStyle() {
        int next = (SettingsStore.wallpaperStyle(this) + 1) % 7;
        SettingsStore.setWallpaperStyle(this, next);
        if (SettingsStore.wallpaper(this) == 3 && Ui.hasCustomWallpaper(this)) {
            Ui.loadCustomWallpaper(this);
            Ui.setWallpaper(3);
        }
        refreshWallpaperViews();
        Toast.makeText(this, "Wallpaper style: " + wallpaperStyleLabel(),
                Toast.LENGTH_SHORT).show();
    }

    private void refreshWallpaperViews() {
        idleView.invalidate();
        menuView.invalidate();
        settingsView.invalidate();
        if (contextView.getVisibility() == View.VISIBLE) contextView.invalidate();
        if (introView.getVisibility() == View.VISIBLE) introView.invalidate();
    }

    /** Opens the system image picker to choose a custom wallpaper. */
    private void pickCustomWallpaper() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(Intent.createChooser(i, "Pick wallpaper"), REQ_WALLPAPER);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(Intent.ACTION_PICK,
                        android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                startActivityForResult(fallback, REQ_WALLPAPER);
            } catch (Exception e2) {
                Toast.makeText(this, "No image picker found", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void cycleGridStyle() {
        boolean toList = !SettingsStore.listView(this);
        SettingsStore.setListView(this, toList);
        AppInfo keep = menuView.focusedApp();
        menuView.setListMode(toList);
        menuView.focusPackage(keep == null ? null : keep.packageName);
        Toast.makeText(this, toList ? "Grid style: List" : "Grid style: Grid",
                Toast.LENGTH_SHORT).show();
    }

    /** Notes typing language: English <-> Russian. */
    private void cycleTypingLanguage() {
        int lang = SettingsStore.typingLanguage(this) == 1 ? 0 : 1;
        SettingsStore.setTypingLanguage(this, lang);
        Toast.makeText(this,
                (lang == 1) ? "Typing: Russian" : "Typing: English",
                Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- settings

    private void openSettings() {
        mode = Mode.SETTINGS;
        settingsView.open(buildSettingsItems());
    }

    private void closeSettings() {
        settingsView.close();
        // Settings can be opened from the app menu (menu grid underneath)
        // or from the control center (idle clock underneath, menu hidden).
        // Return to whichever view is actually showing so keys match it.
        if (menuView.getVisibility() == View.VISIBLE) {
            mode = Mode.MENU;
        } else {
            showIdle();
        }
    }

    /** Opens the paged tour; {@code back} is the mode to return to afterwards. */
    private void openIntro(Mode back) {
        introReturn = back;
        mode = Mode.INTRO;
        introView.open();
        // Hide the grid and clock so the tour isn't covered up
        idleView.setVisibility(View.GONE);
        menuView.setVisibility(View.GONE);
    }

    private void closeIntro() {
        introView.close();
        mode = introReturn;
        // settingsView was never hidden by openIntro, so it's already visible
        if (mode == Mode.MENU) {
            menuView.setVisibility(View.VISIBLE);
        } else if (mode != Mode.SETTINGS) {
            showIdle();
        }
    }

    private List<String[]> buildSettingsItems() {
        List<String[]> items = new ArrayList<>();
        items.add(new String[]{"Icon style",
                SettingsStore.monochromeIcons(this) ? "Monochrome" : "Original"});

        String packVal = "None";
        String cur = SettingsStore.iconPack(this);
        if (!cur.isEmpty()) {
            packVal = "Custom";
            for (IconPacks.Pack p : packList) {
                if (p.pkg.equals(cur)) {
                    packVal = p.label;
                    break;
                }
            }
        }
        items.add(new String[]{"Icon pack", packVal});

        int w = SettingsStore.wallpaper(this);
        items.add(new String[]{"Wallpaper",
                (w == 1) ? "Gray" : (w == 2) ? "Dot grid"
                        : (w == 3) ? "Custom" : "Black"});
        items.add(new String[]{"Custom wallpaper",
                Ui.hasCustomWallpaper(this) ? "Change" : "Pick image"});
        items.add(new String[]{"Wallpaper style", wallpaperStyleLabel()});
        items.add(new String[]{"Grid style", SettingsStore.listView(this) ? "List" : "Grid"});
        items.add(new String[]{"Navigation mode", navModeLabel()});
        boolean stOn = SettingsStore.screenTime(this);
        items.add(new String[]{"Screen time",
                stOn ? (usageAccessGranted() ? "On" : "Pending") : "Off"});
        items.add(new String[]{"Typing language",
                SettingsStore.typingLanguage(this) == 1 ? "Russian" : "English"});
        items.add(new String[]{"Notifications", notifAccessGranted() ? "On" : "Off"});
        items.add(new String[]{"Set as home", isDefaultHome() ? "On" : "Off"});
        items.add(new String[]{"Dumb mode", SettingsStore.dumbMode(this) ? "On" : "Off"});
        items.add(new String[]{"Hidden apps",
                String.valueOf(SettingsStore.getHidden(this).size())});
        items.add(new String[]{"T9 search", ""});
        items.add(new String[]{"Left shortcut", getAppLabel(SettingsStore.idleLeftPkg(this))});
        items.add(new String[]{"Right shortcut", getAppLabel(SettingsStore.idleRightPkg(this))});
        items.add(new String[]{"Refresh apps", ""});
        items.add(new String[]{"Reset settings", ""});
        items.add(new String[]{"Intro", ""});
        items.add(new String[]{"About", "v0.2"});
        return items;
    }

    private boolean notifAccessGranted() {
        String s = Settings.Secure.getString(getContentResolver(),
                "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    private boolean hasPermission(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    /** True when this launcher is the system's default HOME app. */
    private boolean isDefaultHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                return rm.isRoleHeld(RoleManager.ROLE_HOME);
            }
        }
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager()
                .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null
                && getPackageName().equals(ri.activityInfo.packageName);
    }

    /** Asks the system to make this launcher the default HOME app. */
    private void requestDefaultHome() {
        if (isDefaultHome()) {
            Toast.makeText(this, "Set as home: On", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                startActivityForResult(
                        rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME_ROLE);
                return;
            }
        }
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "Open Settings > Home app", Toast.LENGTH_SHORT).show();
        }
    }

    /** Grants a runtime permission from the intro's ALLOW ACCESS page. */
    private void requestIntroPermission(String permission, String label) {
        if (hasPermission(permission)) {
            Toast.makeText(this, label + ": On", Toast.LENGTH_SHORT).show();
            return;
        }
        introPermLabel = label;
        requestPermissions(new String[]{permission}, REQ_INTRO_PERM);
    }

    private void handleSettingsSelect(int index) {
        switch (index) {
            case 0: // Icon style
                setMonochromeIcons(!SettingsStore.monochromeIcons(this));
                break;
            case 1: // Icon pack
                cycleIconPack();
                break;
            case 2: // Wallpaper
                cycleWallpaper();
                break;
            case 3: // Custom wallpaper
                pickCustomWallpaper();
                break;
            case 4: // Wallpaper style
                cycleWallpaperStyle();
                break;
            case 5: // Grid style
                cycleGridStyle();
                break;
            case 6: // Navigation mode
                cycleNavMode();
                break;
            case 7: // Screen time
                toggleScreenTime();
                break;
            case 8: // Typing language
                cycleTypingLanguage();
                break;
            case 9: // Notifications
                if (notifAccessGranted()) {
                    Toast.makeText(this, "Notifications: On", Toast.LENGTH_SHORT).show();
                } else {
                    startActivity(new Intent(
                            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                }
                break;
            case 10: // Set as home
                requestDefaultHome();
                break;
            case 11: // Dumb mode
                toggleDumbMode();
                break;
            case 12: // Hidden apps
                openHiddenContext();
                break;
            case 13: // T9 search
                closeSettings();
                openT9();
                return;
            case 14: // Left shortcut
                openIdleShortcutPicker(0);
                return;
            case 15: // Right shortcut
                openIdleShortcutPicker(1);
                return;
            case 16: // Refresh apps
                loadApps();
                findIconPacks();
                Toast.makeText(this, "Apps refreshed", Toast.LENGTH_SHORT).show();
                break;
            case 17: // Reset settings
                resetSettings();
                break;
            case 18: // Intro
                closeSettings();
                openIntro(Mode.MENU);
                return;
            case 19: // About
                Toast.makeText(this, "Nothing Dumb v0.3", Toast.LENGTH_SHORT).show();
                break;
            default:
                break;
        }
        settingsView.refresh(buildSettingsItems());
    }

    private String navModeLabel() {
        int m = SettingsStore.navMode(this);
        if (m == SettingsStore.NAV_DPAD) return "D-Pad";
        if (m == SettingsStore.NAV_TOUCH) return "Touch";
        return "Hybrid";
    }

    private void cycleNavMode() {
        int m = SettingsStore.navMode(this);
        int next = (m == SettingsStore.NAV_HYBRID) ? SettingsStore.NAV_DPAD
                : (m == SettingsStore.NAV_DPAD) ? SettingsStore.NAV_TOUCH
                : SettingsStore.NAV_HYBRID;
        SettingsStore.setNavMode(this, next);
        String label = next == SettingsStore.NAV_DPAD ? "D-Pad"
                : next == SettingsStore.NAV_TOUCH ? "Touch" : "Hybrid";
        Toast.makeText(this, "Navigation: " + label, Toast.LENGTH_SHORT).show();
    }

    private void resetSettings() {
        SettingsStore.reset(this);
        Ui.deleteCustomWallpaper(this);
        Ui.setWallpaper(0);
        menuView.setListMode(false);
        loadApps(); // rebuild alphabetical order + regenerate icons
        Toast.makeText(this, "Settings reset", Toast.LENGTH_SHORT).show();
    }

    private void launchApp(AppInfo app) {
        if (LocalApps.OTHER.equals(app.packageName)) {
            // the folder tile: open the "Other Apps" view instead
            if (folderApps.isEmpty()) {
                Toast.makeText(this, "No other apps", Toast.LENGTH_SHORT).show();
            } else {
                menuView.enterFolder();
            }
            return;
        }
        if (app.component != null) {
            // resolved firmware shortcut (Camera, Gallery...): launch the
            // exact activity instead of the package's main one
            try {
                Intent i = new Intent();
                i.setComponent(android.content.ComponentName
                        .unflattenFromString(app.component));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i);
                return;
            } catch (Exception e) {
                Toast.makeText(this, "Cant open app", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        if (LocalApps.isLocal(app.packageName)) {
            openLocalApp(app.packageName);
            return;
        }
        Intent i = getPackageManager().getLaunchIntentForPackage(app.packageName);
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        }
    }

    // ------------------------------------------------------- built-in apps

    /** Opens a built-in ("local:") app full-screen inside the launcher. */
    private void openLocalApp(String pkg) {
        if (mode == Mode.LOCAL) return;
        prevMode = mode;
        mode = Mode.LOCAL;
        menuView.setVisibility(View.GONE);
        idleView.setVisibility(View.GONE);
        suppressCenterUp = true; // eat the release that opened this app
        LocalApps.Local app;
        if (LocalApps.CALCULATOR.equals(pkg)) {
            app = calculatorView;
        } else if (LocalApps.NOTES.equals(pkg)) {
            app = notesView;
        } else if (LocalApps.TASKS.equals(pkg)) {
            app = tasksView;
        } else if (LocalApps.WEATHER.equals(pkg)) {
            app = weatherView;
        } else if (LocalApps.SNAKE.equals(pkg)) {
            app = snakeView;
        } else if (LocalApps.MUSIC.equals(pkg)) {
            app = musicView;
        } else if (LocalApps.CONTACTS.equals(pkg)) {
            app = contactsView;
        } else if (LocalApps.CALLLOG.equals(pkg)) {
            app = callLogView;
        } else if (LocalApps.PHOTOS.equals(pkg)) {
            app = photosView;
        } else if (LocalApps.VIDEO.equals(pkg)) {
            app = videoListView;
        } else if (LocalApps.CLOCK.equals(pkg)) {
            app = clockView;
        } else {
            mode = prevMode;
            restoreModeView();
            return;
        }
        currentLocal = app;
        app.open();
    }

    private void closeLocal() {
        if (currentLocal != null) {
            currentLocal.close();
            currentLocal = null;
        }
        if (prevMode == Mode.IDLE) {
            showIdle();
        } else {
            menuView.setVisibility(View.VISIBLE);
            mode = Mode.MENU;
        }
    }

    /** Brings back whichever full-screen view owns prevMode. */
    private void restoreModeView() {
        switch (prevMode) {
            case IDLE:
                idleView.setVisibility(View.VISIBLE);
                break;
            case MENU:
            case CONTEXT:
            case T9:
            case NOTIF:
            case SETTINGS:
            default:
                menuView.setVisibility(View.VISIBLE);
                break;
        }
    }

    /** Stops any running built-in app (HOME pressed / new intent). */
    private void stopLocal() {
        if (currentLocal != null) {
            currentLocal.close();
            currentLocal = null;
        }
    }

    /** Sorts the freshly-loaded app list: favorites first, then saved grid order. */
    private void applyOrder(List<AppInfo> apps) {
        final List<String> favs = SettingsStore.getFavorites(this);
        final List<String> order = SettingsStore.getAppOrder(this);
        java.util.Collections.sort(apps, (a, b) -> {
            int fa = favs.indexOf(a.packageName);
            int fb = favs.indexOf(b.packageName);
            if (fa >= 0 || fb >= 0) {
                if (fa < 0) return 1;
                if (fb < 0) return -1;
                return fa - fb;
            }
            int ia = order.indexOf(a.packageName);
            int ib = order.indexOf(b.packageName);
            if (ia < 0 && ib < 0) return a.label.compareToIgnoreCase(b.label);
            if (ia < 0) return 1;
            if (ib < 0) return -1;
            return ia - ib;
        });
    }

    /** Refreshes favorites markers and applies dumb mode + app hiding filters. */
    private void applyAppMode() {
        // remember what was focused so a refresh doesn't jump to the first cell
        AppInfo keep = menuView.focusedApp();
        favSet = new java.util.HashSet<>(SettingsStore.getFavorites(this));
        menuView.setStarred(favSet);
        // base list: everything not hidden
        java.util.Set<String> hidden = new java.util.HashSet<>(SettingsStore.getHidden(this));
        List<AppInfo> base = new ArrayList<>();
        for (AppInfo a : loadedApps) {
            if (!hidden.contains(a.packageName)) base.add(a);
        }
        // built-in in-apps are pinned to the front of the grid,
        // always in the same fixed order
        List<AppInfo> pinned = new ArrayList<>();
        for (AppInfo a : base) {
            if (LocalApps.isLocal(a.packageName)) pinned.add(a);
        }
        java.util.Collections.sort(pinned, (a, b) ->
                LocalApps.orderIndex(a.packageName)
                        - LocalApps.orderIndex(b.packageName));
        // every other installed app lives inside the "Other Apps" folder;
        // dumb mode narrows the folder to favorites only
        List<AppInfo> others = new ArrayList<>();
        for (AppInfo a : base) {
            if (LocalApps.isLocal(a.packageName)) continue;
            if (SettingsStore.dumbMode(this)
                    && !favSet.contains(a.packageName)) continue;
            others.add(a);
        }
        // system Gallery / Calendar shortcuts live inside "Other Apps"
        // instead of the pinned grid; swap out any regular entry for the
        // same package so the exact firmware component/icon is used
        for (AppInfo a : systemTiles) {
            if (!inOtherAppsFolder(a)) continue;
            if (hidden.contains(a.packageName)) continue;
            if (SettingsStore.dumbMode(this)
                    && !favSet.contains(a.packageName)) continue;
            int dup = -1;
            for (int i = 0; i < others.size(); i++) {
                if (others.get(i).packageName.equals(a.packageName)) {
                    dup = i;
                    break;
                }
            }
            if (dup >= 0) others.set(dup, a);
            else others.add(a);
        }
        folderApps = others;
        menuView.setFolderApps(others);
        List<AppInfo> shown = new ArrayList<>(pinned);
        for (AppInfo a : systemTiles) {
            if (inOtherAppsFolder(a)) continue;
            if (!hidden.contains(a.packageName)) shown.add(a);
        }
        shown.add(folderTile());
        shownApps = shown;
        menuView.setApps(shown);
        menuView.focusPackage(keep == null ? null : keep.packageName);
        // T9 always searches everything (except hidden apps): it is the
        // escape hatch that finds non-favorites even in dumb mode
        t9View.setApps(base);
    }

    /** True for system shortcuts that belong inside "Other Apps". */
    private static boolean inOtherAppsFolder(AppInfo a) {
        return a != null && ("gallery".equals(a.sysKind)
                || "calendar".equals(a.sysKind));
    }

    /** The synthetic "Other Apps" folder entry at the end of the grid. */
    private AppInfo folderTile() {
        AppInfo t = new AppInfo(LocalApps.OTHER, "Other Apps", null);
        t.monoIcon = IconUtil.localIcon(LocalApps.OTHER);
        return t;
    }

    private void toggleFavorite(AppInfo app) {
        if (app == null) return;
        List<String> favs = new ArrayList<>(SettingsStore.getFavorites(this));
        if (favs.contains(app.packageName)) {
            favs.remove(app.packageName);
            Toast.makeText(this, "Unfavorited", Toast.LENGTH_SHORT).show();
        } else {
            favs.add(app.packageName);
            Toast.makeText(this, "\u2605 Favorite", Toast.LENGTH_SHORT).show();
        }
        SettingsStore.setFavorites(this, favs);
        applyOrder(loadedApps);
        applyAppMode();
    }

    private void toggleHidden(AppInfo app) {
        if (app == null) return;
        List<String> hidden = new ArrayList<>(SettingsStore.getHidden(this));
        if (hidden.contains(app.packageName)) {
            hidden.remove(app.packageName);
            Toast.makeText(this, "Unhidden", Toast.LENGTH_SHORT).show();
        } else {
            hidden.add(app.packageName);
            Toast.makeText(this, "Hidden: " + app.label, Toast.LENGTH_SHORT).show();
        }
        SettingsStore.setHidden(this, hidden);
        applyAppMode();
    }

    /** Unhide picker: lists hidden apps, selecting one restores it. */
    private void openHiddenContext() {
        hiddenList = new ArrayList<>(SettingsStore.getHidden(this));
        if (hiddenList.isEmpty()) {
            Toast.makeText(this, "No hidden apps", Toast.LENGTH_SHORT).show();
            // keep the settings page count in sync when called after the
            // last unhide
            if (mode == Mode.CONTEXT || mode == Mode.SETTINGS) {
                mode = Mode.SETTINGS;
                settingsView.refresh(buildSettingsItems());
            }
            return;
        }
        prevMode = Mode.SETTINGS; // back from the picker returns to settings
        mode = Mode.CONTEXT;
        contextKind = 2;
        List<String> items = new ArrayList<>();
        for (String pkg : hiddenList) {
            String name = pkg;
            for (AppInfo a : loadedApps) {
                if (a.packageName.equals(pkg)) {
                    name = a.label;
                    break;
                }
            }
            items.add(name);
        }
        contextView.open(items);
    }

    private void toggleDumbMode() {
        boolean on = !SettingsStore.dumbMode(this);
        if (on && favSet.isEmpty()) {
            Toast.makeText(this, "Star apps first (\u2605)", Toast.LENGTH_SHORT).show();
            return;
        }
        SettingsStore.setDumbMode(this, on);
        applyAppMode();
        Toast.makeText(this, on ? "Dumb mode: ON" : "Dumb mode: OFF",
                Toast.LENGTH_SHORT).show();
    }

    private void showAppDetails(AppInfo app) {
        if (app == null) return;
        if (LocalApps.isLocal(app.packageName)) {
            // built-ins have no system page; the long-press shortcut just
            // launches them instead
            launchByPackage(app.packageName);
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", app.packageName, null)));
        } catch (Exception e) {
            Toast.makeText(this, "No app info", Toast.LENGTH_SHORT).show();
        }
    }

    /** Launches the app assigned to a digit, returns false if none. */
    private boolean speedDialLaunch(int digit) {
        String pkg = SettingsStore.speedDial(this).get(digit);
        if (pkg == null) return false;
        launchByPackage(pkg);
        return true;
    }

    // ---------------------------------------------------------------- screen time

    private boolean usageAccessGranted() {
        try {
            AppOpsManager appOps =
                    (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Recomputes today's app-usage minutes (background thread) for the idle screen. */
    private void refreshScreenTime() {
        if (!SettingsStore.screenTime(this) || !usageAccessGranted()) {
            idleView.setScreenTime(-1);
            return;
        }
        final long begin = System.currentTimeMillis();
        new Thread(new Runnable() {
            @Override
            public void run() {
                int minutes = -1;
                try {
                    UsageStatsManager usm = (UsageStatsManager)
                            getSystemService(Context.USAGE_STATS_SERVICE);
                    Calendar cal = Calendar.getInstance();
                    cal.set(Calendar.HOUR_OF_DAY, 0);
                    cal.set(Calendar.MINUTE, 0);
                    cal.set(Calendar.SECOND, 0);
                    cal.set(Calendar.MILLISECOND, 0);
                    List<UsageStats> stats = usm.queryUsageStats(
                            UsageStatsManager.INTERVAL_DAILY,
                            cal.getTimeInMillis(), System.currentTimeMillis());
                    long total = 0;
                    if (stats != null) {
                        for (UsageStats s : stats) {
                            // don't count staring at our own clock screen
                            if (getPackageName().equals(s.getPackageName())) continue;
                            total += Math.max(0, s.getTotalTimeInForeground());
                        }
                    }
                    minutes = (int) (total / 60000);
                } catch (Exception ignored) {
                }
                final int m = minutes;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        idleView.setScreenTime(m);
                    }
                });
            }
        }).start();
    }

    /** Keeps the idle counter fresh while the clock is on screen. */
    private final Runnable screenTimeTick = new Runnable() {
        @Override
        public void run() {
            if (mode != Mode.IDLE) return; // stops the loop until idle returns
            refreshScreenTime();
            main.postDelayed(this, 30000);
        }
    };

    private String getAppLabel(String pkg) {
        if (pkg == null) return "None";
        for (AppInfo a : loadedApps) if (a.packageName.equals(pkg)) return a.label;
        for (AppInfo a : systemTiles) if (a.packageName.equals(pkg)) return a.label;
        return "Unknown";
    }

    private void openIdleShortcutPicker(int which) {
        shortcutPickerApps = new ArrayList<>(loadedApps);
        shortcutPickerApps.addAll(systemTiles);
        List<String> labels = new ArrayList<>();
        for (AppInfo a : shortcutPickerApps) labels.add(a.label);
        prevMode = Mode.SETTINGS;
        mode = Mode.CONTEXT;
        contextKind = 4 + which; // 4 = left, 5 = right
        contextView.open(labels);
    }

    private void launchIdleShortcut(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        if (LocalApps.isLocal(pkg)) {
            openLocalApp(pkg);
        } else {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i);
            }
        }
    }

    private void toggleScreenTime() {
        boolean on = !SettingsStore.screenTime(this);
        if (on && !usageAccessGranted()) {
            SettingsStore.setScreenTime(this, true);
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "No usage access screen", Toast.LENGTH_SHORT).show();
            }
            Toast.makeText(this, "Grant usage access", Toast.LENGTH_LONG).show();
            return;
        }
        SettingsStore.setScreenTime(this, on);
        if (on) {
            main.postDelayed(screenTimeTick, 30000);
            refreshScreenTime();
        } else {
            idleView.setScreenTime(-1);
        }
        Toast.makeText(this, on ? "Screen time: On" : "Screen time: Off",
                Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- modes

    private void showMenu() {
        mode = Mode.MENU;
        unseenCount = 0;
        idleView.setUnseen(false);
        idleView.setVisibility(View.GONE);
        menuView.setVisibility(View.VISIBLE);
    }

    private void openT9() {
        mode = Mode.T9;
        idleView.setVisibility(View.GONE);
        menuView.setVisibility(View.VISIBLE);
        t9View.open();
    }

    private void closeT9() {
        t9View.close();
        mode = Mode.MENU;
    }

    private void showIdle() {
        mode = Mode.IDLE;
        menuView.setVisibility(View.GONE);
        idleView.setVisibility(View.VISIBLE);
        refreshScreenTime();
        // restart the 30 s refresh loop (it stops itself when leaving idle)
        main.removeCallbacks(screenTimeTick);
        main.postDelayed(screenTimeTick, 30000);
    }

    private void openNotificationCenter() {
        mode = Mode.NOTIF;
        unseenCount = 0;
        idleView.setUnseen(false);
        notifCenter.open();
    }

    private void closeNotificationCenter() {
        notifCenter.close();
        mode = Mode.IDLE;
    }

    private void launchByPackage(String pkg) {
        if (LocalApps.isLocal(pkg)) {
            openLocalApp(pkg);
            return;
        }
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        }
    }

    /** Global launcher settings (Left Softkey). */
    private void openGlobalContext() {
        prevMode = mode;
        mode = Mode.CONTEXT;
        contextKind = 0;
        List<String> items = new ArrayList<>();
        items.add("Reorder");
        items.add("Dumb mode: " + (SettingsStore.dumbMode(this) ? "On" : "Off"));
        items.add(SettingsStore.monochromeIcons(this)
                ? "Icon style: Monochrome" : "Icon style: Original");
        items.add(iconPackLabel());
        items.add(wallpaperLabel());
        items.add("Custom wallpaper\u2026");
        items.add("T9 search");
        items.add("Settings");
        contextView.open(items);
    }

    /** Per-app actions (Long-press Center). */
    private void openAppContext() {
        AppInfo f = menuView.focusedApp();
        // Don't open the app context menu for the "Other Apps" folder tile
        if (f == null || LocalApps.OTHER.equals(f.packageName)) {
            Toast.makeText(this, "Select an app first", Toast.LENGTH_SHORT).show();
            return;
        }
        prevMode = mode;
        mode = Mode.CONTEXT;
        contextKind = 0;
        List<String> items = new ArrayList<>();
        items.add(favSet.contains(f.packageName) ? "\u2606 Unfavorite" : "\u2605 Favorite");
        items.add("Speed dial\u2026");
        items.add("App info");
        items.add("Hide app");
        items.add("Uninstall");
        contextView.open(items);
    }

    /** Digit picker for assigning the focused app to keys 2-9. */
    private void openSpeedDialContext(AppInfo app) {
        if (app == null) return;
        mode = Mode.CONTEXT;
        contextKind = 1;
        speedDigitApp = app;
        java.util.Map<Integer, String> sd = SettingsStore.speedDial(this);
        List<String> items = new ArrayList<>();
        for (int d = 2; d <= 9; d++) {
            String name = "\u2014"; // em dash = unassigned
            String pkg = sd.get(d);
            if (pkg != null) {
                for (AppInfo a : loadedApps) {
                    if (a.packageName.equals(pkg)) {
                        name = a.label;
                        break;
                    }
                }
            }
            items.add(d + ": " + name);
        }
        contextView.open(items);
    }

    private void closeContext() {
        contextView.close();
        mode = prevMode;
    }

    private void handleContextItem(int index, String item) {
        AppInfo focused = menuView.focusedApp();
        closeContext();
        if (contextKind == 1) {
            // speed-dial picker: rows are digits 2..9 in order
            if (speedDigitApp != null) {
                int digit = 2 + index;
                SettingsStore.setSpeedDial(this, digit, speedDigitApp.packageName);
                Toast.makeText(this, digit + " \u2192 " + speedDigitApp.label,
                        Toast.LENGTH_SHORT).show();
            }
            speedDigitApp = null;
            contextKind = 0;
            return;
        }
        if (contextKind == 2) {
            // unhide picker: choosing an app opens a small action menu
            contextKind = 0;
            String pkg = (index < hiddenList.size()) ? hiddenList.get(index) : null;
            if (pkg != null) {
                hiddenActionPkg = pkg;
                mode = Mode.CONTEXT;
                contextKind = 3;
                List<String> opts = new ArrayList<>();
                opts.add("Open app");
                opts.add("Unhide");
                contextView.open(opts);
            }
            return;
        }
        if (contextKind == 4) {
            AppInfo app = shortcutPickerApps.get(index);
            SettingsStore.setIdleLeftPkg(this, app.packageName);
            contextKind = 0;
            mode = Mode.SETTINGS;
            settingsView.refresh(buildSettingsItems());
            return;
        }
        if (contextKind == 5) {
            AppInfo app = shortcutPickerApps.get(index);
            SettingsStore.setIdleRightPkg(this, app.packageName);
            contextKind = 0;
            mode = Mode.SETTINGS;
            settingsView.refresh(buildSettingsItems());
            return;
        }
        if (contextKind == 3) {
            // hidden-app action menu: 0 = open, 1 = unhide
            contextKind = 0;
            String pkg = hiddenActionPkg;
            hiddenActionPkg = null;
            if (pkg == null) return;
            if (index == 0) {
                launchByPackage(pkg);
                return;
            }
            List<String> hidden = new ArrayList<>(SettingsStore.getHidden(this));
            hidden.remove(pkg);
            SettingsStore.setHidden(this, hidden);
            Toast.makeText(this, "Unhidden", Toast.LENGTH_SHORT).show();
            applyAppMode();
            // reopen the picker so several apps can be managed in one go;
            // if the list is now empty it just toasts and returns to settings
            openHiddenContext();
            return;
        }
        contextKind = 0;
        if (item.startsWith("Icon pack:")) {
            cycleIconPack();
            return;
        }
        if (item.startsWith("Wallpaper:")) {
            cycleWallpaper();
            return;
        }
        if (item.equals("Custom wallpaper\u2026")) {
            pickCustomWallpaper();
            return;
        }
        if (item.startsWith("Dumb mode:")) {
            toggleDumbMode();
            return;
        }
        switch (item) {
            case "\u2605 Favorite":
            case "\u2606 Unfavorite":
                toggleFavorite(focused);
                break;
            case "Speed dial\u2026":
                openSpeedDialContext(focused);
                break;
            case "App info":
                showAppDetails(focused);
                break;
            case "Hide app":
                toggleHidden(focused);
                break;
            case "Uninstall":
                try {
                    Intent intent = new Intent(Intent.ACTION_DELETE);
                    intent.setData(Uri.fromParts("package", focused.packageName, null));
                    startActivity(intent);
                } catch (Exception e) {
                    Toast.makeText(this, "Cannot uninstall", Toast.LENGTH_SHORT).show();
                }
                break;
            case "T9 search":
                openT9();
                break;
            case "Reorder":
                menuView.startReorder();
                break;
            case "Settings":
                openSettings();
                break;
            case "Icon style: Monochrome":
            case "Icon style: Original":
                setMonochromeIcons(!SettingsStore.monochromeIcons(this));
                break;
            default:
                Toast.makeText(this, "Coming soon", Toast.LENGTH_SHORT).show();
                break;
        }
    }

    // ---------------------------------------------------------------- input

    /**
     * Navigation modes: D-Pad swallows all touches, Touch ignores launcher
     * keys (built-in mini apps still need their keypad), Hybrid allows both.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (SettingsStore.navMode(this) == SettingsStore.NAV_DPAD) {
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean keysDisabledForTouchMode() {
        return SettingsStore.navMode(this) == SettingsStore.NAV_TOUCH
                && mode != Mode.LOCAL;
    }

    private static boolean isLauncherKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_MENU
                || keyCode == KeyEvent.KEYCODE_BACK
                || keyCode == KeyEvent.KEYCODE_CALL
                || (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9);
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keysDisabledForTouchMode() && isLauncherKey(keyCode)) return true;
        boolean center = isCenterKey(keyCode);
        // overlays must not act on the center key's auto-repeats: one hold
        // would otherwise fire a select per repeat (e.g. unhide a whole
        // list, toggle a tile dozens of times)
        boolean centerRepeat = center && event.getRepeatCount() > 0;
        switch (mode) {
            case IDLE:
                return onIdleKey(keyCode, event);
            case MENU:
                return onMenuKey(keyCode, event);
            case CONTEXT: {
                if (centerRepeat) return true;
                boolean handled = contextView.onKey(keyCode);
                if (handled && center) suppressCenterUp = true;
                return handled;
            }
            case T9: {
                if (centerRepeat) return true;
                boolean handled = t9View.onKey(keyCode);
                if (handled && center) suppressCenterUp = true;
                return handled;
            }
            case NOTIF: {
                if (centerRepeat) return true;
                boolean handled = notifCenter.onKey(keyCode);
                if (handled && center) suppressCenterUp = true;
                return handled;
            }
            case SETTINGS: {
                if (centerRepeat) return true;
                boolean handled = settingsView.onKey(keyCode);
                if (handled && center) suppressCenterUp = true;
                return handled;
            }
            case INTRO: {
                if (centerRepeat) return true;
                boolean handled = introView.onKey(keyCode);
                if (handled && center) suppressCenterUp = true;
                return handled;
            }
            case LOCAL: {
                // built-in apps manage their own hold/repeat semantics
                // (hold center = clear / newline; long-press center in menu
                // etc. is handled inside the view)
                if (currentLocal == null) return true;
                boolean handled = currentLocal.onKey(keyCode, event);
                // If the app closed itself (e.g. Options -> Exit selected with
                // Center), swallow the matching Center release so it doesn't
                // immediately launch the focused app from the menu underneath.
                if (handled && center && mode != Mode.LOCAL) suppressCenterUp = true;
                return handled;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private static boolean isCenterKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER;
    }

    /**
     * This MTK 8.1 build's getLevel() under-reports when camped on LTE
     * (the GSM fallback value dominates), so the bars read far too low.
     * The LTE RSRP inside SignalStrength.toString() is correct, so derive
     * the level from it when present; otherwise use getLevel().
     */
    private static int bestSignalLevel(SignalStrength s) {
        int fallback = s.getLevel();
        String raw = null;
        try {
            raw = s.toString().trim();
            // strip a possible "MtkSignalStrength:"/"SignalStrength:" prefix
            // so field indices match the documented order
            int ci = raw.indexOf(": ");
            String body = (ci >= 0) ? raw.substring(ci + 2) : raw;
            String[] t = body.split(" ");
            if (t.length > 8) {
                int rsrp = Integer.parseInt(t[8].trim());
                // rsrp in dBm, or Integer.MAX_VALUE when unknown
                if (rsrp < 0) {
                    int lvl;
                    if (rsrp >= -95) lvl = 4;
                    else if (rsrp >= -105) lvl = 3;
                    else if (rsrp >= -115) lvl = 2;
                    else if (rsrp >= -125) lvl = 1;
                    else lvl = 0;
                    android.util.Log.i("IdleSignal",
                            "rsrp=" + rsrp + " -> " + lvl + " bars (getLevel()="
                                    + fallback + ")");
                    return lvl;
                }
            }
        } catch (Exception ignored) {
        }
        android.util.Log.i("IdleSignal", "fallback=" + fallback + " raw=" + raw);
        return fallback;
    }

    private boolean onIdleKey(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                openNotificationCenter();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                showMenu();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                launchIdleShortcut(SettingsStore.idleLeftPkg(this));
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                launchIdleShortcut(SettingsStore.idleRightPkg(this));
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (event.getRepeatCount() == 0) {
                    centerLong = false;
                    suppressCenterUp = false;
                } else {
                    centerLong = true;
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                openNotificationCenter();
                return true;
            case KeyEvent.KEYCODE_CALL:
                startActivity(new Intent(Intent.ACTION_DIAL));
                return true;
            case KeyEvent.KEYCODE_BACK:
                return true;
        }
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9
                && event.getRepeatCount() == 0) {
            speedDialLaunch(keyCode - KeyEvent.KEYCODE_0);
            return true;
        }
        return false;
    }

    /** Center-key release: short press vs. long-press action (tracked in onKeyDown). */
    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keysDisabledForTouchMode() && isLauncherKey(keyCode)) {
            suppressCenterUp = false;
            centerLong = false;
            return true;
        }
        // a press consumed by an overlay must be swallowed even if that
        // press launched us into a local app (mode changed in between)
        if (suppressCenterUp) {
            suppressCenterUp = false;
            return true;
        }
        if (mode == Mode.LOCAL && currentLocal != null) {
            return currentLocal.onKeyUp(keyCode, event);
        }
        if (!isCenterKey(keyCode)) return super.onKeyUp(keyCode, event);

        switch (mode) {
            case MENU:
                if (menuView.isReorder()) {
                    menuView.launch(); // pick/drop, long-press means nothing here
                } else if (centerLong) {
                    openAppContext(); // Long-press Center -> Open App Context Menu
                } else {
                    menuView.launch();
                }
                return true;
            case IDLE:
                if (centerLong) {
                    toggleDumbMode();
                } else {
                    showMenu();
                }
                return true;
            default:
                return super.onKeyUp(keyCode, event);
        }
    }

    private boolean onMenuKey(int keyCode, KeyEvent event) {
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            openT9();
            t9View.append(keyCode - KeyEvent.KEYCODE_0);
            return true;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                menuView.move(keyCode);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // short press = launch, hold = app context (both on key-up)
                if (event.getRepeatCount() == 0) {
                    centerLong = false;
                    suppressCenterUp = false; // our key-up will handle it
                } else {
                    centerLong = true;
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                openGlobalContext();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (menuView.isReorder()) {
                    menuView.exitReorder();
                } else if (menuView.isInFolder()) {
                    menuView.exitFolder();
                } else {
                    showIdle();
                }
                return true;
        }
        return false;
    }
}
