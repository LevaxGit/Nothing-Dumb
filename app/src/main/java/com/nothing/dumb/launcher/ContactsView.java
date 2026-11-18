package com.nothing.dumb.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.ContactsContract;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Built-in contacts app (feature-phone style):
 *   up/down browse, digits = live T9 name search,
 *   center / green key = open the dialer with the number,
 *   menu = clear search, back = delete search char / exit.
 */
public class ContactsView extends View implements LocalApps.Local, LocalApps.LocalExtras {

    private static final int ROW_H = 26, HEADER_H = 34, BAR_H = 26;
    private static final int REQ_PERM = 2200;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private static class Entry {
        String name, number;
    }

    private List<Entry> all = new ArrayList<>();     // every contact
    private List<Entry> shown = new ArrayList<>();   // after T9 filter
    private int sel = 0, scroll = 0;
    private final StringBuilder pattern = new StringBuilder();
    private boolean loaded = false;
    private boolean requested = false;
    private final LocalMenu menu = new LocalMenu();

    public ContactsView(Context c) {
        this(c, null);
    }

    public ContactsView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                if (item.equals("Call")) {
                    dial((Entry) focused());
                } else if (item.equals("Clear search")) {
                    pattern.setLength(0);
                    sel = 0;
                    scroll = 0;
                    refilter();
                } else if (item.equals("Exit")) {
                    if (onClose != null) onClose.run();
                }
            }
        });
    }

    @Override
    public void setOnClose(Runnable r) {
        onClose = r;
    }

    private boolean hasPermission() {
        return getContext().checkSelfPermission(
                android.Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void open() {
        setVisibility(VISIBLE);
        if (hasPermission()) {
            loadContacts();
        } else if (!requested) {
            requested = true;
            try {
                Activity act = (Activity) getContext();
                act.requestPermissions(new String[]{
                        android.Manifest.permission.READ_CONTACTS}, REQ_PERM);
            } catch (Exception e) {
                Toast.makeText(getContext(), "No permission dialog",
                        Toast.LENGTH_SHORT).show();
            }
        }
        invalidate();
    }

    @Override
    public void close() {
        menu.close();
        setVisibility(GONE);
    }

    @Override
    public void onPermissionsResult(boolean granted) {
        if (granted) {
            loadContacts();
        } else {
            Toast.makeText(getContext(), "Contacts access denied",
                    Toast.LENGTH_SHORT).show();
            invalidate();
        }
    }

    @Override
    public void onActivityDestroy() {
    }

    private void loadContacts() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Entry> list = new ArrayList<>();
                try {
                    Cursor cur = getContext().getContentResolver().query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            new String[]{
                                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                    ContactsContract.CommonDataKinds.Phone.NUMBER},
                            null, null,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                                    + " COLLATE NOCASE ASC");
                    if (cur != null) {
                        while (cur.moveToNext()) {
                            Entry e = new Entry();
                            e.name = cur.getString(0);
                            e.number = cur.getString(1);
                            if (e.name == null) e.name = "Unknown";
                            if (e.number != null) list.add(e);
                        }
                        cur.close();
                    }
                } catch (Exception ignored) {
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        all = list;
                        loaded = true;
                        refilter();
                    }
                });
            }
        }).start();
    }

    private void refilter() {
        shown.clear();
        String p = pattern.toString();
        for (Entry e : all) {
            if (p.isEmpty() || T9.matches(e.name, p)) shown.add(e);
        }
        if (sel >= shown.size()) sel = Math.max(0, shown.size() - 1);
        adjustScroll();
        invalidate();
    }

    private void adjustScroll() {
        int vis = visibleRows();
        if (sel < scroll) scroll = sel;
        if (sel >= scroll + vis) scroll = sel - vis + 1;
        if (scroll < 0) scroll = 0;
    }

    private void dial(Entry e) {
        if (e == null) return;
        try {
            getContext().startActivity(new Intent(Intent.ACTION_DIAL,
                    Uri.parse("tel:" + e.number)));
        } catch (Exception ex) {
            Toast.makeText(getContext(), "Can't open dialer",
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        // options menu takes over every key while open
        if (menu.isOpen()) return menu.onKey(keyCode);
        if (event.getRepeatCount() > 0) return false;
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (pattern.length() > 0) {
                    pattern.deleteCharAt(pattern.length() - 1);
                    sel = 0;
                    scroll = 0;
                    refilter();
                } else if (onClose != null) {
                    onClose.run();
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (event.getRepeatCount() == 0) {
                    menu.open(java.util.Arrays.asList(
                            "Call", "Clear search", "Exit"));
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_CALL:
                dial((Entry) focused());
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (sel > 0) {
                    sel--;
                    adjustScroll();
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (sel < shown.size() - 1) {
                    sel++;
                    adjustScroll();
                    invalidate();
                }
                return true;
        }
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            if (pattern.length() < 10) {
                pattern.append((char) ('0' + keyCode - KeyEvent.KEYCODE_0));
                sel = 0;
                scroll = 0;
                refilter();
            }
            return true;
        }
        return false;
    }

    private Object focused() {
        return (sel >= 0 && sel < shown.size()) ? shown.get(sel) : null;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (menu.isOpen()) return menu.onKeyUp(keyCode);
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER) {
            dial((Entry) focused());
            return true;
        }
        return false;
    }

    private int visibleRows() {
        return Math.max(1, (getHeight() - BAR_H - HEADER_H) / ROW_H);
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        if (!hasPermission()) {
            Paint t = Ui.text(14, Ui.FG, Ui.NDOT);
            t.setTextAlign(Paint.Align.CENTER);
            c.drawText("CONTACTS", W / 2f, 20, t);
            Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO CONTACTS ACCESS", W / 2f, 110, d);
            Paint s = Ui.text(10, Ui.DIM, null);
            s.setTextAlign(Paint.Align.CENTER);
            c.drawText("re-open to grant", W / 2f, 130, s);
            Ui.softkeyBar(c, W, H, "", "");
            return;
        }

        // header: title + live search pattern
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("CONTACTS", W / 2f, 20, th);
        if (pattern.length() > 0) {
            Paint p = Ui.text(11, Ui.RED, Ui.NDOT);
            p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(pattern.toString() + "_", W - 8, 20, p);
        } else {
            Paint cnt = Ui.text(10, Ui.DIM, null);
            cnt.setTextAlign(Paint.Align.RIGHT);
            c.drawText(loaded ? String.valueOf(all.size()) : "\u2026",
                    W - 8, 20, cnt);
        }
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        if (loaded && shown.isEmpty()) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText(pattern.length() > 0 ? "NO MATCH" : "NO CONTACTS",
                    W / 2f, 90, d);
        }

        for (int i = scroll; i < shown.size() && i < scroll + visibleRows(); i++) {
            float y = HEADER_H + (i - scroll) * ROW_H;
            Entry e = shown.get(i);
            boolean focused = (i == sel);
            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, 0xFF333333);
            }
            Paint np = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            np.setTextAlign(Paint.Align.LEFT);
            String name = ellipsize(np, e.name, W - 70);
            c.drawText(name, 10, y + 18, np);
            Paint nump = Ui.text(10, focused ? Ui.BG : Ui.DIM, null);
            nump.setTextAlign(Paint.Align.RIGHT);
            c.drawText(ellipsize(nump, e.number, 60), W - 8, y + 18, nump);
        }

        Ui.softkeyBar(c, W, H,
                shown.isEmpty() ? "" : "CALL", "T9");
        menu.draw(c, W, H);
    }

    private static String ellipsize(Paint p, String s, float maxWidth) {
        if (s == null) return "";
        if (p.measureText(s) <= maxWidth) return s;
        while (s.length() > 1 && p.measureText(s + "\u2026") > maxWidth) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "\u2026";
    }
}
