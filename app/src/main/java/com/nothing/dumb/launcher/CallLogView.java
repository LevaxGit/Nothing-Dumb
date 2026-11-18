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
import android.provider.CallLog;
import android.text.format.Time;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Built-in call log (feature-phone style):
 *   recent calls, newest first; missed calls marked red,
 *   green key / center = redial (opens the dialer with the number).
 */
public class CallLogView extends View implements LocalApps.Local, LocalApps.LocalExtras {

    private static final int ROW_H = 26, HEADER_H = 34, BAR_H = 26;
    private static final int LIMIT = 60;
    private static final int REQ_PERM = 2300;

    private Runnable onClose;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalMenu menu = new LocalMenu();

    private static class Call {
        String number, name;
        int type;      // CallLog.Calls type
        long date;     // epoch ms
        boolean isNew; // unread (missed) flag
    }

    private List<Call> calls = new ArrayList<>();
    private int sel = 0, scroll = 0;
    private boolean loaded = false;

    public CallLogView(Context c) {
        this(c, null);
    }

    public CallLogView(Context c, AttributeSet a) {
        super(c, a);
        menu.attach(this);
        menu.setCallback(new LocalMenu.Callback() {
            @Override
            public void onSelect(int index, String item) {
                if (item.equals("Redial")) {
                    redial(focused());
                } else if (item.equals("Refresh")) {
                    loadCalls();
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
                android.Manifest.permission.READ_CALL_LOG)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void open() {
        setVisibility(VISIBLE);
        if (hasPermission()) {
            loadCalls();
        } else {
            try {
                Activity act = (Activity) getContext();
                act.requestPermissions(new String[]{
                        android.Manifest.permission.READ_CALL_LOG}, REQ_PERM);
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
            loadCalls();
        } else {
            Toast.makeText(getContext(), "Call log access denied",
                    Toast.LENGTH_SHORT).show();
            invalidate();
        }
    }

    @Override
    public void onActivityDestroy() {
    }

    private void loadCalls() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Call> list = new ArrayList<>();
                try {
                    Cursor cur = getContext().getContentResolver().query(
                            CallLog.Calls.CONTENT_URI,
                            new String[]{
                                    CallLog.Calls.NUMBER,
                                    CallLog.Calls.CACHED_NAME,
                                    CallLog.Calls.TYPE,
                                    CallLog.Calls.DATE,
                                    CallLog.Calls.NEW},
                            null, null,
                            CallLog.Calls.DATE + " DESC");
                    if (cur != null) {
                        int count = 0;
                        while (cur.moveToNext() && count < LIMIT) {
                            Call cl = new Call();
                            cl.number = cur.getString(0);
                            cl.name = cur.getString(1);
                            cl.type = cur.getInt(2);
                            cl.date = cur.getLong(3);
                            cl.isNew = cur.getInt(4) != 0;
                            if (cl.number != null) {
                                list.add(cl);
                                count++;
                            }
                        }
                        cur.close();
                    }
                } catch (Exception ignored) {
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        calls = list;
                        loaded = true;
                        if (sel >= calls.size()) sel = Math.max(0, calls.size() - 1);
                        adjustScroll();
                        invalidate();
                    }
                });
            }
        }).start();
    }

    private void adjustScroll() {
        int vis = visibleRows();
        if (sel < scroll) scroll = sel;
        if (sel >= scroll + vis) scroll = sel - vis + 1;
        if (scroll < 0) scroll = 0;
    }

    private void redial(Call cl) {
        if (cl == null) return;
        try {
            getContext().startActivity(new Intent(Intent.ACTION_DIAL,
                    Uri.parse("tel:" + cl.number)));
        } catch (Exception e) {
            Toast.makeText(getContext(), "Can't open dialer",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private Call focused() {
        return (sel >= 0 && sel < calls.size()) ? calls.get(sel) : null;
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean onKey(int keyCode, KeyEvent event) {
        // options menu takes over every key while open
        if (menu.isOpen()) return menu.onKey(keyCode);
        if (event.getRepeatCount() > 0) return false;
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (onClose != null) onClose.run();
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (event.getRepeatCount() == 0) {
                    menu.open(java.util.Arrays.asList(
                            "Redial", "Refresh", "Exit"));
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_CALL:
                redial(focused());
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (sel > 0) {
                    sel--;
                    adjustScroll();
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (sel < calls.size() - 1) {
                    sel++;
                    adjustScroll();
                    invalidate();
                }
                return true;
        }
        return false;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (menu.isOpen()) return menu.onKeyUp(keyCode);
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER) {
            redial(focused());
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
            c.drawText("CALL LOG", W / 2f, 20, t);
            Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO CALL LOG ACCESS", W / 2f, 110, d);
            Paint s = Ui.text(10, Ui.DIM, null);
            s.setTextAlign(Paint.Align.CENTER);
            c.drawText("re-open to grant", W / 2f, 130, s);
            Ui.softkeyBar(c, W, H, "", "");
            return;
        }

        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("CALL LOG", W / 2f, 20, th);
        int missed = 0;
        for (Call cl : calls) {
            if (cl.type == CallLog.Calls.MISSED_TYPE && cl.isNew) missed++;
        }
        if (missed > 0) {
            Paint m = Ui.text(11, Ui.RED, Ui.NDOT);
            m.setTextAlign(Paint.Align.RIGHT);
            c.drawText(missed + " MISSED", W - 8, 20, m);
        }
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        if (loaded && calls.isEmpty()) {
            Paint d = Ui.text(12, Ui.DIM, Ui.NDOT);
            d.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO CALLS", W / 2f, 90, d);
        }

        Time now = new Time();
        now.setToNow();

        for (int i = scroll; i < calls.size() && i < scroll + visibleRows(); i++) {
            float y = HEADER_H + (i - scroll) * ROW_H;
            Call cl = calls.get(i);
            boolean focused = (i == sel);
            boolean missedCall = cl.type == CallLog.Calls.MISSED_TYPE;
            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, 0xFF333333);
            }

            // type glyph: down=received, up=dialed, red x=missed
            Paint g = Ui.fill(missedCall ? Ui.RED
                    : (focused ? Ui.BG : Ui.FG));
            float gx = 12, gy = y + 13;
            if (missedCall) {
                c.drawLine(gx - 3, gy - 3, gx + 3, gy + 3, g);
                c.drawLine(gx + 3, gy - 3, gx - 3, gy + 3, g);
            } else if (cl.type == CallLog.Calls.INCOMING_TYPE) {
                c.drawLine(gx, gy - 3.5f, gx, gy + 3f, g);
                c.drawLine(gx, gy + 3.5f, gx - 3, gy, g);
                c.drawLine(gx, gy + 3.5f, gx + 3, gy, g);
            } else {
                c.drawLine(gx, gy + 3.5f, gx, gy - 3f, g);
                c.drawLine(gx, gy - 3.5f, gx - 3, gy, g);
                c.drawLine(gx, gy - 3.5f, gx + 3, gy, g);
            }

            // name/number
            String who = (cl.name != null && !cl.name.trim().isEmpty())
                    ? cl.name : cl.number;
            int color = missedCall && cl.isNew ? Ui.RED
                    : (focused ? Ui.BG : Ui.FG);
            Paint np = Ui.text(12, color, null);
            np.setTextAlign(Paint.Align.LEFT);
            c.drawText(ellipsize(np, who, W - 92), 22, y + 18, np);

            // right: time (today -> HH:mm, else day)
            Paint tp = Ui.text(10, focused ? Ui.BG : Ui.DIM, null);
            tp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(timeStr(cl.date, now), W - 8, y + 18, tp);
        }

        Ui.softkeyBar(c, W, H, calls.isEmpty() ? "" : "REDIAL", "");
        menu.draw(c, W, H);
    }

    private static String timeStr(long date, Time now) {
        Time d = new Time();
        d.set(date);
        if (d.year == now.year && d.yearDay == now.yearDay) {
            return String.format(Locale.US, "%02d:%02d", d.hour, d.minute);
        }
        int days = Time.getJulianDay(date, d.gmtoff)
                - Time.getJulianDay(now.toMillis(false), now.gmtoff);
        if (days < 1) days = 1;
        if (days > 30) days = 30;
        return days + "d";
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
