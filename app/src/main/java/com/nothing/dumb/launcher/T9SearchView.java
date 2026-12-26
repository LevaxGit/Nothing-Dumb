package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Screen 4 of the UI plan: T9 search overlay.
 * Top input line (NDot), live-filtered result rows, softkey bar.
 * Keys: digits type, up/down move, center opens, back deletes/exits.
 */
public class T9SearchView extends View {

    public interface Callbacks {
        void onLaunch(AppInfo app);

        void onDismiss();
    }

    private static final int INPUT_BASELINE = 50;
    private static final int LIST_TOP = 72;
    private static final int ROW_H = 28;
    private static final int BAR_H = 26;
    private static final int MAX_PATTERN = 12;

    private final android.graphics.Paint iconPaint = new android.graphics.Paint(
            android.graphics.Paint.FILTER_BITMAP_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG);

    private Callbacks callbacks;
    private List<AppInfo> allApps = Collections.emptyList();
    private final List<AppInfo> results = new ArrayList<>();
    private final StringBuilder pattern = new StringBuilder();
    private int sel = 0;
    private int scroll = 0;
    private float downX, downY;
    private int touchStartScroll = 0;
    private boolean dragged = false;

    public T9SearchView(Context c) {
        this(c, null);
    }

    public T9SearchView(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setCallbacks(Callbacks cb) {
        callbacks = cb;
    }

    public void setApps(List<AppInfo> apps) {
        allApps = (apps == null) ? Collections.<AppInfo>emptyList() : apps;
        rebuild();
    }

    public void open() {
        pattern.setLength(0);
        sel = 0;
        scroll = 0;
        rebuild();
        setVisibility(VISIBLE);
    }

    public void close() {
        setVisibility(GONE);
    }

    public void append(int digit) {
        if (pattern.length() < MAX_PATTERN) {
            pattern.append((char) ('0' + digit));
            sel = 0;
            scroll = 0;
            rebuild();
        }
    }

    public void backspace() {
        int len = pattern.length();
        if (len > 0) {
            pattern.deleteCharAt(len - 1);
            sel = 0;
            scroll = 0;
            rebuild();
        }
    }

    private void rebuild() {
        results.clear();
        String p = pattern.toString();
        for (AppInfo a : allApps) {
            if (T9.matches(a.label, p)) results.add(a);
        }
        if (sel >= results.size()) sel = Math.max(0, results.size() - 1);
        adjustScroll();
        invalidate();
    }

    private int visibleRows() {
        return Math.max(1, (getHeight() - BAR_H - LIST_TOP) / ROW_H);
    }

    private void adjustScroll() {
        int vis = visibleRows();
        if (sel < scroll) scroll = sel;
        if (sel >= scroll + vis) scroll = sel - vis + 1;
        if (scroll < 0) scroll = 0;
    }

    /** Returns true if the key was consumed. */
    public boolean onKey(int keyCode) {        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            append(keyCode - KeyEvent.KEYCODE_0);
            return true;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (sel > 0) {
                    sel--;
                    adjustScroll();
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (sel < results.size() - 1) {
                    sel++;
                    adjustScroll();
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (callbacks != null && sel < results.size()) {
                    callbacks.onLaunch(results.get(sel));
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (pattern.length() == 0) {
                    if (callbacks != null) callbacks.onDismiss();
                } else {
                    backspace();
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (callbacks != null) callbacks.onDismiss();
                return true;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int W = getWidth();
        int H = getHeight();
        int vis = visibleRows();
        int maxScroll = Math.max(0, results.size() - vis);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                touchStartScroll = scroll;
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dx) > 14 || Math.abs(dy) > 14) dragged = true;
                if (downY >= LIST_TOP && downY < H - BAR_H
                        && Math.abs(dy) > Math.abs(dx)) {
                    int delta = (int) ((downY - e.getY()) / ROW_H);
                    int ns = Math.max(0, Math.min(maxScroll,
                            touchStartScroll + delta));
                    if (ns != scroll) {
                        scroll = ns;
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (dragged) {
                    if (!results.isEmpty()) {
                        if (sel < scroll) sel = scroll;
                        else if (sel >= scroll + vis) {
                            sel = Math.min(results.size() - 1, scroll + vis - 1);
                        }
                        invalidate();
                    }
                    return true;
                }
                float x = e.getX();
                float y = e.getY();
                if (y >= H - BAR_H) {
                    if (x < W / 3f) {
                        if (pattern.length() > 0) backspace();
                        else if (callbacks != null) callbacks.onDismiss();
                    } else if (x > W * 2 / 3f) {
                        if (callbacks != null) callbacks.onDismiss();
                    } else if (callbacks != null && sel < results.size()) {
                        callbacks.onLaunch(results.get(sel));
                    }
                    return true;
                }
                if (y >= LIST_TOP && y < H - BAR_H) {
                    int row = (int) ((y - LIST_TOP) / ROW_H);
                    int idx = scroll + row;
                    if (idx >= 0 && idx < results.size()) {
                        sel = idx;
                        invalidate();
                        if (callbacks != null) callbacks.onLaunch(results.get(idx));
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawColor(0xE6000000); // dim what's behind

        // ---- input line
        Paint in = Ui.text(20, Ui.FG, Ui.NDOT);
        in.setTextAlign(Paint.Align.CENTER);
        String shown = pattern.length() == 0 ? "SEARCH" : pattern.toString();
        c.drawText(shown + "_", W / 2f, INPUT_BASELINE, in);
        Ui.dottedLine(c, 8, 60, W - 8, 60, Ui.DIM);

        // ---- result rows
        if (results.isEmpty()) {
            Paint none = Ui.text(12, Ui.DIM, Ui.NDOT);
            none.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO MATCH", W / 2f, LIST_TOP + 40, none);
        } else {
            boolean mono = SettingsStore.monochromeIcons(getContext());
            int vis = visibleRows();
            for (int i = 0; i < vis && scroll + i < results.size(); i++) {
                AppInfo a = results.get(scroll + i);
                float y = LIST_TOP + i * ROW_H;
                boolean focused = (scroll + i == sel);
                if (focused) {
                    c.drawRect(6, y, W - 6, y + ROW_H, Ui.fill(Ui.FG));
                }
                if (a.monoIcon != null) {
                    // On the focused white row, monochrome white glyphs would
                    // disappear; tint them dark like the app-menu list does.
                    if (mono && focused) {
                        iconPaint.setColorFilter(new android.graphics.PorterDuffColorFilter(
                                Ui.BG, android.graphics.PorterDuff.Mode.SRC_IN));
                    } else {
                        iconPaint.setColorFilter(null);
                    }
                    c.drawBitmap(a.monoIcon, null,
                            new RectF(14, y + 3, 34, y + 23), iconPaint);
                    iconPaint.setColorFilter(null);
                }
                Paint tp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
                tp.setTextAlign(Paint.Align.LEFT);
                String label = ellipsize(tp, a.label, W - 14 - 42 - 8);
                c.drawText(label, 42, y + 19, tp);
            }
        }

        // ---- softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.LEFT);
        c.drawText("CLR", 7, H - 9, sk);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("OPEN", W / 2f, H - 9, sk);
        sk.setTextAlign(Paint.Align.RIGHT);
        c.drawText("EXIT", W - 7, H - 9, sk);
    }

    private String ellipsize(Paint p, String s, float maxWidth) {
        if (p.measureText(s) <= maxWidth) return s;
        while (s.length() > 1 && p.measureText(s + "…") > maxWidth) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }
}
