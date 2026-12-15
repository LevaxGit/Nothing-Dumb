package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.View;
import java.util.Collections;
import java.util.List;

public class ContextMenuView extends View {
    public interface Callbacks {
        void onDismiss();
        void onSelect(int index, String item);
    }

    private static final int ROW_H = 24;
    private static final int PANEL_W = 160;
    private static final int PAD = 6;

    private Callbacks callbacks;
    private List<String> items = Collections.emptyList();
    private int focus = 0;
    private int scroll = 0;

    public ContextMenuView(Context c) { this(c, null); }
    public ContextMenuView(Context c, AttributeSet a) { super(c, a); }

    public void setCallbacks(Callbacks cb) { callbacks = cb; }

    public void open(List<String> list) {
        items = (list == null) ? Collections.<String>emptyList() : list;
        focus = 0;
        scroll = 0;
        setVisibility(VISIBLE);
        invalidate();
    }

    public void close() { setVisibility(GONE); }

    public boolean onKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (focus > 0) {
                    focus--;
                    if (focus < scroll) scroll = focus;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (focus < items.size() - 1) {
                    focus++;
                    if (focus >= scroll + visibleRows()) scroll = focus - visibleRows() + 1;
                    invalidate();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (callbacks != null && focus < items.size()) {
                    callbacks.onSelect(focus, items.get(focus));
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_MENU:
                if (callbacks != null) callbacks.onDismiss();
                return true;
        }
        return false;
    }

    private int visibleRows() {
        return Math.min(9, Math.max(1, (getHeight() - 40) / ROW_H));
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        c.drawColor(0xB3000000);

        int vis = visibleRows();
        int panelH = Math.min(items.size(), vis) * ROW_H + PAD * 2;
        int x0 = W - PANEL_W - 6;
        int y0 = 30;

        c.drawRect(x0, y0, x0 + PANEL_W, y0 + panelH, Ui.fill(Ui.BG));
        Ui.dottedRect(c, new RectF(x0, y0, x0 + PANEL_W, y0 + panelH), Ui.FG);

        Paint tp = Ui.text(12, Ui.FG, null);
        tp.setTextAlign(Paint.Align.LEFT);

        for (int i = scroll; i < items.size() && i < scroll + vis; i++) {
            float ry = y0 + PAD + (i - scroll) * ROW_H;
            boolean focused = (i == focus);

            if (focused) {
                c.drawRect(x0 + 2, ry, x0 + PANEL_W - 2, ry + ROW_H, Ui.fill(Ui.FG));
            }

            tp.setColor(focused ? Ui.BG : Ui.FG);
            c.drawText(items.get(i), x0 + 14, ry + 16, tp);

            if (focused) {
                c.drawCircle(x0 + 8, ry + ROW_H / 2f, 2.5f, Ui.fill(Ui.RED));
            }
        }
    }
}