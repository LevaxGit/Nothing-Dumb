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
/**
 * S30 menu: 3x4 icon grid, header shows the focused app's name,
 * red dotted focus ring, page indicator, bottom softkey bar. Screen 2.
 */
public class MenuView extends View {

    public interface Callbacks {
        void onLaunch(AppInfo app);

        void onOrderChanged();
    }

    private static final int COLS = 3, ROWS = 4;
    private static final int CELL_W = 80, CELL_H = 62;
    private static final int GRID_TOP = 46, GRID_BOTTOM = 294; // 46 + 4*62
    private static final int BAR_H = 26;

    private Callbacks callbacks;
    private List<AppInfo> apps = Collections.emptyList();
    private java.util.Set<String> starred = java.util.Collections.<String>emptySet();
    private int page = 0, row = 0, col = 0;

    // reorder mode state
    private boolean reorder = false;
    private int carryIdx = -1;

    public MenuView(Context c) {
        this(c, null);
    }

    public MenuView(Context c, AttributeSet a) {
        super(c, a);
    }

    public void setCallbacks(Callbacks cb) {
        callbacks = cb;
    }

    public void setApps(List<AppInfo> list) {
        apps = (list == null) ? Collections.<AppInfo>emptyList() : list;
        page = 0;
        row = 0;
        col = 0;
        invalidate();
    }

    /** Package names currently marked as favorites (red dot marker). */
    public void setStarred(java.util.Set<String> pkgs) {
        starred = (pkgs == null) ? java.util.Collections.<String>emptySet() : pkgs;
        invalidate();
    }

    /** Places focus on the given package if present in the current list. */
    public void focusPackage(String pkg) {
        if (pkg == null) return;
        for (int i = 0; i < apps.size(); i++) {
            if (apps.get(i).packageName.equals(pkg)) {
                page = i / (COLS * ROWS);
                int within = i % (COLS * ROWS);
                row = within / COLS;
                col = within % COLS;
                invalidate();
                return;
            }
        }
    }

    public AppInfo focusedApp() {
        int i = focusIndex();
        return (i >= 0 && i < apps.size()) ? apps.get(i) : null;
    }

    private int focusIndex() {
        return page * (COLS * ROWS) + row * COLS + col;
    }

    private boolean focusValid() {
        int i = focusIndex();
        return i >= 0 && i < apps.size();
    }

    private int pageCount() {
        return Math.max(1, (apps.size() + COLS * ROWS - 1) / (COLS * ROWS));
    }

