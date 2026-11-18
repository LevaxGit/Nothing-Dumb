package com.nothing.dumb.launcher;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.KeyEvent;

import java.util.List;

/**
 * Nokia-style "Options" context menu for built-in app views. Opens on the
 * menu key, draws as a dimmed overlay with inverted focus row, centered
 * list like ContextMenuView but self-contained (works inside LOCAL mode).
 */
public class LocalMenu {

    public interface Callback {
        void onSelect(int index, String item);
    }

    private Callback cb;
    private android.view.View host;      // invalidated on menu changes
    private List<String> items = null;   // null = closed
    private int sel = 0;
    private boolean centerEaten = false; // center down consumed -> eat key-up

    public void setCallback(Callback cb) {
        this.cb = cb;
    }

    /** View to redraw when the menu moves/opens/closes. */
    public void attach(android.view.View v) {
        host = v;
    }

    private void changed() {
        if (host != null) host.invalidate();
    }

    public boolean isOpen() {
        // centerEaten counts as "open" so the matching key-up reaches the
        // latch below even after a selection already closed the menu
        return items != null || centerEaten;
    }

    public void open(List<String> items) {
        this.items = items;
        this.sel = 0;
        changed();
    }

    public void close() {
        items = null;
        changed();
    }

    /** Key-down while the menu is open; consumes everything. */
    public boolean onKey(int keyCode) {
        if (items == null) return false;
        if (keyCode >= KeyEvent.KEYCODE_DPAD_UP
                && keyCode <= KeyEvent.KEYCODE_DPAD_DOWN) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && sel > 0) sel--;
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    && sel < items.size() - 1) sel++;
            changed();
            return true;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                centerEaten = true;
                List<String> snapshot = items;
                items = null;
                changed();
                if (cb != null && !snapshot.isEmpty()) {
                    cb.onSelect(sel, snapshot.get(sel));
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                items = null;
                changed();
                return true;
        }
        return true;
    }

    /** Key-up: swallows the center release after a selection. */
    public boolean onKeyUp(int keyCode) {
        if (centerEaten) {
            centerEaten = false;
            return true;
        }
        return items != null
                && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER);
    }

    public void draw(Canvas c, int W, int H) {
        if (items == null) return;
        c.drawColor(0xB3000000);
        int rowH = 24;
        int menuH = items.size() * rowH + 16;
        int top = (H - menuH) / 2;
        c.drawRect(10, top, W - 10, top + menuH, Ui.fill(0xFF0A0A0A));
        Ui.dottedRect(c, new RectF(10, top, W - 10, top + menuH), Ui.DIM);
        Paint tp = Ui.text(12, Ui.FG, null);
        tp.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < items.size(); i++) {
            float y = top + 8 + i * rowH;
            boolean focused = (i == sel);
            if (focused) {
                c.drawRect(12, y, W - 12, y + rowH, Ui.fill(Ui.FG));
            }
            tp.setColor(focused ? Ui.BG : Ui.FG);
            c.drawText(items.get(i), W / 2f, y + 17, tp);
        }
    }
}
