package com.nothing.dumb.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.PhoneStateListener;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.util.ArrayList;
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

    private enum Mode {IDLE, MENU, CONTEXT, T9, NOTIF, SETTINGS}

    private final Handler main = new Handler(Looper.getMainLooper());
    private IdleView idleView;
    private MenuView menuView;
    private ContextMenuView contextView;
    private T9SearchView t9View;
    private NotificationCenterView notifCenter;
    private SettingsView settingsView;
    private Mode mode = Mode.IDLE;
    private Mode prevMode = Mode.IDLE;
    private volatile List<AppInfo> loadedApps = new ArrayList<>();
    private volatile List<IconPacks.Pack> packList = java.util.Collections.emptyList();
    private int unseenCount = 0;
    private TelephonyManager telephony;

    private final PhoneStateListener phoneListener = new PhoneStateListener() {
        @Override
        public void onSignalStrengthsChanged(SignalStrength s) {
            idleView.setSignal(s == null ? 0 : s.getLevel());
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
            if (level >= 0 && scale > 0) {
                idleView.setBattery(level * 100 / scale);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.init(this);
        setContentView(R.layout.activity_launcher);

        idleView = findViewById(R.id.idleView);
        menuView = findViewById(R.id.menuView);
        contextView = findViewById(R.id.contextView);
        t9View = findViewById(R.id.t9View);
        notifCenter = findViewById(R.id.notifCenter);
        settingsView = findViewById(R.id.settingsView);
        menuView.setVisibility(View.GONE);
        contextView.setVisibility(View.GONE);
        t9View.setVisibility(View.GONE);
        notifCenter.setVisibility(View.GONE);
        settingsView.setVisibility(View.GONE);

        menuView.setCallbacks(new MenuView.Callbacks() {
            @Override
            public void onLaunch(AppInfo app) {
                launchApp(app);
            }

            @Override
            public void onOrderChanged() {
                List<String> order = new ArrayList<>();
                for (AppInfo a : menuView.appsList()) order.add(a.packageName);
                SettingsStore.setAppOrder(LauncherActivity.this, order);
                loadedApps = menuView.appsList();
                t9View.setApps(loadedApps);
            }
        });
        contextView.setCallbacks(new ContextMenuView.Callbacks() {
            @Override
            public void onDismiss() {
                closeContext();
            }

            @Override
            public void onSelect(int index, String item) {
                handleContextItem(item);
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

        registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        registerReceiver(notifReceiver, new IntentFilter(NotificationListener.ACTION_POSTED));
        registerReceiver(notifReceiver, new IntentFilter(NotificationListener.ACTION_CHANGED));
        telephony = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        if (telephony != null) {
            telephony.listen(phoneListener,
                    PhoneStateListener.LISTEN_SIGNAL_STRENGTHS
                            | PhoneStateListener.LISTEN_SERVICE_STATE);
        }
        Ui.setWallpaper(SettingsStore.wallpaper(this));
        loadApps();
        findIconPacks();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Exception ignored) {
        }
        try {
            unregisterReceiver(notifReceiver);
        } catch (Exception ignored) {
        }
        if (telephony != null) {
            telephony.listen(phoneListener, PhoneStateListener.LISTEN_NONE);
        }
    }

    /** HOME pressed again while we are running -> reset to the idle clock. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        contextView.close();
        t9View.close();
        notifCenter.close();
        settingsView.close();
        showIdle();
    }

    private void loadApps() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppInfo> apps = AppRepository.loadApps(LauncherActivity.this);
                applySavedOrder(apps);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loadedApps = apps;
                        menuView.setApps(apps);
                        t9View.setApps(apps);
                        regenerateIcons();
                    }
                });
            }
        }).start();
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
                    String name = map.get(a.packageName);
                    if (name != null) {
                        b = IconPacks.packIcon(LauncherActivity.this, pack, name, 32);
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
        int next = (SettingsStore.wallpaper(this) + 1) % 3;
        SettingsStore.setWallpaper(this, next);
        Ui.setWallpaper(next);
        idleView.invalidate();
        menuView.invalidate();
        Toast.makeText(this, wallpaperLabel(), Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- settings

    private void openSettings() {
        mode = Mode.SETTINGS;
        settingsView.open(buildSettingsItems());
    }

    private void closeSettings() {
        settingsView.close();
        mode = Mode.MENU;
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
                (w == 1) ? "Gray" : (w == 2) ? "Dot grid" : "Black"});
        items.add(new String[]{"Notifications", notifAccessGranted() ? "On" : "Off"});
        items.add(new String[]{"T9 search", ""});
        items.add(new String[]{"Reset settings", ""});
        items.add(new String[]{"About", "v0.1"});
        return items;
    }

    private boolean notifAccessGranted() {
        String s = Settings.Secure.getString(getContentResolver(),
                "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    private void handleSettingsSelect(int index) {
        switch (index) {
            case 0:
                setMonochromeIcons(!SettingsStore.monochromeIcons(this));
                break;
            case 1:
                cycleIconPack();
                break;
            case 2:
                cycleWallpaper();
                break;
            case 3: // notifications: open the system grant screen if needed
                if (notifAccessGranted()) {
                    Toast.makeText(this, "Notifications: On", Toast.LENGTH_SHORT).show();
                } else {
                    startActivity(new Intent(
                            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                }
                break;
            case 4: // T9 search
                closeSettings();
                openT9();
                return;
            case 5:
                resetSettings();
                break;
            default:
                break;
        }
        settingsView.refresh(buildSettingsItems());
    }

    private void resetSettings() {
        SettingsStore.reset(this);
        Ui.setWallpaper(0);
        loadApps(); // rebuild alphabetical order + regenerate icons
        Toast.makeText(this, "Settings reset", Toast.LENGTH_SHORT).show();
    }

    private void launchApp(AppInfo app) {
        Intent i = getPackageManager().getLaunchIntentForPackage(app.packageName);
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        }
    }

    /** Sorts the freshly-loaded app list by the user's saved grid order. */
    private void applySavedOrder(List<AppInfo> apps) {
        final List<String> order = SettingsStore.getAppOrder(this);
        if (order.isEmpty()) return;
        java.util.Collections.sort(apps, (a, b) -> {
            int ia = order.indexOf(a.packageName);
            int ib = order.indexOf(b.packageName);
            if (ia < 0 && ib < 0) return a.label.compareToIgnoreCase(b.label);
            if (ia < 0) return 1;
            if (ib < 0) return -1;
            return ia - ib;
        });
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
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        }
    }

    private void openMenuContext() {
        prevMode = mode;
        mode = Mode.CONTEXT;
        List<String> items = new ArrayList<>();
        if (menuView.focusedApp() != null) items.add("App info");
        items.add("Reorder");
        items.add(SettingsStore.monochromeIcons(this)
                ? "Icon style: Monochrome" : "Icon style: Original");
        items.add(iconPackLabel());
        items.add(wallpaperLabel());
        items.add("T9 search");
        items.add("Settings");
        contextView.open(items);
    }

    private void closeContext() {
        contextView.close();
        mode = prevMode;
    }

    private void handleContextItem(String item) {
        AppInfo focused = menuView.focusedApp();
        closeContext();
        if (item.startsWith("Icon pack:")) {
            cycleIconPack();
            return;
        }
        if (item.startsWith("Wallpaper:")) {
            cycleWallpaper();
            return;
        }
        switch (item) {
            case "App info":
                if (focused != null) {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", focused.packageName, null));
                    startActivity(i);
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

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (mode) {
            case IDLE:
                return onIdleKey(keyCode);
            case MENU:
                return onMenuKey(keyCode, event);
            case CONTEXT:
                return contextView.onKey(keyCode);
            case T9:
                return t9View.onKey(keyCode);
            case NOTIF:
                return notifCenter.onKey(keyCode);
            case SETTINGS:
                return settingsView.onKey(keyCode);
        }
        return super.onKeyDown(keyCode, event);
    }

    private boolean onIdleKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                openNotificationCenter();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                showMenu();
                return true;
            case KeyEvent.KEYCODE_MENU:
                openNotificationCenter();
                return true;
            case KeyEvent.KEYCODE_CALL:
                startActivity(new Intent(Intent.ACTION_DIAL));
                return true;
            case KeyEvent.KEYCODE_BACK:
                // already home: stay here
                return true;
        }
        return false;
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
                if (event.getRepeatCount() == 0) menuView.launch();
                return true;
            case KeyEvent.KEYCODE_MENU:
                openMenuContext();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (menuView.isReorder()) {
                    menuView.exitReorder();
                } else {
                    showIdle();
                }
                return true;
        }
        return false;
    }
}