    /** D-pad navigation. Wraps across page edges, S30 style. */
    public void move(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (col > 0) col--;
                else if (page > 0) {
                    page--;
                    col = COLS - 1;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (col < COLS - 1) col++;
                else if (page < pageCount() - 1) {
                    page++;
                    col = 0;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (row > 0) row--;
                else if (page > 0) {
                    page--;
                    row = ROWS - 1;
                }
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (row < ROWS - 1) row++;
                else if (page < pageCount() - 1) {
                    page++;
                    row = 0;
                }
                break;
        }
        invalidate();
    }

    /** Center/Select: launch the focused app, or pick/drop while reordering. */
    public void launch() {
        if (reorder) {
            doPickDrop();
            return;
        }
        if (focusValid() && callbacks != null) {
            callbacks.onLaunch(apps.get(focusIndex()));
        }
    }

    public void startReorder() {
        if (apps.isEmpty()) return;
        reorder = true;
        carryIdx = -1;
        invalidate();
    }

    public void exitReorder() {
        reorder = false;
        carryIdx = -1;
        invalidate();
    }

    public boolean isReorder() {
        return reorder;
    }

    public List<AppInfo> appsList() {
        return apps;
    }

    private void doPickDrop() {
        int dest = focusIndex();
        if (carryIdx < 0) {
            if (focusValid()) carryIdx = dest; // pick up
        } else if (dest == carryIdx) {
            carryIdx = -1; // put back
        } else if (dest < apps.size()) {
            AppInfo carried = apps.get(carryIdx);
            apps.set(carryIdx, apps.get(dest));
            apps.set(dest, carried);
            carryIdx = -1;
            if (callbacks != null) callbacks.onOrderChanged();
        }
        invalidate();
    }

    private String ellipsize(Paint p, String s) {
        if (p.measureText(s) <= CELL_W - 8) return s;
        while (s.length() > 1 && p.measureText(s + "…") > CELL_W - 8) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    @Override
    protected void onDraw(Canvas c) {
        int W = getWidth();
        int H = getHeight();
        c.drawBitmap(Ui.background(W, H), 0, 0, null);

        // ---- header: focused app name (S30 behavior)
        String title;
        if (reorder) {
            title = (carryIdx >= 0 && carryIdx < apps.size())
                    ? "MOVE: " + apps.get(carryIdx).title() : "MOVE";
        } else {
            title = focusValid() ? apps.get(focusIndex()).title() : "MENU";
        }
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText(title, W / 2f, 20, th);
        Ui.dottedLine(c, 6, 28, W - 6, 28, Ui.DIM);

        // ---- page indicator dots
        int pc = pageCount();
        if (pc > 1) {
            for (int i = 0; i < pc; i++) {
                float cx = W / 2f + (i - (pc - 1) / 2f) * 10;
                Paint pd = (i == page) ? Ui.fill(Ui.RED) : Ui.fill(Ui.DIM);
                c.drawCircle(cx, 37, 2, pd);
            }
        }

        // ---- grid separators (dotted)
        for (int r = 1; r < ROWS; r++) {
            Ui.dottedLine(c, 0, GRID_TOP + r * CELL_H, W, GRID_TOP + r * CELL_H, Ui.DIM);
        }
        for (int cc = 1; cc < COLS; cc++) {
            Ui.dottedLine(c, cc * CELL_W, GRID_TOP, cc * CELL_W, GRID_BOTTOM, Ui.DIM);
        }

        // ---- cells
        for (int r = 0; r < ROWS; r++) {
            for (int cc = 0; cc < COLS; cc++) {
                int idx = page * (COLS * ROWS) + r * COLS + cc;
                if (idx >= apps.size()) continue;
                AppInfo a = apps.get(idx);
                float x0 = cc * CELL_W;
                float y0 = GRID_TOP + r * CELL_H;
                boolean focused = (idx == focusIndex());

                if (a.monoIcon != null) {
                    c.drawBitmap(a.monoIcon, x0 + (CELL_W - 32) / 2f, y0 + 8, null);
                }
                // favorites: small red dot, top-right of the cell
                if (starred.contains(a.packageName)) {
                    c.drawCircle(x0 + CELL_W - 10, y0 + 10, 2.5f, Ui.fill(Ui.RED));
                }
                Paint lp = Ui.text(11, focused ? Ui.FG : Ui.DIM, null);
                lp.setTextAlign(Paint.Align.CENTER);
                c.drawText(ellipsize(lp, a.label), x0 + CELL_W / 2f, y0 + 58, lp);

                // mark the cell the icon was picked up from
                if (reorder && carryIdx >= 0 && idx == carryIdx) {
                    c.drawCircle(x0 + 10, y0 + 10, 3, Ui.fill(Ui.RED));
                }

                if (focused) {
                    RectF ring = new RectF(
                            x0 + CELL_W / 2f - 22, y0 + 3,
                            x0 + CELL_W / 2f + 22, y0 + 47);
                    if (reorder && carryIdx >= 0) {
                        // carrying: solid red ring instead of dotted
                        Paint rp = Ui.fill(Ui.RED);
                        rp.setStyle(Paint.Style.STROKE);
                        rp.setStrokeWidth(2f);
                        c.drawRoundRect(ring, 6, 6, rp);
                    } else {
                        Ui.dottedRect(c, ring, Ui.RED);
                    }
                }
            }
        }

        // ---- softkey bar
        Ui.dottedLine(c, 6, GRID_BOTTOM + 1, W - 6, GRID_BOTTOM + 1, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, Ui.fill(Ui.FG));
        Paint sk = Ui.text(11, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SELECT", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }
}
