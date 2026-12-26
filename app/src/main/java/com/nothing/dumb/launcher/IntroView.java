package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * First-run introduction: a short paged tour of the keys, the home screen
 * and the app menu, plus the permissions the launcher can request. Shown
 * once on the first launch and replayable from Settings > Intro.
 */
public class IntroView extends View {
    public interface Callbacks {
        void onFinish();
        String permissionStatus(int row);
        void onPermission(int row);
    }

    private static final int PAGES = 6;
    private static final int PAGE_PERMS = 4;
    private static final int BAR_H = 26;
    private static final int SEP = 0xFF333333;
    private static final int KEY_COL = 12;
    private static final int ACTION_COL = 96;

    private static final String[] TITLES = {
            "NOTHING DUMB", "THE KEYS", "HOME SCREEN", "APP MENU",
            "ALLOW ACCESS", "ALL SET"};

    private static final String[][] KEYS_PAGE = {
            {"D-pad ", "Move around "},
            {"OK ", "Select / open "},
            {"Left key ", "Menu / options "},
            {"Right key ", "Back "},
            {"0 - 9 ", "Shortcuts "},
    };

    private static final String[][] HOME_PAGE = {
            {"Up / left key ", "Notifications "},
            {"Down / OK ", "Open the apps "},
            {"Hold OK ", "Dumb mode "},
            {"2 - 9 ", "Speed dial "},
            {"Call key ", "Dialer "},
    };

    private static final String[][] MENU_PAGE = {
            {"0 - 9 ", "Search apps "},
            {"Left key ", "App options "},
            {"OK ", "Open app "},
            {"Hold OK ", "App info "},
            {"Right key ", "Back "},
    };

    private static final String[] PERM_LABELS = {
            "Notifications ", "Screen time ", "Contacts ", "Call log ", "Storage ",
            "Set as home "
    };

    private Callbacks callbacks;
    private int page = 0;
    private int permSel = 0;
    private float downX, downY;
    private boolean dragged = false;

    public IntroView(Context c) {
        this(c, null);
    }

