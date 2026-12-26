package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Screen 7 of the UI plan: launcher settings.
 * Full-screen S30-style list: label left, value right, focus = inverted row.
 */
public class SettingsView extends View {

    public interface Callbacks {
        void onSelect(int index);

        void onExit();
    }

    private static final int HEADER_H = 34;
    private static final int ROW_H = 30;
    private static final int BAR_H = 26;
    private static final int SEP = 0xFF333333;

    private Callbacks callbacks;
    private List<String[]> items = new ArrayList<>(); // {label, value}
    private int sel = 0;
    private int scroll = 0;
    private float downX, downY;
    private int touchStartScroll = 0;
    private boolean dragged = false;

    public SettingsView(Context c) {
        this(c, null);
    }

    public SettingsView(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setCallbacks(Callbacks cb) {
        callbacks = cb;
    }

    public void open(List<String[]> list) {
        items = (list == null) ? new ArrayList<String[]>() : list;
        sel = 0;
        scroll = 0;
        setVisibility(VISIBLE);
        invalidate();
    }

    /** Re-render with new values, keeping the current selection. */
    public void refresh(List<String[]> list) {
        items = (list == null) ? new ArrayList<String[]>() : list;
        if (sel >= items.size()) sel = Math.max(0, items.size() - 1);
        invalidate();
    }

    public void close() {
        setVisibility(GONE);
    }

    /** Returns true if the key was consumed. */
    public boolean onKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (sel > 0) {
                    sel--;
                    if (sel < scroll) scroll = sel;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (sel < items.size() - 1) {
                    sel++;
                    if (sel >= scroll + visibleRows()) scroll = sel - visibleRows() + 1;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (callbacks != null && !items.isEmpty()) callbacks.onSelect(sel);
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                if (callbacks != null) callbacks.onExit();
                return true;
        }
        return false;
    }

    private String ellipsize(Paint p, String s, float maxWidth) {
        if (p.measureText(s) <= maxWidth) return s;
        while (s.length() > 1 && p.measureText(s + "…") > maxWidth) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    private int visibleRows() {
        return Math.max(1, (getHeight() - BAR_H - HEADER_H) / ROW_H);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int W = getWidth();
        int H = getHeight();
        int vis = visibleRows();
        int maxScroll = Math.max(0, items.size() - vis);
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
                if (downY >= HEADER_H && downY < H - BAR_H
                        && Math.abs(dy) > Math.abs(dx)) {
                    int delta = (int) ((downY - e.getY()) / ROW_H);
                    int ns = Math.max(0, Math.min(maxScroll,
                            touchStartScroll + delta));
                    if (ns != scroll) {
                        scroll = ns;
                        if (sel < scroll) sel = scroll;
                        else if (sel >= scroll + vis) {
                            sel = Math.min(items.size() - 1, scroll + vis - 1);
                        }
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (dragged) return true;
                float x = e.getX();
                float y = e.getY();
                if (y >= H - BAR_H) {
                    if (x > W - 44 && callbacks != null) callbacks.onExit();
                    return true;
                }
                if (y >= HEADER_H && y < H - BAR_H && !items.isEmpty()) {
                    int row = (int) ((y - HEADER_H) / ROW_H);
                    int idx = scroll + row;
                    if (idx >= 0 && idx < items.size()) {
                        sel = idx;
                        invalidate();
                        if (callbacks != null) callbacks.onSelect(idx);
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
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText("SETTINGS", W / 2f, 20, th);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        for (int i = scroll; i < items.size(); i++) {
            float y = HEADER_H + (i - scroll) * ROW_H;
            if (y + ROW_H > H - BAR_H) break;
            boolean focused = (i == sel);

            if (focused) {
                c.drawRect(0, y, W, y + ROW_H, Ui.fill(Ui.FG));
            } else if (i > 0) {
                Ui.dottedLine(c, 6, y, W - 6, y, SEP);
            }

            Paint lp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            lp.setTextAlign(Paint.Align.LEFT);
            c.drawText(items.get(i)[0], 10, y + 19, lp);

            String val = items.get(i)[1];
            if (!val.isEmpty()) {
                Paint vp = Ui.text(11, focused ? Ui.BG : Ui.DIM, null);
                vp.setTextAlign(Paint.Align.RIGHT);
                c.drawText(ellipsize(vp, val, 100), W - 10, y + 19, vp);
            }
        }

        // ---- softkey bar
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);
        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SELECT", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }
}
