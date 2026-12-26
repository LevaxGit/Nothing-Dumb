package com.nothing.dumb.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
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

        void onOpenContext();

        void onBack();
    }

    private static final int COLS = 3, ROWS = 4;
    private static final int CELL_W = 80, CELL_H = 62;
    private static final int GRID_TOP = 46, GRID_BOTTOM = 294; // 46 + 4*62
    private static final int BAR_H = 26;
    // list mode
    private static final int LIST_ROWS = 7, LIST_ROW_H = 34;

    private Callbacks callbacks;
    private List<AppInfo> apps = Collections.emptyList();
    private List<AppInfo> folderApps = Collections.emptyList();
    private boolean inFolder = false;   // true = showing the "Other Apps" folder
    private java.util.Set<String> starred = java.util.Collections.<String>emptySet();
    private int page = 0, row = 0, col = 0;
    private boolean listMode = false;
    private int listSel = 0, listScroll = 0;
    private final android.graphics.Paint iconPaint =
            new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);

    // reorder mode state
    private boolean reorder = false;
    private int carryIdx = -1;

    // touch state
    private static final float TAP_SLOP = 14f;
    private float downX, downY;
    private int touchStartScroll = 0;
    private boolean dragged = false;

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
        inFolder = false;
        page = 0;
        row = 0;
        col = 0;
        listSel = 0;
        listScroll = 0;
        invalidate();
    }

    /** Contents of the "Other Apps" folder (non-pinned installed apps). */
    public void setFolderApps(List<AppInfo> list) {
        folderApps = (list == null) ? Collections.<AppInfo>emptyList() : list;
        invalidate();
    }

    /** Opens the "Other Apps" folder view. */
    public void enterFolder() {
        if (folderApps.isEmpty()) return;
        inFolder = true;
        page = 0;
        row = 0;
        col = 0;
        listSel = 0;
        listScroll = 0;
        invalidate();
    }

    /** Leaves the folder view, back to the pinned grid. */
    public void exitFolder() {
        inFolder = false;
        page = 0;
        row = 0;
        col = 0;
        listSel = 0;
        listScroll = 0;
        invalidate();
    }

    public boolean isInFolder() {
        return inFolder;
    }

    /** The list currently displayed: pinned grid or folder contents. */
    private List<AppInfo> current() {
        return inFolder ? folderApps : apps;
    }

    /** Switches between the 3x4 grid and a vertical S30-style list. */
    public void setListMode(boolean b) {
        if (listMode == b) return;
        listMode = b;
        page = 0;
        row = 0;
        col = 0;
        listSel = 0;
        listScroll = 0;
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
        List<AppInfo> list = current();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).packageName.equals(pkg)) {
                if (listMode || inFolder) {
                    listSel = i;
                    adjustListScroll();
                } else {
                    page = i / (COLS * ROWS);
                    int within = i % (COLS * ROWS);
                    row = within / COLS;
                    col = within % COLS;
                }
                invalidate();
                return;
            }
        }
    }

    private void adjustListScroll() {
        if (listSel < listScroll) listScroll = listSel;
        if (listSel >= listScroll + LIST_ROWS) listScroll = listSel - LIST_ROWS + 1;
        if (listScroll < 0) listScroll = 0;
    }

    public AppInfo focusedApp() {
        int i = focusIndex();
        List<AppInfo> list = current();
        return (i >= 0 && i < list.size()) ? list.get(i) : null;
    }

    private int focusIndex() {
        if (listMode || inFolder) return listSel;
        return page * (COLS * ROWS) + row * COLS + col;
    }

    private boolean focusValid() {
        int i = focusIndex();
        List<AppInfo> list = current();
        return i >= 0 && i < list.size();
    }

    private int pageCount() {
        int per = (listMode || inFolder) ? LIST_ROWS : COLS * ROWS;
        return Math.max(1, (current().size() + per - 1) / per);
    }

    /** D-pad navigation. Wraps across page edges, S30 style. */
    public void move(int keyCode) {
        if (listMode || inFolder) {
            int n = current().size();
            switch (keyCode) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (listSel > 0) listSel--;
                    break;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (listSel < n - 1) listSel++;
                    break;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    listSel = Math.max(0, listSel - LIST_ROWS);
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    listSel = Math.min(n - 1, listSel + LIST_ROWS);
                    break;
            }
            adjustListScroll();
            invalidate();
            return;
        }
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
            callbacks.onLaunch(current().get(focusIndex()));
        }
    }

    // ---------------------------------------------------------------- touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int W = getWidth();
        int H = getHeight();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                touchStartScroll = listScroll;
                dragged = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dx) > TAP_SLOP || Math.abs(dy) > TAP_SLOP) {
                    dragged = true;
                }
                if ((listMode || inFolder) && Math.abs(dy) > Math.abs(dx)) {
                    int maxScroll = Math.max(0, current().size() - LIST_ROWS);
                    int delta = (int) ((downY - e.getY()) / LIST_ROW_H);
                    int ns = Math.max(0, Math.min(maxScroll,
                            touchStartScroll + delta));
                    if (ns != listScroll) {
                        listScroll = ns;
                        if (listSel < listScroll) listSel = listScroll;
                        else if (listSel >= listScroll + LIST_ROWS) {
                            listSel = listScroll + LIST_ROWS - 1;
                        }
                        invalidate();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                float x = e.getX();
                float y = e.getY();
                float dx = x - downX;
                float dy = y - downY;
                if ((listMode || inFolder) && Math.abs(dy) > 24
                        && Math.abs(dy) > Math.abs(dx)) {
                    return true; // drag-scrolled the list
                }
                if (Math.abs(dx) > 32 && Math.abs(dx) > Math.abs(dy)) {
                    swipePage(dx < 0 ? 1 : -1);
                    return true;
                }
                if (!dragged) handleTap(x, y, W, H);
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private void swipePage(int dir) {
        if (listMode || inFolder) {
            int n = current().size();
            if (n == 0) return;
            if (dir > 0) listSel = Math.min(n - 1, listSel + LIST_ROWS);
            else listSel = Math.max(0, listSel - LIST_ROWS);
            adjustListScroll();
            invalidate();
            return;
        }
        int pc = pageCount();
        int np = page + dir;
        if (np >= 0 && np < pc) {
            page = np;
            row = 0;
            col = 0;
            invalidate();
        }
    }

    private void handleTap(float x, float y, int W, int H) {
        if (y >= H - BAR_H) {
            if (x < 44) {
                if (callbacks != null) callbacks.onOpenContext();
            } else if (x > W - 44) {
                if (callbacks != null) callbacks.onBack();
            } else if (focusValid() && callbacks != null) {
                callbacks.onLaunch(current().get(focusIndex()));
            }
            return;
        }
        if (listMode || inFolder) {
            if (y < GRID_TOP || y >= GRID_TOP + LIST_ROWS * LIST_ROW_H) return;
            int rowIdx = (int) ((y - GRID_TOP) / LIST_ROW_H);
            int idx = listScroll + rowIdx;
            if (idx < 0 || idx >= current().size()) return;
            listSel = idx;
            adjustListScroll();
            invalidate();
            if (reorder) doPickDrop();
            else if (callbacks != null) callbacks.onLaunch(current().get(idx));
            return;
        }
        if (y < GRID_TOP || y >= GRID_BOTTOM) return;
        int cc = (int) (x / CELL_W);
        int rr = (int) ((y - GRID_TOP) / CELL_H);
        if (cc < 0 || cc >= COLS || rr < 0 || rr >= ROWS) return;
        int idx = page * (COLS * ROWS) + rr * COLS + cc;
        if (idx < 0 || idx >= current().size()) return;
        col = cc;
        row = rr;
        invalidate();
        if (reorder) doPickDrop();
        else if (callbacks != null) callbacks.onLaunch(current().get(idx));
    }

    public void startReorder() {
        if (current().isEmpty()) return;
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
        return current();
    }

    private void doPickDrop() {
        List<AppInfo> list = current();
        int dest = focusIndex();
        if (carryIdx < 0) {
            if (focusValid()) carryIdx = dest; // pick up
        } else if (dest == carryIdx) {
            carryIdx = -1; // put back
        } else if (dest < list.size()) {
            AppInfo carried = list.get(carryIdx);
            list.set(carryIdx, list.get(dest));
            list.set(dest, carried);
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
        List<AppInfo> cur = current();
        if (reorder) {
            title = (carryIdx >= 0 && carryIdx < cur.size())
                    ? "MOVE: " + cur.get(carryIdx).title() : "MOVE";
        } else if (inFolder) {
            title = "OTHER APPS (" + cur.size() + ")";
        } else {
            title = focusValid() ? cur.get(focusIndex()).title() : "MENU";
        }
        Paint th = Ui.text(14, Ui.FG, Ui.NDOT);
        th.setTextAlign(Paint.Align.CENTER);
        c.drawText(title, W / 2f, 20, th);
        Ui.dottedLine(c, 6, 28, W - 6, 28, Ui.DIM);

        // ---- page indicator dots
        int pc = pageCount();
        int curPage = (listMode || inFolder)
                ? listSel / LIST_ROWS : page;
        if (pc > 1) {
            for (int i = 0; i < pc; i++) {
                float cx = W / 2f + (i - (pc - 1) / 2f) * 10;
                Paint pd = (i == curPage) ? Ui.fill(Ui.RED) : Ui.fill(Ui.DIM);
                c.drawCircle(cx, 37, 2, pd);
            }
        }

        if (listMode || inFolder) {
            // the folder is always a classic S30 sub-menu list
            drawList(c, W);
            drawSoftkeys(c, W, H);
            return;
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
                if (idx >= cur.size()) continue;
                AppInfo a = cur.get(idx);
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
        drawSoftkeys(c, W, H);
    }

    private void drawSoftkeys(Canvas c, int W, int H) {
        Ui.dottedLine(c, 6, GRID_BOTTOM + 1, W - 6, GRID_BOTTOM + 1, Ui.DIM);
        Ui.drawHamburger(c, 7, H - BAR_H + 6, Ui.fill(Ui.FG));
        Paint sk = Ui.text(11, Ui.FG, Ui.NDOT);
        sk.setTextAlign(Paint.Align.CENTER);
        c.drawText("SELECT", W / 2f, H - 9, sk);
        Ui.drawChevronLeft(c, W - 10, H - BAR_H / 2f, Ui.fill(Ui.FG));
    }

    /** Vertical S30 list: inverted focus row, icon + label per row. */
    private void drawList(Canvas c, int W) {
        List<AppInfo> cur = current();
        int n = cur.size();
        for (int i = listScroll; i < n && i < listScroll + LIST_ROWS; i++) {
            AppInfo a = cur.get(i);
            float y = GRID_TOP + (i - listScroll) * LIST_ROW_H;
            boolean focused = (i == listSel);

            if (focused) {
                c.drawRect(0, y, W, y + LIST_ROW_H, Ui.fill(Ui.FG));
            } else {
                Ui.dottedLine(c, 6, y, W - 6, y, Ui.DIM);
            }

            boolean mono = SettingsStore.monochromeIcons(getContext());
            if (a.monoIcon != null) {
                if (mono) {
                    // Monochrome mode: apply black/white color filter
                    iconPaint.setColorFilter(new android.graphics.PorterDuffColorFilter(
                            focused ? Ui.BG : Ui.FG, android.graphics.PorterDuff.Mode.SRC_IN));
                } else {
                    // Original mode: no color filter, draw full color
                    iconPaint.setColorFilter(null);
                    // Draw squircle (rounded square) background
                    Paint squircleBg = new Paint(Paint.ANTI_ALIAS_FLAG);
                    squircleBg.setColor(0xFF2A2A2A); // Dark gray background
                    c.drawRoundRect(new RectF(6, y + 2, 34, y + 30), 8, 8, squircleBg);
                }
                c.drawBitmap(a.monoIcon, null,
                        new RectF(8, y + 4, 32, y + 28), iconPaint);
                iconPaint.setColorFilter(null);
            }
            Paint lp = Ui.text(12, focused ? Ui.BG : Ui.FG, null);
            lp.setTextAlign(Paint.Align.LEFT);
            c.drawText(ellipsizeList(lp, a.label, W - 56), 40, y + 22, lp);

            if (starred.contains(a.packageName)) {
                c.drawCircle(W - 14, y + LIST_ROW_H / 2f, 2.5f,
                        Ui.fill(focused ? Ui.BG : Ui.RED));
            }
            if (reorder && carryIdx >= 0 && i == carryIdx) {
                c.drawCircle(W - 26, y + LIST_ROW_H / 2f, 3,
                        Ui.fill(focused ? Ui.BG : Ui.RED));
            }
        }
        if (n == 0) {
            Paint np = Ui.text(12, Ui.DIM, Ui.NDOT);
            np.setTextAlign(Paint.Align.CENTER);
            c.drawText("NO APPS", W / 2f, GRID_TOP + 40, np);
        }
    }

    private String ellipsizeList(Paint p, String s, float maxWidth) {
        if (p.measureText(s) <= maxWidth) return s;
        while (s.length() > 1 && p.measureText(s + "…") > maxWidth) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }
}