    public IntroView(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setCallbacks(Callbacks cb) {
        callbacks = cb;
    }

    public void open() {
        page = 0;
        permSel = 0;
        setVisibility(VISIBLE);
        invalidate();
    }

    public void close() {
        setVisibility(GONE);
    }

    public void refresh() {
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int W = getWidth();
        int H = getHeight();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getX() - downX) > 14
                        || Math.abs(e.getY() - downY) > 14) {
                    dragged = true;
                }
                return true;
            case MotionEvent.ACTION_UP: {
                float x = e.getX();
                float y = e.getY();
                float dx = x - downX;
                float dy = y - downY;
                if (Math.abs(dx) > 32 && Math.abs(dx) > Math.abs(dy)) {
                    if (dx < 0) next();
                    else prev();
                    return true;
                }
                if (dragged) return true;
                if (y >= H - BAR_H) {
                    if (x < 60) {
                        finish();
                    } else if (x > W - 44) {
                        if (page == PAGE_PERMS) finish();
                        else prev();
                    } else {
                        tapCenter();
                    }
                    return true;
                }
                if (page == PAGE_PERMS) {
                    int rowH = 25;
                    int y0 = 88;
                    if (y >= y0 && y < y0 + PERM_LABELS.length * rowH) {
                        int row = (int) ((y - y0) / rowH);
                        permSel = row;
                        invalidate();
                        if (callbacks != null) callbacks.onPermission(row);
                        return true;
                    }
                }
                tapCenter();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void tapCenter() {
        if (page == PAGE_PERMS) {
            if (callbacks != null) callbacks.onPermission(permSel);
            invalidate();
        } else {
            next();
        }
    }

    private void finish() {
        if (callbacks != null) callbacks.onFinish();
    }

    private void next() {
        if (page >= PAGES - 1) {
            finish();
            return;
        }
        page++;
        invalidate();
    }

    private void prev() {
        if (page > 0) {
            page--;
            invalidate();
        }
    }

    public boolean onKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                next();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                prev();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (page == PAGE_PERMS && permSel > 0) {
                    permSel--;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (page == PAGE_PERMS && permSel < PERM_LABELS.length - 1) {
                    permSel++;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (page == PAGE_PERMS) {
                    if (callbacks != null) callbacks.onPermission(permSel);
                    invalidate();
                } else {
                    next();
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (page == 0) finish();
                else prev();
                return true;
            case KeyEvent.KEYCODE_MENU:
                finish();
                return true;
        }
        return false;
    }

    private float para(Canvas c, String text, float y, int color) {
        Paint p = Ui.text(12, color, null);
        p.setTextAlign(Paint.Align.LEFT);
        float maxW = getWidth() - 24;
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String trial = (line.length() == 0) ? word : line.toString() + " " + word;
            if (p.measureText(trial) > maxW && line.length() > 0) {
                c.drawText(line.toString(), 12, y, p);
                y += 16;
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(trial);
            }
        }
        if (line.length() > 0) {
            c.drawText(line.toString(), 12, y, p);
            y += 16;
        }
        return y + 6;
    }

    private float keyRows(Canvas c, String[][] rows, float y) {
        int W = getWidth();
        Paint kp = Ui.text(12, Ui.FG, null);
        kp.setTextAlign(Paint.Align.LEFT);
        Paint ap = Ui.text(12, Ui.DIM, null);
        ap.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) Ui.dottedLine(c, 6, y, W - 6, y, SEP);
            c.drawText(rows[i][0], KEY_COL, y + 16, kp);
            c.drawText(rows[i][1], ACTION_COL, y + 16, ap);
            y += 22;
        }
        return y + 8;
    }

    private float permRows(Canvas c, float y) {
        int W = getWidth();
        int rowH = 25;
        for (int i = 0; i < PERM_LABELS.length; i++) {
            boolean focused = (i == permSel);
            if (focused) {
                c.drawRect(0, y, W, y + rowH, Ui.fill(Ui.FG));
            } else if (i > 0) {
                Ui.dottedLine(c, 6, y, W - 6, y, SEP);
            }
            Paint lp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            lp.setTextAlign(Paint.Align.LEFT);
            c.drawText(PERM_LABELS[i], 10, y + 18, lp);
            String status = (callbacks == null) ? "" : callbacks.permissionStatus(i);
            Paint vp = Ui.text(11, focused ? Ui.BG : Ui.DIM, null);
            vp.setTextAlign(Paint.Align.RIGHT);
            c.drawText(status, W - 10, y + 18, vp);
            y += rowH;
        }
        return y + 8;
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText(TITLES[page], W / 2f, 20, th);
        Ui.dottedLine(c, 6, 26, W - 6, 26, Ui.DIM);

        Paint on = Ui.fill(Ui.RED);
        Paint off = Ui.fill(0xFF555555);
        for (int i = 0; i < PAGES; i++) {
            float cx = W / 2f + (i - (PAGES - 1) / 2f) * 12;
            c.drawCircle(cx, 40, 2.4f, (i == page) ? on : off);
        }

        float y = 66;
        switch (page) {
            case 0:
                y = para(c, "A Nothing-style launcher for keypad phones.", y, Ui.FG);
                para(c, "Press OK for a quick tour of the keys.", y, Ui.DIM);
                break;
            case 1:
                y = keyRows(c, KEYS_PAGE, y - 6);
                para(c, "The left and right keys are the two soft keys under the screen.", y + 14, Ui.DIM);
                break;
            case 2:
                y = keyRows(c, HOME_PAGE, y - 6);
                para(c, "Dumb mode shows only your favorite apps.", y + 14, Ui.DIM);
                break;
            case 3:
                y = keyRows(c, MENU_PAGE, y - 6);
                para(c, "In app options you can star apps, set speed dial, hide or reorder them.", y + 14, Ui.DIM);
                break;
            case PAGE_PERMS:
                y = para(c, "Allow these permissions:", y, Ui.FG);
                y = permRows(c, y);
                para(c, "Optional. You can change these later in Settings.", y + 8, Ui.DIM);
                break;
            default:
                y = para(c, "That's it.", y, Ui.FG);
                y = para(c, "You can replay this tour any time from Settings > Intro.", y, Ui.DIM);
                para(c, "Press OK to start using the launcher.", y, Ui.FG);
                break;
        }

        Paint hint = Ui.text(9, Ui.DIM, null);
        hint.setTextAlign(Paint.Align.CENTER);
        c.drawText("left / right = change page", W / 2f, H - BAR_H - 8, hint);
        Ui.dottedLine(c, 6, H - BAR_H, W - 6, H - BAR_H, Ui.DIM);

        Paint sk = Ui.text(10, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.LEFT);
        c.drawText("SKIP", 8, H - 9, sk);
        sk.setTextAlign(Paint.Align.CENTER);
        String mid = (page == PAGES - 1) ? "DONE" : (page == PAGE_PERMS ? "SELECT" : "NEXT");
        c.drawText(mid, W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }
}